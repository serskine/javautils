package javautils.crypto;

import java.security.SecureRandom;
import java.util.Base64;

/**
 * An X25519 key pair. The public key can be shared as text via {@link #publicKeyBase64()}.
 */
public final class X25519KeyPair {

    private final byte[] privateKey;
    private final byte[] publicKey;

    private X25519KeyPair(byte[] privateKey) {
        this.privateKey = privateKey.clone();
        this.publicKey = X25519.publicKey(this.privateKey);
    }

    public static X25519KeyPair generate() {
        return generate(new SecureRandom());
    }

    public static X25519KeyPair generate(SecureRandom random) {
        byte[] k = X25519.generatePrivateKey(random);
        try {
            return new X25519KeyPair(k);
        } finally {
            Bytes.wipe(k);
        }
    }

    public static X25519KeyPair fromPrivateKey(byte[] privateKey) {
        if (privateKey == null || privateKey.length != X25519.KEY_LENGTH) {
            throw new IllegalArgumentException("Private key must be 32 bytes");
        }
        return new X25519KeyPair(privateKey);
    }

    public byte[] privateKey() {
        return privateKey.clone();
    }

    public byte[] publicKey() {
        return publicKey.clone();
    }

    public String publicKeyBase64() {
        return Base64.getEncoder().encodeToString(publicKey);
    }

    public static byte[] decodePublicKey(String base64) {
        byte[] k = Base64.getDecoder().decode(base64.trim());
        if (k.length != X25519.KEY_LENGTH) {
            throw new IllegalArgumentException("Public key must be 32 bytes");
        }
        return k;
    }

    /** Computes the DH shared secret with a peer public key. */
    public byte[] dh(byte[] peerPublicKey) {
        return X25519.sharedSecret(privateKey, peerPublicKey);
    }

    /** Best-effort wipe of the private key material. */
    public void destroy() {
        Bytes.wipe(privateKey);
    }

    @Override
    public String toString() {
        return "X25519KeyPair[public=" + publicKeyBase64() + "]";
    }
}
