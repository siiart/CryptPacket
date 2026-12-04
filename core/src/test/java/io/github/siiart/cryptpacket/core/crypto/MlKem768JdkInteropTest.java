package io.github.siiart.cryptpacket.core.crypto;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.PublicKey;
import java.security.SecureRandom;
import java.security.spec.X509EncodedKeySpec;
import java.util.Arrays;
import javax.crypto.KEM;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * Cross-checks the bundled ML-KEM against the JDK's own implementation, which exists from Java 24. The Gradle task
 * {@code testJdk25} runs it; on older runtimes it is skipped.
 */
class MlKem768JdkInteropTest {

    @BeforeAll
    static void needsJdkMlKem() {
        assumeTrue(Runtime.version().feature() >= 24, "the JDK has no ML-KEM before Java 24");
    }

    private static byte[] raw(PublicKey key) {
        byte[] x509 = key.getEncoded();
        return Arrays.copyOfRange(x509, x509.length - MlKem768.PUBLIC_KEY_LENGTH, x509.length);
    }

    @Test
    void theJdkOpensWhatWeEncapsulate() throws Exception {
        KeyPair jdk = KeyPairGenerator.getInstance("ML-KEM-768").generateKeyPair();

        MlKem768.Encapsulation sent = MlKem768.encapsulate(raw(jdk.getPublic()), new SecureRandom());
        byte[] opened = KEM.getInstance("ML-KEM").newDecapsulator(jdk.getPrivate())
                .decapsulate(sent.ciphertext()).getEncoded();

        assertArrayEquals(sent.secret(), opened);
    }

    @Test
    void weOpenWhatTheJdkEncapsulates() throws Exception {
        MlKem768.KeyPair ours = MlKem768.generate(new SecureRandom());
        // The X.509 header is the same for every ML-KEM-768 key, so take it from a JDK key.
        byte[] x509 = KeyPairGenerator.getInstance("ML-KEM-768").generateKeyPair().getPublic().getEncoded();
        System.arraycopy(ours.publicKey(), 0, x509, x509.length - MlKem768.PUBLIC_KEY_LENGTH,
                MlKem768.PUBLIC_KEY_LENGTH);
        PublicKey theirs = KeyFactory.getInstance("ML-KEM").generatePublic(new X509EncodedKeySpec(x509));

        KEM.Encapsulated sent = KEM.getInstance("ML-KEM").newEncapsulator(theirs).encapsulate();

        assertArrayEquals(sent.key().getEncoded(), ours.decapsulate(sent.encapsulation()));
    }
}
