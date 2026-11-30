package javautils.crypto;

import java.math.BigInteger;

/**
 * Poly1305 one-time authenticator (RFC 8439), implemented with {@link BigInteger}.
 * <p>
 * Educational implementation: BigInteger arithmetic is not constant-time.
 */
public final class Poly1305 {

    public static final int KEY_LENGTH = 32;
    public static final int TAG_LENGTH = 16;

    private static final BigInteger P = BigInteger.ONE.shiftLeft(130).subtract(BigInteger.valueOf(5));
    private static final BigInteger CLAMP = new BigInteger("0ffffffc0ffffffc0ffffffc0fffffff", 16);
    private static final BigInteger MOD_128 = BigInteger.ONE.shiftLeft(128);

    private Poly1305() {
    }

    /** Computes the 16-byte tag of {@code message} under the one-time 32-byte {@code key}. */
    public static byte[] mac(byte[] key, byte[] message) {
        if (key == null || key.length != KEY_LENGTH) {
            throw new IllegalArgumentException("Poly1305 key must be 32 bytes");
        }
        BigInteger r = leToBigInteger(key, 0, 16).and(CLAMP);
        BigInteger s = leToBigInteger(key, 16, 16);
        BigInteger acc = BigInteger.ZERO;
        for (int off = 0; off < message.length; off += 16) {
            int len = Math.min(16, message.length - off);
            BigInteger n = leToBigInteger(message, off, len).setBit(8 * len);
            acc = acc.add(n).multiply(r).mod(P);
        }
        acc = acc.add(s).mod(MOD_128);
        return bigIntegerToLe(acc, TAG_LENGTH);
    }

    static BigInteger leToBigInteger(byte[] b, int off, int len) {
        byte[] be = new byte[len + 1];
        for (int i = 0; i < len; i++) {
            be[len - i] = b[off + i];
        }
        return new BigInteger(be);
    }

    static byte[] bigIntegerToLe(BigInteger v, int len) {
        byte[] be = v.toByteArray();
        byte[] out = new byte[len];
        for (int i = 0; i < len && i < be.length; i++) {
            out[i] = be[be.length - 1 - i];
        }
        return out;
    }
}
