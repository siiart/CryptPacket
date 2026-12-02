package io.github.siiart.cryptpacket.core.noise;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.security.spec.AlgorithmParameterSpec;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.IvParameterSpec;

/** The AEAD functions of the Noise specification that CryptPacket supports; both use 32-byte keys and 16-byte tags. */
public enum NoiseCipher {

    CHACHA_POLY("ChaChaPoly", "ChaCha20-Poly1305", "ChaCha20", ByteOrder.LITTLE_ENDIAN),
    AES_GCM("AESGCM", "AES/GCM/NoPadding", "AES", ByteOrder.BIG_ENDIAN);

    private final String noiseName;
    private final String transformation;
    private final String keyAlgorithm;
    private final ByteOrder counterOrder;

    NoiseCipher(String noiseName, String transformation, String keyAlgorithm, ByteOrder counterOrder) {
        this.noiseName = noiseName;
        this.transformation = transformation;
        this.keyAlgorithm = keyAlgorithm;
        this.counterOrder = counterOrder;
    }

    /** The name used in the Noise protocol name, e.g. {@code ChaChaPoly}. */
    public String noiseName() {
        return noiseName;
    }

    String transformation() {
        return transformation;
    }

    String keyAlgorithm() {
        return keyAlgorithm;
    }

    /** Four zero bytes followed by the 64-bit counter, in the byte order the cipher defines. */
    AlgorithmParameterSpec parameters(long counter) {
        byte[] iv = ByteBuffer.allocate(12).order(counterOrder).putInt(0).putLong(counter).array();
        return this == AES_GCM ? new GCMParameterSpec(CipherState.TAG_LENGTH * 8, iv) : new IvParameterSpec(iv);
    }
}
