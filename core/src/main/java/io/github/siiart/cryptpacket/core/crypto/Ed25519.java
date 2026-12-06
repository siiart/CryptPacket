package io.github.siiart.cryptpacket.core.crypto;

import java.util.function.UnaryOperator;
import org.bouncycastle.crypto.params.Ed25519PrivateKeyParameters;
import org.bouncycastle.crypto.params.Ed25519PublicKeyParameters;
import org.bouncycastle.crypto.signers.Ed25519Signer;

/** Ed25519 (RFC 8032) over its 32-byte seed, the raw public key and the raw signature. */
public final class Ed25519 {

    public static final int SEED_LENGTH = 32;
    public static final int PUBLIC_KEY_LENGTH = 32;
    public static final int SIGNATURE_LENGTH = 64;

    private Ed25519() {
    }

    public static byte[] publicKey(byte[] seed) {
        return privateKey(seed).generatePublicKey().getEncoded();
    }

    public static byte[] sign(byte[] seed, byte[] message) {
        return signer(seed).apply(message);
    }

    /** A signer for one seed, which can be shared between threads. */
    public static UnaryOperator<byte[]> signer(byte[] seed) {
        Ed25519PrivateKeyParameters key = privateKey(seed);
        return message -> {
            try {
                Ed25519Signer signer = new Ed25519Signer();
                signer.init(true, key);
                signer.update(message, 0, message.length);
                return signer.generateSignature();
            } catch (RuntimeException e) {
                throw new CryptoException("Ed25519 signing failed", e);
            }
        };
    }

    public static boolean verify(byte[] publicKey, byte[] message, byte[] signature) {
        if (publicKey.length != PUBLIC_KEY_LENGTH || signature.length != SIGNATURE_LENGTH) {
            return false;
        }
        try {
            Ed25519Signer signer = new Ed25519Signer();
            signer.init(false, new Ed25519PublicKeyParameters(publicKey, 0));
            signer.update(message, 0, message.length);
            return signer.verifySignature(signature);
        } catch (RuntimeException e) {
            return false;
        }
    }

    private static Ed25519PrivateKeyParameters privateKey(byte[] seed) {
        if (seed.length != SEED_LENGTH) {
            throw new CryptoException("an Ed25519 seed must be " + SEED_LENGTH + " bytes");
        }
        return new Ed25519PrivateKeyParameters(seed, 0);
    }
}
