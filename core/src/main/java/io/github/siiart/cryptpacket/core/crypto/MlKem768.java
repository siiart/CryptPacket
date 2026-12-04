package io.github.siiart.cryptpacket.core.crypto;

import java.security.SecureRandom;
import org.bouncycastle.crypto.AsymmetricCipherKeyPair;
import org.bouncycastle.crypto.SecretWithEncapsulation;
import org.bouncycastle.crypto.generators.MLKEMKeyPairGenerator;
import org.bouncycastle.crypto.kems.MLKEMExtractor;
import org.bouncycastle.crypto.kems.MLKEMGenerator;
import org.bouncycastle.crypto.params.MLKEMKeyGenerationParameters;
import org.bouncycastle.crypto.params.MLKEMParameters;
import org.bouncycastle.crypto.params.MLKEMPrivateKeyParameters;
import org.bouncycastle.crypto.params.MLKEMPublicKeyParameters;

/** ML-KEM-768 (FIPS 203) over the raw key and ciphertext encodings. */
public final class MlKem768 {

    public static final int PUBLIC_KEY_LENGTH = 1184;
    public static final int CIPHERTEXT_LENGTH = 1088;
    public static final int SECRET_LENGTH = 32;

    private MlKem768() {
    }

    /** An ephemeral key pair: the encoded public key and the means to open a ciphertext made for it. */
    public static final class KeyPair {

        private final byte[] publicKey;
        private final MLKEMPrivateKeyParameters privateKey;

        private KeyPair(byte[] publicKey, MLKEMPrivateKeyParameters privateKey) {
            this.publicKey = publicKey;
            this.privateKey = privateKey;
        }

        public byte[] publicKey() {
            return publicKey.clone();
        }

        public byte[] decapsulate(byte[] ciphertext) {
            if (ciphertext.length != CIPHERTEXT_LENGTH) {
                throw new CryptoException("ML-KEM ciphertext must be " + CIPHERTEXT_LENGTH + " bytes");
            }
            try {
                return new MLKEMExtractor(privateKey).extractSecret(ciphertext);
            } catch (RuntimeException e) {
                throw new CryptoException("ML-KEM decapsulation failed", e);
            }
        }
    }

    public record Encapsulation(byte[] ciphertext, byte[] secret) {
    }

    public static KeyPair generate(SecureRandom random) {
        MLKEMKeyPairGenerator generator = new MLKEMKeyPairGenerator();
        generator.init(new MLKEMKeyGenerationParameters(random, MLKEMParameters.ml_kem_768));
        AsymmetricCipherKeyPair pair = generator.generateKeyPair();
        return new KeyPair(((MLKEMPublicKeyParameters) pair.getPublic()).getEncoded(),
                (MLKEMPrivateKeyParameters) pair.getPrivate());
    }

    public static Encapsulation encapsulate(byte[] publicKey, SecureRandom random) {
        if (publicKey.length != PUBLIC_KEY_LENGTH) {
            throw new CryptoException("ML-KEM public key must be " + PUBLIC_KEY_LENGTH + " bytes");
        }
        try {
            // The constructor rejects keys whose coefficients are not reduced (the FIPS 203 input check).
            MLKEMPublicKeyParameters key = new MLKEMPublicKeyParameters(MLKEMParameters.ml_kem_768, publicKey);
            SecretWithEncapsulation result = new MLKEMGenerator(random).generateEncapsulated(key);
            return new Encapsulation(result.getEncapsulation(), result.getSecret());
        } catch (RuntimeException e) {
            throw new CryptoException("ML-KEM encapsulation failed", e);
        }
    }
}
