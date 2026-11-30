package javautils.securechannel;

import javautils.crypto.Bytes;
import javautils.crypto.X25519KeyPair;

import java.io.Closeable;
import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.Base64;

/**
 * An encrypted, mutually authenticated, bidirectional text session over an untrusted {@link TextChannel}.
 *
 * <h2>Protocol (version {@code SC1})</h2>
 * <ol>
 *   <li>Both peers hold a long-term X25519 key pair and already know the peer's public key.</li>
 *   <li>Handshake: {@code Noise_KK_25519_ChaChaPoly_SHA256}. The initiator sends {@code SC1.H1.<b64>},
 *       the responder replies {@code SC1.H2.<b64>}. This authenticates both peers, provides forward
 *       secrecy and derives two independent keys, one per direction.</li>
 *   <li>Transport: each frame is {@code SC1.D.<b64>} where the body is ChaCha20-Poly1305
 *       ciphertext with an implicit, strictly increasing 64-bit nonce. The plaintext is one type byte
 *       ({@code 0}=chunk, more follows; {@code 1}=final chunk of a message; {@code 2}=close)
 *       followed by UTF-8 text.</li>
 * </ol>
 * Any authentication failure, malformed frame, replay, reordering, drop or unauthenticated
 * end-of-stream raises {@link ProtocolException} and permanently fails the session.
 * <p>
 * Threading: one thread may send while another receives (full duplex). Concurrent sends are
 * serialized; receiving is intended for a single thread.
 * <p>
 * <b>Educational implementation.</b> The cryptographic primitives are implemented from scratch
 * and are not constant-time; do not rely on this for production security.
 */
public final class SecureSession implements Closeable {

    static final String VERSION = "SC1";
    static final String TYPE_HANDSHAKE_1 = "H1";
    static final String TYPE_HANDSHAKE_2 = "H2";
    static final String TYPE_DATA = "D";
    static final int MAX_CHUNK_CHARS = 8192;
    static final int MAX_FRAME_CHARS = 65536;
    static final int DEFAULT_MAX_MESSAGE_CHARS = 16 * 1024 * 1024;

    private static final byte CHUNK = 0;
    private static final byte FINAL = 1;
    private static final byte CLOSE = 2;
    private static final byte[] DATA_AD = (VERSION + "." + TYPE_DATA).getBytes(StandardCharsets.US_ASCII);
    private static final byte[] PROLOGUE_PREFIX = ("javautils.securechannel/" + VERSION + "\0").getBytes(StandardCharsets.US_ASCII);
    private static final Base64.Encoder B64_ENCODER = Base64.getUrlEncoder().withoutPadding();
    private static final Base64.Decoder B64_DECODER = Base64.getUrlDecoder();

    private final TextChannel channel;
    private final CipherState sendCipher;
    private final CipherState receiveCipher;
    private final byte[] handshakeHash;
    private final Object sendLock = new Object();
    private final Object receiveLock = new Object();

    private volatile boolean failed;
    private volatile int maxMessageChars = DEFAULT_MAX_MESSAGE_CHARS;
    private boolean localClosed;
    private boolean remoteClosed;
    private boolean writerOpen;

    SecureSession(TextChannel channel, CipherState sendCipher, CipherState receiveCipher, byte[] handshakeHash) {
        this.channel = channel;
        this.sendCipher = sendCipher;
        this.receiveCipher = receiveCipher;
        this.handshakeHash = handshakeHash;
    }

    // ------------------------------------------------------------------ handshake

    /** Performs the handshake as initiator. Blocks until the responder replies. */
    public static SecureSession initiate(TextChannel channel, X25519KeyPair localStatic, byte[] remoteStaticPublicKey)
            throws IOException {
        return initiate(channel, localStatic, remoteStaticPublicKey, new byte[0]);
    }

