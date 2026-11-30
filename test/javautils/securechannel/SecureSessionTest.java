package javautils.securechannel;

import javautils.crypto.X25519KeyPair;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.UnaryOperator;

import static org.junit.jupiter.api.Assertions.*;

public class SecureSessionTest {

    private static final X25519KeyPair ALICE = X25519KeyPair.generate();
    private static final X25519KeyPair BOB = X25519KeyPair.generate();

    /** Channel wrapper that records outgoing lines and optionally rewrites them (null = drop). */
    private static final class InterceptingChannel implements TextChannel {
        final TextChannel inner;
        final List<String> sent = Collections.synchronizedList(new ArrayList<>());
        volatile UnaryOperator<String> transform = UnaryOperator.identity();

        InterceptingChannel(TextChannel inner) {
            this.inner = inner;
        }

        @Override
        public void send(String message) throws IOException {
            sent.add(message);
            String m = transform.apply(message);
            if (m != null) {
                inner.send(m);
            }
        }

        @Override
        public String receive() throws IOException {
            return inner.receive();
        }

        @Override
        public void close() throws IOException {
            inner.close();
        }
    }

    private static final class Connection {
        InMemoryTextChannel rawA;
        InMemoryTextChannel rawB;
        InterceptingChannel a;
        InterceptingChannel b;
        SecureSession alice;
        SecureSession bob;
    }

    private static Connection connect() throws Exception {
        return connect(ALICE, BOB.publicKey(), BOB, ALICE.publicKey(), new byte[0], new byte[0]);
    }

    private static Connection connect(X25519KeyPair aliceKeys, byte[] aliceExpectsBob,
                                      X25519KeyPair bobKeys, byte[] bobExpectsAlice,
                                      byte[] alicePrologue, byte[] bobPrologue) throws Exception {
        Connection c = new Connection();
        InMemoryTextChannel[] pair = InMemoryTextChannel.createPair();
        c.rawA = pair[0];
        c.rawB = pair[1];
        c.a = new InterceptingChannel(pair[0]);
        c.b = new InterceptingChannel(pair[1]);
        CompletableFuture<SecureSession> bobFuture = CompletableFuture.supplyAsync(() -> {
            try {
                return SecureSession.respond(c.b, bobKeys, bobExpectsAlice, bobPrologue);
            } catch (IOException e) {
                c.rawB.close();
                throw new RuntimeException(e);
            }
        });
        try {
            c.alice = SecureSession.initiate(c.a, aliceKeys, aliceExpectsBob, alicePrologue);
        } catch (IOException e) {
            c.a.close();
            throw e;
        }
        c.bob = bobFuture.get(30, TimeUnit.SECONDS);
        return c;
    }


    @Test
    public void roundTripInBothDirections() throws Exception {
        Connection c = connect();
        c.alice.sendText("Hello Bob");
        assertEquals("Hello Bob", c.bob.receiveText());
        c.bob.sendText("Hello Alice");
        assertEquals("Hello Alice", c.alice.receiveText());
        c.alice.sendText("");
        assertEquals("", c.bob.receiveText());
        assertArrayEquals(c.alice.getHandshakeHash(), c.bob.getHandshakeHash());
    }

    @Test
    public void largeUnicodeMessageIsChunkedAndReassembled() throws Exception {
        Connection c = connect();
        StringBuilder sb = new StringBuilder();
        while (sb.length() < SecureSession.MAX_CHUNK_CHARS * 3 + 5) {
            sb.append("hÃ©llo wÃ¶rld ðŸ˜€ æ¼¢å­— ");
        }
        String message = sb.toString();
        c.alice.sendText(message);
        assertEquals(message, c.bob.receiveText());
        assertTrue(c.a.sent.size() > 3, "expected multiple frames");
    }

    @Test
    public void wireContainsOnlyOpaqueTextFrames() throws Exception {
        Connection c = connect();
        String secret = "the launch code is 12345";
        c.alice.sendText(secret);
        assertEquals(secret, c.bob.receiveText());
        List<String> all = new ArrayList<>(c.a.sent);
        all.addAll(c.b.sent);
        for (String line : all) {
            assertTrue(line.matches("SC1\\.(H1|H2|D)\\.[A-Za-z0-9_-]*"), line);
            assertFalse(line.contains("launch"));
            byte[] decoded = java.util.Base64.getUrlDecoder().decode(line.substring(line.lastIndexOf('.') + 1));
            assertFalse(new String(decoded, StandardCharsets.ISO_8859_1).contains("launch"));
        }
    }

    @Test
    public void sameMessageEncryptsDifferently() throws Exception {
        Connection c = connect();
        c.alice.sendText("repeat");
        c.alice.sendText("repeat");
        int n = c.a.sent.size();
        assertNotEquals(c.a.sent.get(n - 1), c.a.sent.get(n - 2));
        assertEquals("repeat", c.bob.receiveText());
        assertEquals("repeat", c.bob.receiveText());
    }

    @Test
    public void tamperedFrameIsRejected() throws Exception {
        Connection c = connect();
        c.a.transform = line -> {
            char[] chars = line.toCharArray();
            int i = chars.length - 3;
            chars[i] = chars[i] == 'A' ? 'B' : 'A';
            return new String(chars);
        };
        c.alice.sendText("pay $10");
        assertThrows(ProtocolException.class, c.bob::receiveText);
        assertTrue(c.bob.isFailed());
        assertThrows(ProtocolException.class, c.bob::receiveText);
    }

