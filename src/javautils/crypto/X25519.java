package javautils.crypto;

import java.math.BigInteger;
import java.security.SecureRandom;

/**
 * X25519 Diffie-Hellman function (RFC 7748) using a Montgomery ladder over {@link BigInteger}.
 * <p>
 * Educational implementation: BigInteger arithmetic is not constant-time and may leak
 * timing information about private keys.
 */
public final class X25519 {

    public static final int KEY_LENGTH = 32;

    private static final BigInteger P = BigInteger.ONE.shiftLeft(255).subtract(BigInteger.valueOf(19));
    private static final BigInteger A24 = BigInteger.valueOf(121665);
    private static final BigInteger P_MINUS_2 = P.subtract(BigInteger.TWO);
    private static final byte[] BASE_POINT = new byte[KEY_LENGTH];

    static {
        BASE_POINT[0] = 9;
    }

    private X25519() {
    }

    /** Generates a random 32-byte private key. */
    public static byte[] generatePrivateKey(SecureRandom random) {
        byte[] k = new byte[KEY_LENGTH];
        random.nextBytes(k);
        return k;
    }

    /** Computes the public key {@code X25519(privateKey, 9)}. */
    public static byte[] publicKey(byte[] privateKey) {
        return scalarMult(privateKey, BASE_POINT);
    }

    /**
     * Computes the shared secret {@code X25519(privateKey, peerPublicKey)}.
     *
     * @throws IllegalArgumentException if the result is all zeros (peer sent a low-order point)
     */
    public static byte[] sharedSecret(byte[] privateKey, byte[] peerPublicKey) {
        byte[] s = scalarMult(privateKey, peerPublicKey);
        int acc = 0;
        for (byte b : s) {
            acc |= b;
        }
        if (acc == 0) {
            throw new IllegalArgumentException("X25519 produced an all-zero shared secret");
        }
        return s;
    }

    /** Raw X25519 function. */
    public static byte[] scalarMult(byte[] scalar, byte[] uCoordinate) {
        if (scalar == null || scalar.length != KEY_LENGTH || uCoordinate == null || uCoordinate.length != KEY_LENGTH) {
            throw new IllegalArgumentException("X25519 inputs must be 32 bytes");
        }
        byte[] k = scalar.clone();
        k[0] &= (byte) 248;
        k[31] &= 127;
        k[31] |= 64;
        BigInteger kInt = Poly1305.leToBigInteger(k, 0, KEY_LENGTH);
        Bytes.wipe(k);

        byte[] u = uCoordinate.clone();
        u[31] &= 127;
        BigInteger x1 = Poly1305.leToBigInteger(u, 0, KEY_LENGTH).mod(P);

        BigInteger x2 = BigInteger.ONE, z2 = BigInteger.ZERO, x3 = x1, z3 = BigInteger.ONE;
        boolean swap = false;
        for (int t = 254; t >= 0; t--) {
            boolean kt = kInt.testBit(t);
            if (swap ^ kt) {
                BigInteger tmp = x2;
                x2 = x3;
                x3 = tmp;
                tmp = z2;
                z2 = z3;
                z3 = tmp;
            }
            swap = kt;
            BigInteger a = x2.add(z2).mod(P);
            BigInteger aa = a.multiply(a).mod(P);
            BigInteger b = x2.subtract(z2).mod(P);
            BigInteger bb = b.multiply(b).mod(P);
            BigInteger e = aa.subtract(bb).mod(P);
            BigInteger c = x3.add(z3).mod(P);
            BigInteger d = x3.subtract(z3).mod(P);
            BigInteger da = d.multiply(a).mod(P);
            BigInteger cb = c.multiply(b).mod(P);
            BigInteger sum = da.add(cb);
            BigInteger diff = da.subtract(cb);
            x3 = sum.multiply(sum).mod(P);
            z3 = x1.multiply(diff.multiply(diff)).mod(P);
            x2 = aa.multiply(bb).mod(P);
            z2 = e.multiply(aa.add(A24.multiply(e))).mod(P);
        }
        if (swap) {
            x2 = x3;
            z2 = z3;
        }
        BigInteger result = x2.multiply(z2.modPow(P_MINUS_2, P)).mod(P);
        return Poly1305.bigIntegerToLe(result, KEY_LENGTH);
    }
}