    /**
     * Performs the handshake as initiator.
     *
     * @param prologue optional application context that both peers must agree on (e.g. a service name)
     */
    public static SecureSession initiate(TextChannel channel, X25519KeyPair localStatic, byte[] remoteStaticPublicKey,
                                         byte[] prologue) throws IOException {
        KkHandshake hs = new KkHandshake(true, localStatic, remoteStaticPublicKey, prologue(prologue), new SecureRandom());
        channel.send(encodeFrame(TYPE_HANDSHAKE_1, hs.writeMessage1(new byte[0])));
        String reply = channel.receive();
        if (reply == null) {
            throw new ProtocolException("Channel closed during handshake");
        }
        hs.readMessage2(decodeFrame(TYPE_HANDSHAKE_2, reply));
        CipherState[] cs = hs.split();
        return new SecureSession(channel, cs[0], cs[1], hs.handshakeHash());
    }

    /** Performs the handshake as responder. Blocks until the initiator's first message arrives. */
    public static SecureSession respond(TextChannel channel, X25519KeyPair localStatic, byte[] remoteStaticPublicKey)
            throws IOException {
        return respond(channel, localStatic, remoteStaticPublicKey, new byte[0]);
    }

    /**
     * Performs the handshake as responder.
     *
     * @param prologue optional application context that both peers must agree on (e.g. a service name)
     */
    public static SecureSession respond(TextChannel channel, X25519KeyPair localStatic, byte[] remoteStaticPublicKey,
                                        byte[] prologue) throws IOException {
        KkHandshake hs = new KkHandshake(false, localStatic, remoteStaticPublicKey, prologue(prologue), new SecureRandom());
        String first = channel.receive();
        if (first == null) {
            throw new ProtocolException("Channel closed during handshake");
        }
        hs.readMessage1(decodeFrame(TYPE_HANDSHAKE_1, first));
        channel.send(encodeFrame(TYPE_HANDSHAKE_2, hs.writeMessage2(new byte[0])));
        CipherState[] cs = hs.split();
        return new SecureSession(channel, cs[0], cs[1], hs.handshakeHash());
    }

    // ------------------------------------------------------------------ public API

    /**
     * Unique hash of the handshake transcript. Identical on both peers; can be used for channel binding
     * or out-of-band verification.
     */
    public byte[] getHandshakeHash() {
        return handshakeHash.clone();
    }

    /** True once the peer has sent an authenticated close. */
    public boolean isPeerClosed() {
        synchronized (receiveLock) {
            return remoteClosed;
        }
    }

    /** True if a protocol failure occurred; the session can no longer be used. */
    public boolean isFailed() {
        return failed;
    }

    /** Limits the size of messages accepted by {@link #receiveText()} (protects against memory exhaustion). */
    public void setMaxMessageChars(int maxMessageChars) {
        if (maxMessageChars <= 0) {
            throw new IllegalArgumentException("maxMessageChars must be positive");
        }
        this.maxMessageChars = maxMessageChars;
    }

    /** Encrypts and sends a complete text message of any length (split into chunks as needed). */
    public void sendText(String message) throws IOException {
        if (message == null) {
            throw new NullPointerException("message");
        }
        synchronized (sendLock) {
            ensureCanSend();
            if (writerOpen) {
                throw new IllegalStateException("A message Writer is currently open");
            }
            int len = message.length();
            int start = 0;
            do {
                int end = chunkEnd(message, start, len);
                sendFrame(end == len ? FINAL : CHUNK, message.substring(start, end));
                start = end;
            } while (start < len);
        }
    }

    /**
     * Receives the next complete message.
     *
     * @return the message, or {@code null} if the peer closed the session
     */
    public String receiveText() throws IOException {
        synchronized (receiveLock) {
            StringBuilder sb = new StringBuilder();
            boolean first = true;
            while (true) {
                Chunk chunk = receiveChunk();
                if (chunk == null) {
                    if (first) {
                        return null;
                    }
                    throw fail(new ProtocolException("Peer closed in the middle of a message"));
                }
                first = false;
                if (sb.length() + chunk.text.length() > maxMessageChars) {
                    throw fail(new ProtocolException("Message exceeds maximum size of " + maxMessageChars + " chars"));
                }
                sb.append(chunk.text);
                if (chunk.last) {
                    return sb.toString();
                }
            }
        }
    }

