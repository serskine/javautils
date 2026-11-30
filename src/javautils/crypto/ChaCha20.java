package javautils.crypto;

/**
 * ChaCha20 stream cipher (RFC 8439: 256-bit key, 96-bit nonce, 32-bit block counter).
 */
public final class ChaCha20 {

    public static final int KEY_LENGTH = 32;
    public static final int NONCE_LENGTH = 12;
    public static final int BLOCK_LENGTH = 64;

    private ChaCha20() {
    }

    /** Produces one 64-byte keystream block. */
    public static byte[] block(byte[] key, int counter, byte[] nonce) {
        checkParams(key, nonce);
        int[] state = new int[16];
        state[0] = 0x61707865;
        state[1] = 0x3320646e;
        state[2] = 0x79622d32;
        state[3] = 0x6b206574;
        for (int i = 0; i < 8; i++) {
            state[4 + i] = Bytes.readIntLE(key, 4 * i);
        }
        state[12] = counter;
        for (int i = 0; i < 3; i++) {
            state[13 + i] = Bytes.readIntLE(nonce, 4 * i);
        }
        int[] x = state.clone();
        for (int i = 0; i < 10; i++) {
            quarterRound(x, 0, 4, 8, 12);
            quarterRound(x, 1, 5, 9, 13);
            quarterRound(x, 2, 6, 10, 14);
            quarterRound(x, 3, 7, 11, 15);
            quarterRound(x, 0, 5, 10, 15);
            quarterRound(x, 1, 6, 11, 12);
            quarterRound(x, 2, 7, 8, 13);
            quarterRound(x, 3, 4, 9, 14);
        }
        byte[] out = new byte[BLOCK_LENGTH];
        for (int i = 0; i < 16; i++) {
            Bytes.writeIntLE(x[i] + state[i], out, 4 * i);
        }
        return out;
    }

    /** XORs {@code input} with the keystream starting at block {@code initialCounter}. */
    public static byte[] xor(byte[] key, int initialCounter, byte[] nonce, byte[] input) {
        checkParams(key, nonce);
        long blocks = (input.length + BLOCK_LENGTH - 1L) / BLOCK_LENGTH;
        if ((initialCounter & 0xffffffffL) + blocks > 0x1_0000_0000L) {
            throw new IllegalArgumentException("ChaCha20 block counter would overflow");
        }
        byte[] out = new byte[input.length];
        int counter = initialCounter;
        for (int off = 0; off < input.length; off += BLOCK_LENGTH, counter++) {
            byte[] ks = block(key, counter, nonce);
            int n = Math.min(BLOCK_LENGTH, input.length - off);
            for (int i = 0; i < n; i++) {
                out[off + i] = (byte) (input[off + i] ^ ks[i]);
            }
        }
        return out;
    }

    private static void quarterRound(int[] x, int a, int b, int c, int d) {
        x[a] += x[b];
        x[d] = Integer.rotateLeft(x[d] ^ x[a], 16);
        x[c] += x[d];
        x[b] = Integer.rotateLeft(x[b] ^ x[c], 12);
        x[a] += x[b];
        x[d] = Integer.rotateLeft(x[d] ^ x[a], 8);
        x[c] += x[d];
        x[b] = Integer.rotateLeft(x[b] ^ x[c], 7);
    }

    private static void checkParams(byte[] key, byte[] nonce) {
        if (key == null || key.length != KEY_LENGTH) {
            throw new IllegalArgumentException("ChaCha20 key must be 32 bytes");
        }
        if (nonce == null || nonce.length != NONCE_LENGTH) {
            throw new IllegalArgumentException("ChaCha20 nonce must be 12 bytes");
        }
    }
}