    @Test
    public void replayedFrameIsRejected() throws Exception {
        Connection c = connect();
        c.alice.sendText("pay $10");
        assertEquals("pay $10", c.bob.receiveText());
        c.rawA.send(c.a.sent.get(c.a.sent.size() - 1));
        assertThrows(ProtocolException.class, c.bob::receiveText);
    }

    @Test
    public void reorderedFramesAreRejected() throws Exception {
        Connection c = connect();
        List<String> held = new ArrayList<>();
        c.a.transform = line -> {
            held.add(line);
            return null;
        };
        c.alice.sendText("first");
        c.alice.sendText("second");
        c.rawA.send(held.get(1));
        c.rawA.send(held.get(0));
        assertThrows(ProtocolException.class, c.bob::receiveText);
    }

    @Test
    public void droppedFrameIsDetected() throws Exception {
        Connection c = connect();
        c.a.transform = line -> null;
        c.alice.sendText("first");
        c.a.transform = UnaryOperator.identity();
        c.alice.sendText("second");
        assertThrows(ProtocolException.class, c.bob::receiveText);
    }

    @Test
    public void malformedFrameIsRejected() throws Exception {
        Connection c = connect();
        c.rawA.send("SC1.D.!!!not-base64!!!");
        assertThrows(ProtocolException.class, c.bob::receiveText);
    }

    @Test
    public void handshakeFailsWithUnexpectedPeerKey() {
        X25519KeyPair mallory = X25519KeyPair.generate();
        // Mallory pretends to be Alice; Bob expects Alice's real key, rejects the handshake and hangs up.
        assertThrows(ProtocolException.class,
                () -> connect(mallory, BOB.publicKey(), BOB, ALICE.publicKey(), new byte[0], new byte[0]));
    }

    @Test
    public void handshakeFailsWhenInitiatorTalksToWrongResponder() {
        X25519KeyPair mallory = X25519KeyPair.generate();
        // Alice expects Bob, but Mallory answers (Mallory knows Alice's public key).
        assertThrows(Exception.class,
                () -> connect(ALICE, BOB.publicKey(), mallory, ALICE.publicKey(), new byte[0], new byte[0]));
    }

    @Test
    public void handshakeFailsWithPrologueMismatch() {
        assertThrows(Exception.class, () -> connect(ALICE, BOB.publicKey(), BOB, ALICE.publicKey(),
                "chat-v1".getBytes(StandardCharsets.UTF_8), "chat-v2".getBytes(StandardCharsets.UTF_8)));
    }

    @Test
    public void authenticatedCloseEndsStream() throws Exception {
        Connection c = connect();
        c.alice.sendText("bye");
        c.alice.closeOutbound();
        assertEquals("bye", c.bob.receiveText());
        assertNull(c.bob.receiveText());
        assertTrue(c.bob.isPeerClosed());
        c.bob.sendText("still allowed to reply");
        assertEquals("still allowed to reply", c.alice.receiveText());
        assertThrows(IllegalStateException.class, () -> c.alice.sendText("too late"));
    }

    @Test
    public void unauthenticatedEndOfStreamIsTruncation() throws Exception {
        Connection c = connect();
        c.rawA.close();
        assertThrows(ProtocolException.class, c.bob::receiveText);
    }

    @Test
    public void streamingWriterAndReader() throws Exception {
        Connection c = connect();
        StringBuilder expected = new StringBuilder();
        try (Writer w = c.alice.openMessageWriter()) {
            for (int i = 0; i < 2000; i++) {
                String line = "line " + i + " ðŸ˜€\n";
                w.write(line);
                expected.append(line);
                if (i % 100 == 0) {
                    w.flush();
                }
            }
        }
        c.alice.sendText("next message");

        StringBuilder actual = new StringBuilder();
        try (Reader r = c.bob.openMessageReader()) {
            char[] buf = new char[777];
            int n;
            while ((n = r.read(buf)) != -1) {
                actual.append(buf, 0, n);
            }
        }
        assertEquals(expected.toString(), actual.toString());
        assertEquals("next message", c.bob.receiveText());
    }

    @Test
    public void fullDuplexConcurrentTraffic() throws Exception {
        Connection c = connect();
        int count = 200;
        CompletableFuture<Void> aliceSends = CompletableFuture.runAsync(() -> {
            try {
                for (int i = 0; i < count; i++) {
                    c.alice.sendText("a" + i);
                }
            } catch (IOException e) {
                throw new RuntimeException(e);
            }
        });
        CompletableFuture<Void> bobSends = CompletableFuture.runAsync(() -> {
            try {
                for (int i = 0; i < count; i++) {
                    c.bob.sendText("b" + i);
                }
            } catch (IOException e) {
                throw new RuntimeException(e);
            }
        });
        for (int i = 0; i < count; i++) {
            assertEquals("a" + i, c.bob.receiveText());
            assertEquals("b" + i, c.alice.receiveText());
        }
        aliceSends.get(30, TimeUnit.SECONDS);
        bobSends.get(30, TimeUnit.SECONDS);
    }

    @Test
    public void oversizedMessageIsRejected() throws Exception {
        Connection c = connect();
        c.bob.setMaxMessageChars(10);
        c.alice.sendText("this message is longer than ten characters");
        assertThrows(ProtocolException.class, c.bob::receiveText);
    }
}