    /**
     * Opens a {@link Writer} that streams a single message. {@link Writer#flush()} sends buffered text
     * immediately; {@link Writer#close()} ends the message. Only one writer may be open at a time.
     */
    public Writer openMessageWriter() {
        synchronized (sendLock) {
            if (writerOpen) {
                throw new IllegalStateException("A message Writer is already open");
            }
            writerOpen = true;
        }
        return new MessageWriter();
    }

    /**
     * Opens a {@link Reader} that streams the next incoming message, returning {@code -1} at the end of
     * that message (or immediately if the peer closed the session).
     */
    public Reader openMessageReader() {
        return new MessageReader();
    }

    /** Sends an authenticated close so the peer knows no more data follows. The receive side stays open. */
    public void closeOutbound() throws IOException {
        synchronized (sendLock) {
            if (localClosed || failed) {
                return;
            }
            sendFrame(CLOSE, "");
            localClosed = true;
        }
    }

    /** Sends an authenticated close (if possible), wipes keys and closes the underlying channel. */
    @Override
    public void close() throws IOException {
        try {
            closeOutbound();
        } finally {
            synchronized (sendLock) {
                localClosed = true;
                sendCipher.destroy();
            }
            channel.close();
        }
    }

    // ------------------------------------------------------------------ internals

    private void sendFrame(byte type, String text) throws IOException {
        byte[] utf8 = text.getBytes(StandardCharsets.UTF_8);
        byte[] plaintext = new byte[1 + utf8.length];
        plaintext[0] = type;
        System.arraycopy(utf8, 0, plaintext, 1, utf8.length);
        try {
            byte[] ct = sendCipher.encryptWithAd(DATA_AD, plaintext);
            channel.send(encodeFrame(TYPE_DATA, ct));
        } catch (IOException e) {
            throw fail(e);
        } finally {
            Bytes.wipe(plaintext);
            Bytes.wipe(utf8);
        }
    }

    /** Returns the next chunk, or null if the peer sent an authenticated close. */
    private Chunk receiveChunk() throws IOException {
        synchronized (receiveLock) {
            if (failed) {
                throw new ProtocolException("Session has failed");
            }
            if (remoteClosed) {
                return null;
            }
            try {
                String line = channel.receive();
                if (line == null) {
                    throw new ProtocolException("Channel ended without an authenticated close (possible truncation)");
                }
                byte[] plaintext = receiveCipher.decryptWithAd(DATA_AD, decodeFrame(TYPE_DATA, line));
                if (plaintext.length < 1) {
                    throw new ProtocolException("Empty data frame");
                }
                byte type = plaintext[0];
                if (type == CLOSE) {
                    if (plaintext.length != 1) {
                        throw new ProtocolException("Malformed close frame");
                    }
                    remoteClosed = true;
                    receiveCipher.destroy();
                    return null;
                }
                if (type != CHUNK && type != FINAL) {
                    throw new ProtocolException("Unknown data frame type " + type);
                }
                String text = decodeUtf8(plaintext, 1, plaintext.length - 1);
                Bytes.wipe(plaintext);
                return new Chunk(text, type == FINAL);
            } catch (IOException e) {
                throw fail(e);
            }
        }
    }

    private void ensureCanSend() throws ProtocolException {
        if (failed) {
            throw new ProtocolException("Session has failed");
        }
        if (localClosed) {
            throw new IllegalStateException("Session outbound side is closed");
        }
    }

    private IOException fail(IOException e) {
        failed = true;
        return e;
    }

    private static int chunkEnd(CharSequence s, int start, int len) {
        int end = Math.min(start + MAX_CHUNK_CHARS, len);
        if (end < len && Character.isHighSurrogate(s.charAt(end - 1))) {
            end--;
        }
        return end;
    }

