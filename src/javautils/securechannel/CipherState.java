package javautils.securechannel;

import javautils.crypto.Bytes;
import javautils.crypto.ChaCha20Poly1305;

/**
 * Noise CipherState: an AEAD key plus a 64-bit message counter used as the implicit nonce.
 * Because nonces are implicit and strictly increasing, any replayed, reordered or dropped
 * ciphertext fails authentication.
 */
final class CipherState {

    private byte[] key;
    private long nonce;

    void initializeKey(byte[] newKey) {
        Bytes.wipe(key);
        key = newKey == null ? null : newKey.clone();
        nonce = 0;
    }

    boolean hasKey() {
        return key != null;
    }

    byte[] encryptWithAd(byte[] ad, byte[] plaintext) throws ProtocolException {
        if (key == null) {
            return plaintext.clone();
        }
        checkNonce();
        byte[] ct = ChaCha20Poly1305.encrypt(key, nonceBytes(nonce), ad, plaintext);
        nonce++;
        return ct;
    }

    byte[] decryptWithAd(byte[] ad, byte[] ciphertext) throws ProtocolException {
        if (key == null) {
            return ciphertext.clone();
        }
        checkNonce();
        try {
            byte[] pt = ChaCha20Poly1305.decrypt(key, nonceBytes(nonce), ad, ciphertext);
            nonce++;
            return pt;
        } catch (ChaCha20Poly1305.AeadException e) {
            throw new ProtocolException("Message authentication failed (tampered, replayed or out of order)", e);
        }
    }

    void destroy() {
        Bytes.wipe(key);
        key = null;
    }

    private void checkNonce() throws ProtocolException {
        // 2^64-1 is reserved by Noise; never reuse a nonce.
        if (nonce == -1L) {
            throw new ProtocolException("Nonce space exhausted; a new session is required");
        }
    }

    static byte[] nonceBytes(long n) {
        byte[] nonce = new byte[ChaCha20Poly1305.NONCE_LENGTH];
        Bytes.writeLongLE(n, nonce, 4);
        return nonce;
    }
}
