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
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

/**
 * Cross-checks the bundled ML-KEM against the JDK's own implementation, which exists from Java 24. The Gradle task
 * {@code testJdk25} runs it; on older runtimes it is skipped.
 */
class MlKemJdkInteropTest {

    @BeforeAll
    static void needsJdkMlKem() {
        assumeTrue(Runtime.version().feature() >= 24, "the JDK has no ML-KEM before Java 24");
    }

    private static String jdkName(MlKem kem) {
        return kem == MlKem.ML_KEM_768 ? "ML-KEM-768" : "ML-KEM-1024";
    }

    private static byte[] raw(MlKem kem, PublicKey key) {
        byte[] x509 = key.getEncoded();
        return Arrays.copyOfRange(x509, x509.length - kem.publicKeyLength(), x509.length);
    }

    @ParameterizedTest
    @EnumSource(MlKem.class)
    void theJdkOpensWhatWeEncapsulate(MlKem kem) throws Exception {
        KeyPair jdk = KeyPairGenerator.getInstance(jdkName(kem)).generateKeyPair();

        MlKem.Encapsulation sent = kem.encapsulate(raw(kem, jdk.getPublic()), new SecureRandom());
        byte[] opened = KEM.getInstance("ML-KEM").newDecapsulator(jdk.getPrivate())
                .decapsulate(sent.ciphertext()).getEncoded();

        assertArrayEquals(sent.secret(), opened);
    }

    @ParameterizedTest
    @EnumSource(MlKem.class)
    void weOpenWhatTheJdkEncapsulates(MlKem kem) throws Exception {
        MlKem.KeyPair ours = kem.generate(new SecureRandom());
        // The X.509 header is the same for every key of one parameter set, so take it from a JDK key.
        byte[] x509 = KeyPairGenerator.getInstance(jdkName(kem)).generateKeyPair().getPublic().getEncoded();
        System.arraycopy(ours.publicKey(), 0, x509, x509.length - kem.publicKeyLength(), kem.publicKeyLength());
        PublicKey theirs = KeyFactory.getInstance("ML-KEM").generatePublic(new X509EncodedKeySpec(x509));

        KEM.Encapsulated sent = KEM.getInstance("ML-KEM").newEncapsulator(theirs).encapsulate();

        assertArrayEquals(sent.key().getEncoded(), ours.decapsulate(sent.encapsulation()));
    }
}