    private static byte[] prologue(byte[] appPrologue) {
        return Bytes.concat(PROLOGUE_PREFIX, appPrologue == null ? new byte[0] : appPrologue);
    }

    static String encodeFrame(String type, byte[] body) {
        return VERSION + "." + type + "." + B64_ENCODER.encodeToString(body);
    }

    static byte[] decodeFrame(String expectedType, String line) throws ProtocolException {
        if (line.length() > MAX_FRAME_CHARS) {
            throw new ProtocolException("Frame too large");
        }
        String prefix = VERSION + "." + expectedType + ".";
        if (!line.startsWith(prefix)) {
            throw new ProtocolException("Unexpected frame; expected type " + expectedType);
        }
        try {
            return B64_DECODER.decode(line.substring(prefix.length()));
        } catch (IllegalArgumentException e) {
            throw new ProtocolException("Malformed frame encoding", e);
        }
    }

    private static String decodeUtf8(byte[] b, int off, int len) throws ProtocolException {
        try {
            return StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(b, off, len))
                    .toString();
        } catch (CharacterCodingException e) {
            throw new ProtocolException("Invalid UTF-8 in message", e);
        }
    }

    private record Chunk(String text, boolean last) {
    }

    private final class MessageWriter extends Writer {
        private final StringBuilder buffer = new StringBuilder();
        private boolean closed;

        @Override
        public void write(char[] cbuf, int off, int len) throws IOException {
            synchronized (sendLock) {
                ensureOpen();
                buffer.append(cbuf, off, len);
                while (buffer.length() > MAX_CHUNK_CHARS) {
                    int end = chunkEnd(buffer, 0, buffer.length());
                    sendFrame(CHUNK, buffer.substring(0, end));
                    buffer.delete(0, end);
                }
            }
        }

        @Override
        public void flush() throws IOException {
            synchronized (sendLock) {
                ensureOpen();
                int end = buffer.length();
                if (end > 0 && Character.isHighSurrogate(buffer.charAt(end - 1))) {
                    end--;
                }
                if (end > 0) {
                    sendFrame(CHUNK, buffer.substring(0, end));
                    buffer.delete(0, end);
                }
            }
        }

        @Override
        public void close() throws IOException {
            synchronized (sendLock) {
                if (closed) {
                    return;
                }
                closed = true;
                writerOpen = false;
                ensureCanSend();
                sendFrame(FINAL, buffer.toString());
                buffer.setLength(0);
            }
        }

        private void ensureOpen() throws IOException {
            if (closed) {
                throw new IOException("Writer closed");
            }
            ensureCanSend();
        }
    }

    private final class MessageReader extends Reader {
        private String current = "";
        private int position;
        private boolean started;
        private boolean finished;

        @Override
        public int read(char[] cbuf, int off, int len) throws IOException {
            if (len == 0) {
                return 0;
            }
            while (position >= current.length()) {
                if (finished) {
                    return -1;
                }
                Chunk chunk = receiveChunk();
                if (chunk == null) {
                    finished = true;
                    if (started) {
                        throw fail(new ProtocolException("Peer closed in the middle of a message"));
                    }
                    return -1;
                }
                started = true;
                current = chunk.text;
                position = 0;
                finished = chunk.last;
            }
            int n = Math.min(len, current.length() - position);
            current.getChars(position, position + n, cbuf, off);
            position += n;
            return n;
        }

        /** Discards the rest of the current message (blocking until it has arrived) so the stream stays in sync. */
        @Override
        public void close() throws IOException {
            if (started) {
                while (!finished) {
                    Chunk chunk = receiveChunk();
                    if (chunk == null) {
                        finished = true;
                        throw fail(new ProtocolException("Peer closed in the middle of a message"));
                    }
                    finished = chunk.last;
                }
            }
            finished = true;
            current = "";
            position = 0;
        }
    }
}
