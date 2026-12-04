package io.github.siiart.cryptpacket.core.crypto;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.security.SecureRandom;
import java.util.Arrays;
import org.junit.jupiter.api.Test;

class MlKem768Test {

    private final SecureRandom random = new SecureRandom();

    @Test
    void bothSidesDeriveTheSameSecret() {
        MlKem768.KeyPair pair = MlKem768.generate(random);
        assertEquals(MlKem768.PUBLIC_KEY_LENGTH, pair.publicKey().length);

        MlKem768.Encapsulation sent = MlKem768.encapsulate(pair.publicKey(), random);

        assertEquals(MlKem768.CIPHERTEXT_LENGTH, sent.ciphertext().length);
        assertEquals(MlKem768.SECRET_LENGTH, sent.secret().length);
        assertArrayEquals(sent.secret(), pair.decapsulate(sent.ciphertext()));
    }

    @Test
    void aModifiedCiphertextYieldsAnUnrelatedSecret() {
        MlKem768.KeyPair pair = MlKem768.generate(random);
        MlKem768.Encapsulation sent = MlKem768.encapsulate(pair.publicKey(), random);
        byte[] changed = sent.ciphertext().clone();
        changed[0] ^= 1;

        assertFalse(Arrays.equals(sent.secret(), pair.decapsulate(changed)));
    }

    @Test
    void rejectsWrongLengthsAndUnreducedKeys() {
        MlKem768.KeyPair pair = MlKem768.generate(random);
        assertThrows(CryptoException.class, () -> pair.decapsulate(new byte[MlKem768.CIPHERTEXT_LENGTH - 1]));
        assertThrows(CryptoException.class,
                () -> MlKem768.encapsulate(new byte[MlKem768.PUBLIC_KEY_LENGTH + 1], random));

        byte[] unreduced = new byte[MlKem768.PUBLIC_KEY_LENGTH];
        Arrays.fill(unreduced, (byte) 0xff);
        assertThrows(CryptoException.class, () -> MlKem768.encapsulate(unreduced, random));
    }
}
