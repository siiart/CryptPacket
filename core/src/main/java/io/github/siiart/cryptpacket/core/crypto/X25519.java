package io.github.siiart.cryptpacket.core.crypto;

import java.math.BigInteger;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.security.SecureRandom;
import java.security.spec.NamedParameterSpec;
import java.security.spec.XECPrivateKeySpec;
import java.security.spec.XECPublicKeySpec;
import javax.crypto.KeyAgreement;

/** X25519 over raw 32-byte keys, backed by the JDK provider. */
public final class X25519 {

    public static final int KEY_LENGTH = 32;

    private static final SecureRandom RANDOM = new SecureRandom();
    private static final byte[] BASE_POINT = new byte[KEY_LENGTH];

    static {
        BASE_POINT[0] = 9;
    }

    private X25519() {
    }

    public record KeyPair(byte[] privateKey, byte[] publicKey) {
    }

    public static KeyPair generate() {
        byte[] privateKey = new byte[KEY_LENGTH];
        RANDOM.nextBytes(privateKey);
        return fromPrivate(privateKey);
    }

    public static KeyPair fromPrivate(byte[] privateKey) {
        requireLength(privateKey);
        return new KeyPair(privateKey.clone(), agree(privateKey, BASE_POINT));
    }

    /** Computes the shared secret; rejects low-order peer keys. */
    public static byte[] agree(byte[] privateKey, byte[] peerPublicKey) {
        requireLength(privateKey);
        requireLength(peerPublicKey);
        try {
            KeyFactory factory = KeyFactory.getInstance("X25519");
            PrivateKey priv = factory.generatePrivate(
                    new XECPrivateKeySpec(NamedParameterSpec.X25519, privateKey.clone()));
            PublicKey pub = factory.generatePublic(
                    new XECPublicKeySpec(NamedParameterSpec.X25519, decodeU(peerPublicKey)));
            KeyAgreement agreement = KeyAgreement.getInstance("X25519");
            agreement.init(priv);
            agreement.doPhase(pub, true);
            byte[] secret = agreement.generateSecret();
            if (isAllZero(secret)) {
                throw new CryptoException("low-order public key");
            }
            return secret;
        } catch (GeneralSecurityException e) {
            throw new CryptoException("X25519 failure", e);
        }
    }

    private static BigInteger decodeU(byte[] encoded) {
        byte[] reversed = new byte[KEY_LENGTH];
        for (int i = 0; i < KEY_LENGTH; i++) {
            reversed[i] = encoded[KEY_LENGTH - 1 - i];
        }
        reversed[0] &= 0x7f;
        return new BigInteger(1, reversed);
    }

    private static boolean isAllZero(byte[] data) {
        int acc = 0;
        for (byte b : data) {
            acc |= b;
        }
        return acc == 0;
    }

    private static void requireLength(byte[] key) {
        if (key == null || key.length != KEY_LENGTH) {
            throw new CryptoException("X25519 key must be 32 bytes");
        }
    }
}
