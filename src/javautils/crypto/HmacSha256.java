package javautils.crypto;

/**
 * HMAC-SHA256 (RFC 2104) implemented on top of {@link Sha256}.
 */
public final class HmacSha256 {

    public static final int MAC_LENGTH = Sha256.DIGEST_LENGTH;

    private HmacSha256() {
    }

    /** Computes HMAC-SHA256(key, concatenation of data parts). */
    public static byte[] mac(byte[] key, byte[]... data) {
        byte[] k = key.length > Sha256.BLOCK_LENGTH ? Sha256.hash(key) : key;
        byte[] ipad = new byte[Sha256.BLOCK_LENGTH];
        byte[] opad = new byte[Sha256.BLOCK_LENGTH];
        for (int i = 0; i < Sha256.BLOCK_LENGTH; i++) {
            byte kb = i < k.length ? k[i] : 0;
            ipad[i] = (byte) (kb ^ 0x36);
            opad[i] = (byte) (kb ^ 0x5c);
        }
        Sha256 inner = new Sha256().update(ipad);
        for (byte[] d : data) {
            inner.update(d);
        }
        byte[] innerHash = inner.digest();
        byte[] result = new Sha256().update(opad).update(innerHash).digest();
        Bytes.wipe(ipad);
        Bytes.wipe(opad);
        return result;
    }
}
