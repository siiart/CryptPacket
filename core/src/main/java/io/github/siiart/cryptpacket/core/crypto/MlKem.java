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

/** The ML-KEM (FIPS 203) parameter sets in use, over the raw key and ciphertext encodings. */
public enum MlKem {

    ML_KEM_768(MLKEMParameters.ml_kem_768, "MLKEM768", 1184, 1088),
    ML_KEM_1024(MLKEMParameters.ml_kem_1024, "MLKEM1024", 1568, 1568);

    public static final int SECRET_LENGTH = 32;

    private final MLKEMParameters parameters;
    private final String noiseName;
    private final int publicKeyLength;
    private final int ciphertextLength;

    MlKem(MLKEMParameters parameters, String noiseName, int publicKeyLength, int ciphertextLength) {
        this.parameters = parameters;
        this.noiseName = noiseName;
        this.publicKeyLength = publicKeyLength;
        this.ciphertextLength = ciphertextLength;
    }

    /** The name used inside a Noise protocol name. */
    public String noiseName() {
        return noiseName;
    }

    public int publicKeyLength() {
        return publicKeyLength;
    }

    public int ciphertextLength() {
        return ciphertextLength;
    }

    /** An ephemeral key pair: the encoded public key and the means to open a ciphertext made for it. */
    public static final class KeyPair {

        private final byte[] publicKey;
        private final MLKEMPrivateKeyParameters privateKey;
        private final int ciphertextLength;

        private KeyPair(byte[] publicKey, MLKEMPrivateKeyParameters privateKey, int ciphertextLength) {
            this.publicKey = publicKey;
            this.privateKey = privateKey;
            this.ciphertextLength = ciphertextLength;
        }

        public byte[] publicKey() {
            return publicKey.clone();
        }

        public byte[] decapsulate(byte[] ciphertext) {
            if (ciphertext.length != ciphertextLength) {
                throw new CryptoException("ML-KEM ciphertext must be " + ciphertextLength + " bytes");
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

    public KeyPair generate(SecureRandom random) {
        MLKEMKeyPairGenerator generator = new MLKEMKeyPairGenerator();
        generator.init(new MLKEMKeyGenerationParameters(random, parameters));
        AsymmetricCipherKeyPair pair = generator.generateKeyPair();
        return new KeyPair(((MLKEMPublicKeyParameters) pair.getPublic()).getEncoded(),
                (MLKEMPrivateKeyParameters) pair.getPrivate(), ciphertextLength);
    }

    public Encapsulation encapsulate(byte[] publicKey, SecureRandom random) {
        if (publicKey.length != publicKeyLength) {
            throw new CryptoException("ML-KEM public key must be " + publicKeyLength + " bytes");
        }
        try {
            // The constructor rejects keys whose coefficients are not reduced (the FIPS 203 input check).
            MLKEMPublicKeyParameters key = new MLKEMPublicKeyParameters(parameters, publicKey);
            SecretWithEncapsulation result = new MLKEMGenerator(random).generateEncapsulated(key);
            return new Encapsulation(result.getEncapsulation(), result.getSecret());
        } catch (RuntimeException e) {
            throw new CryptoException("ML-KEM encapsulation failed", e);
        }
    }
}
