package javautils.securechannel;

import javautils.crypto.Hkdf;
import javautils.crypto.Sha256;

import java.nio.charset.StandardCharsets;

/**
 * Noise SymmetricState: chaining key {@code ck}, transcript hash {@code h} and a {@link CipherState}.
 */
final class SymmetricState {

    private final CipherState cipher = new CipherState();
    private byte[] ck;
    private byte[] h;

    SymmetricState(String protocolName) {
        byte[] name = protocolName.getBytes(StandardCharsets.US_ASCII);
        if (name.length <= Sha256.DIGEST_LENGTH) {
            h = new byte[Sha256.DIGEST_LENGTH];
            System.arraycopy(name, 0, h, 0, name.length);
        } else {
            h = Sha256.hash(name);
        }
        ck = h.clone();
    }

    void mixKey(byte[] ikm) {
        byte[][] out = Hkdf.noise(ck, ikm, 2);
        ck = out[0];
        cipher.initializeKey(out[1]);
    }

    void mixHash(byte[] data) {
        h = Sha256.hash(h, data);
    }

    byte[] encryptAndHash(byte[] plaintext) throws ProtocolException {
        byte[] ct = cipher.encryptWithAd(h, plaintext);
        mixHash(ct);
        return ct;
    }

    byte[] decryptAndHash(byte[] ciphertext) throws ProtocolException {
        byte[] pt = cipher.decryptWithAd(h, ciphertext);
        mixHash(ciphertext);
        return pt;
    }

    /** Returns {initiator-to-responder, responder-to-initiator} cipher states. */
    CipherState[] split() {
        byte[][] out = Hkdf.noise(ck, new byte[0], 2);
        CipherState c1 = new CipherState();
        CipherState c2 = new CipherState();
        c1.initializeKey(out[0]);
        c2.initializeKey(out[1]);
        cipher.destroy();
        return new CipherState[]{c1, c2};
    }

    byte[] handshakeHash() {
        return h.clone();
    }
}
