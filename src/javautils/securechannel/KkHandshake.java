package javautils.securechannel;

import javautils.crypto.Bytes;
import javautils.crypto.X25519;
import javautils.crypto.X25519KeyPair;

import java.security.SecureRandom;

/**
 * Noise handshake state for the {@code KK} pattern:
 * <pre>
 * KK:
 *   -&gt; s
 *   &lt;- s
 *   ...
 *   -&gt; e, es, ss
 *   &lt;- e, ee, se
 * </pre>
 * Both parties know each other's static public key in advance, giving mutual authentication
 * and forward secrecy.
 */
final class KkHandshake {

    static final String PROTOCOL_NAME = "Noise_KK_25519_ChaChaPoly_SHA256";

    private final boolean initiator;
    private final SymmetricState state = new SymmetricState(PROTOCOL_NAME);
    private final X25519KeyPair s;
    private final byte[] rs;
    private final SecureRandom random;
    private X25519KeyPair e;
    private byte[] re;
    private int step;

    KkHandshake(boolean initiator, X25519KeyPair localStatic, byte[] remoteStaticPublicKey, byte[] prologue,
                SecureRandom random) {
        if (remoteStaticPublicKey == null || remoteStaticPublicKey.length != X25519.KEY_LENGTH) {
            throw new IllegalArgumentException("Remote static public key must be 32 bytes");
        }
        this.initiator = initiator;
        this.s = localStatic;
        this.rs = remoteStaticPublicKey.clone();
        this.random = random;
        state.mixHash(prologue);
        state.mixHash(initiator ? s.publicKey() : rs);
        state.mixHash(initiator ? rs : s.publicKey());
    }

    /** Initiator: -&gt; e, es, ss, payload. */
    byte[] writeMessage1(byte[] payload) throws ProtocolException {
        expect(true, 0);
        e = X25519KeyPair.generate(random);
        byte[] ePub = e.publicKey();
        state.mixHash(ePub);
        state.mixKey(dh(e, rs));
        state.mixKey(dh(s, rs));
        byte[] ct = state.encryptAndHash(payload);
        step = 1;
        return Bytes.concat(ePub, ct);
    }

    /** Responder: reads -&gt; e, es, ss, payload. */
    byte[] readMessage1(byte[] message) throws ProtocolException {
        expect(false, 0);
        re = readEphemeral(message);
        state.mixHash(re);
        state.mixKey(dh(s, re));
        state.mixKey(dh(s, rs));
        byte[] pt = state.decryptAndHash(tail(message));
        step = 1;
        return pt;
    }

    /** Responder: &lt;- e, ee, se, payload. */
    byte[] writeMessage2(byte[] payload) throws ProtocolException {
        expect(false, 1);
        e = X25519KeyPair.generate(random);
        byte[] ePub = e.publicKey();
        state.mixHash(ePub);
        state.mixKey(dh(e, re));
        state.mixKey(dh(e, rs));
        byte[] ct = state.encryptAndHash(payload);
        step = 2;
        return Bytes.concat(ePub, ct);
    }

    /** Initiator: reads &lt;- e, ee, se, payload. */
    byte[] readMessage2(byte[] message) throws ProtocolException {
        expect(true, 1);
        re = readEphemeral(message);
        state.mixHash(re);
        state.mixKey(dh(e, re));
        state.mixKey(dh(s, re));
        byte[] pt = state.decryptAndHash(tail(message));
        step = 2;
        return pt;
    }

    /** Returns {send, receive} cipher states for this party. Must be called after the handshake completes. */
    CipherState[] split() {
        if (step != 2) {
            throw new IllegalStateException("Handshake not complete");
        }
        CipherState[] cs = state.split();
        e.destroy();
        return initiator ? new CipherState[]{cs[0], cs[1]} : new CipherState[]{cs[1], cs[0]};
    }

    byte[] handshakeHash() {
        return state.handshakeHash();
    }

    private void expect(boolean asInitiator, int atStep) {
        if (initiator != asInitiator || step != atStep) {
            throw new IllegalStateException("Handshake method called out of order");
        }
    }

    private static byte[] readEphemeral(byte[] message) throws ProtocolException {
        if (message.length < X25519.KEY_LENGTH) {
            throw new ProtocolException("Handshake message too short");
        }
        byte[] re = new byte[X25519.KEY_LENGTH];
        System.arraycopy(message, 0, re, 0, re.length);
        return re;
    }

    private static byte[] tail(byte[] message) {
        byte[] t = new byte[message.length - X25519.KEY_LENGTH];
        System.arraycopy(message, X25519.KEY_LENGTH, t, 0, t.length);
        return t;
    }

    private static byte[] dh(X25519KeyPair local, byte[] remotePublic) throws ProtocolException {
        try {
            return local.dh(remotePublic);
        } catch (IllegalArgumentException ex) {
            throw new ProtocolException("Invalid peer public key", ex);
        }
    }
}
