package javautils.crypto;

/**
 * HKDF with HMAC-SHA256 (RFC 5869), plus the fixed-output variant used by the Noise protocol framework.
 */
public final class Hkdf {

    private Hkdf() {
    }

    /** HKDF-Extract: PRK = HMAC(salt, ikm). An empty salt is replaced by 32 zero bytes. */
    public static byte[] extract(byte[] salt, byte[] ikm) {
        byte[] s = (salt == null || salt.length == 0) ? new byte[HmacSha256.MAC_LENGTH] : salt;
        return HmacSha256.mac(s, ikm);
    }

    /** HKDF-Expand: derives {@code length} bytes of output keying material from a PRK. */
    public static byte[] expand(byte[] prk, byte[] info, int length) {
        if (length < 0 || length > 255 * HmacSha256.MAC_LENGTH) {
            throw new IllegalArgumentException("Invalid HKDF output length: " + length);
        }
        byte[] out = new byte[length];
        byte[] t = new byte[0];
        int off = 0;
        for (int i = 1; off < length; i++) {
            t = HmacSha256.mac(prk, t, info == null ? new byte[0] : info, new byte[]{(byte) i});
            int n = Math.min(t.length, length - off);
            System.arraycopy(t, 0, out, off, n);
            off += n;
        }
        return out;
    }

    /**
     * Noise-style HKDF(chainingKey, ikm, numOutputs): returns 2 or 3 outputs of 32 bytes each.
     */
    public static byte[][] noise(byte[] chainingKey, byte[] ikm, int numOutputs) {
        if (numOutputs < 2 || numOutputs > 3) {
            throw new IllegalArgumentException("numOutputs must be 2 or 3");
        }
        byte[] tempKey = HmacSha256.mac(chainingKey, ikm);
        byte[][] out = new byte[numOutputs][];
        out[0] = HmacSha256.mac(tempKey, new byte[]{1});
        out[1] = HmacSha256.mac(tempKey, out[0], new byte[]{2});
        if (numOutputs == 3) {
            out[2] = HmacSha256.mac(tempKey, out[1], new byte[]{3});
        }
        Bytes.wipe(tempKey);
        return out;
    }
}
