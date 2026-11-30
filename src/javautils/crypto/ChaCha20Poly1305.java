package javautils.crypto;

/**
 * ChaCha20-Poly1305 AEAD construction (RFC 8439 section 2.8).
 * Output of {@link #encrypt} is {@code ciphertext || 16-byte tag}.
 */
public final class ChaCha20Poly1305 {

    public static final int KEY_LENGTH = ChaCha20.KEY_LENGTH;
    public static final int NONCE_LENGTH = ChaCha20.NONCE_LENGTH;
    public static final int TAG_LENGTH = Poly1305.TAG_LENGTH;

    private ChaCha20Poly1305() {
    }

    public static byte[] encrypt(byte[] key, byte[] nonce, byte[] aad, byte[] plaintext) {
        byte[] ad = aad == null ? new byte[0] : aad;
        byte[] ciphertext = ChaCha20.xor(key, 1, nonce, plaintext);
        byte[] tag = tag(key, nonce, ad, ciphertext);
        return Bytes.concat(ciphertext, tag);
    }

    /**
     * Decrypts and verifies {@code ciphertext || tag}.
     *
     * @throws AeadException if authentication fails
     */
    public static byte[] decrypt(byte[] key, byte[] nonce, byte[] aad, byte[] ciphertextAndTag) throws AeadException {
        if (ciphertextAndTag == null || ciphertextAndTag.length < TAG_LENGTH) {
            throw new AeadException("Ciphertext too short");
        }
        byte[] ad = aad == null ? new byte[0] : aad;
        int ctLen = ciphertextAndTag.length - TAG_LENGTH;
        byte[] ciphertext = new byte[ctLen];
        byte[] receivedTag = new byte[TAG_LENGTH];
        System.arraycopy(ciphertextAndTag, 0, ciphertext, 0, ctLen);
        System.arraycopy(ciphertextAndTag, ctLen, receivedTag, 0, TAG_LENGTH);
        byte[] expectedTag = tag(key, nonce, ad, ciphertext);
        if (!Bytes.constantTimeEquals(expectedTag, receivedTag)) {
            throw new AeadException("Authentication failed");
        }
        return ChaCha20.xor(key, 1, nonce, ciphertext);
    }

    private static byte[] tag(byte[] key, byte[] nonce, byte[] aad, byte[] ciphertext) {
        byte[] block0 = ChaCha20.block(key, 0, nonce);
        byte[] otk = new byte[Poly1305.KEY_LENGTH];
        System.arraycopy(block0, 0, otk, 0, otk.length);
        Bytes.wipe(block0);
        int aadPadded = pad16(aad.length);
        int ctPadded = pad16(ciphertext.length);
        byte[] macData = new byte[aadPadded + ctPadded + 16];
        System.arraycopy(aad, 0, macData, 0, aad.length);
        System.arraycopy(ciphertext, 0, macData, aadPadded, ciphertext.length);
        Bytes.writeLongLE(aad.length, macData, aadPadded + ctPadded);
        Bytes.writeLongLE(ciphertext.length, macData, aadPadded + ctPadded + 8);
        byte[] tag = Poly1305.mac(otk, macData);
        Bytes.wipe(otk);
        return tag;
    }

    private static int pad16(int len) {
        return (len + 15) & ~15;
    }

    /** Thrown when AEAD authentication fails. */
    public static final class AeadException extends Exception {
        public AeadException(String message) {
            super(message);
        }
    }
}
