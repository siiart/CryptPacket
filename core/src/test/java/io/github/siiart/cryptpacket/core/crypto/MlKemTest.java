package io.github.siiart.cryptpacket.core.crypto;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.security.SecureRandom;
import java.util.Arrays;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

class MlKemTest {

    private final SecureRandom random = new SecureRandom();

    /** The sizes FIPS 203 gives for the two parameter sets. */
    @Test
    void hasTheStandardEncodedSizes() {
        assertEquals(1184, MlKem.ML_KEM_768.publicKeyLength());
        assertEquals(1088, MlKem.ML_KEM_768.ciphertextLength());
        assertEquals(1568, MlKem.ML_KEM_1024.publicKeyLength());
        assertEquals(1568, MlKem.ML_KEM_1024.ciphertextLength());
    }

    @ParameterizedTest
    @EnumSource(MlKem.class)
    void bothSidesDeriveTheSameSecret(MlKem kem) {
        MlKem.KeyPair pair = kem.generate(random);
        assertEquals(kem.publicKeyLength(), pair.publicKey().length);

        MlKem.Encapsulation sent = kem.encapsulate(pair.publicKey(), random);

        assertEquals(kem.ciphertextLength(), sent.ciphertext().length);
        assertEquals(MlKem.SECRET_LENGTH, sent.secret().length);
        assertArrayEquals(sent.secret(), pair.decapsulate(sent.ciphertext()));
    }

    @ParameterizedTest
    @EnumSource(MlKem.class)
    void aModifiedCiphertextYieldsAnUnrelatedSecret(MlKem kem) {
        MlKem.KeyPair pair = kem.generate(random);
        MlKem.Encapsulation sent = kem.encapsulate(pair.publicKey(), random);
        byte[] changed = sent.ciphertext().clone();
        changed[0] ^= 1;

        assertFalse(Arrays.equals(sent.secret(), pair.decapsulate(changed)));
    }

    @ParameterizedTest
    @EnumSource(MlKem.class)
    void rejectsWrongLengthsAndUnreducedKeys(MlKem kem) {
        MlKem.KeyPair pair = kem.generate(random);
        assertThrows(CryptoException.class, () -> pair.decapsulate(new byte[kem.ciphertextLength() - 1]));
        assertThrows(CryptoException.class, () -> kem.encapsulate(new byte[kem.publicKeyLength() + 1], random));

        byte[] unreduced = new byte[kem.publicKeyLength()];
        Arrays.fill(unreduced, (byte) 0xff);
        assertThrows(CryptoException.class, () -> kem.encapsulate(unreduced, random));
    }
}
