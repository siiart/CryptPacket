package io.github.siiart.cryptpacket.core.crypto;

import java.security.SecureRandom;
import java.util.function.UnaryOperator;
import org.bouncycastle.crypto.params.MLDSAParameters;
import org.bouncycastle.crypto.params.MLDSAPrivateKeyParameters;
import org.bouncycastle.crypto.params.MLDSAPublicKeyParameters;
import org.bouncycastle.crypto.params.ParametersWithRandom;
import org.bouncycastle.crypto.signers.MLDSASigner;

/** ML-DSA-65 (FIPS 204) over its 32-byte seed, the raw public key and the raw signature. */
public final class MlDsa {

    public static final int SEED_LENGTH = 32;
    public static final int PUBLIC_KEY_LENGTH = 1952;
    public static final int SIGNATURE_LENGTH = 3309;

    private static final MLDSAParameters PARAMETERS = MLDSAParameters.ml_dsa_65;
    private static final SecureRandom RANDOM = new SecureRandom();

    private MlDsa() {
    }

    public static byte[] publicKey(byte[] seed) {
        return privateKey(seed).getPublicKeyParameters().getEncoded();
    }

    /** Signs in the hedged form FIPS 204 recommends (fresh randomness for every signature). */
    public static byte[] sign(byte[] seed, byte[] message) {
        return signer(seed).apply(message);
    }

    /**
     * A signer for one seed. The key is expanded from the seed once, here, and not for every signature; the signer
     * can be shared between threads.
     */
    public static UnaryOperator<byte[]> signer(byte[] seed) {
        MLDSAPrivateKeyParameters key = privateKey(seed);
        return message -> {
            try {
                MLDSASigner signer = new MLDSASigner();
                signer.init(true, new ParametersWithRandom(key, RANDOM));
                signer.update(message, 0, message.length);
                return signer.generateSignature();
            } catch (org.bouncycastle.crypto.CryptoException | RuntimeException e) {
                throw new CryptoException("ML-DSA signing failed", e);
            }
        };
    }

    public static boolean verify(byte[] publicKey, byte[] message, byte[] signature) {
        if (publicKey.length != PUBLIC_KEY_LENGTH || signature.length != SIGNATURE_LENGTH) {
            return false;
        }
        try {
            MLDSASigner signer = new MLDSASigner();
            signer.init(false, new MLDSAPublicKeyParameters(PARAMETERS, publicKey));
            signer.update(message, 0, message.length);
            return signer.verifySignature(signature);
        } catch (RuntimeException e) {
            return false;
        }
    }

    private static MLDSAPrivateKeyParameters privateKey(byte[] seed) {
        if (seed.length != SEED_LENGTH) {
            throw new CryptoException("an ML-DSA seed must be " + SEED_LENGTH + " bytes");
        }
        return new MLDSAPrivateKeyParameters(PARAMETERS, seed);
    }
}
