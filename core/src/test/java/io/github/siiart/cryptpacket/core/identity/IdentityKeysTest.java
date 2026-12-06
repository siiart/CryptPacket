package io.github.siiart.cryptpacket.core.identity;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import io.github.siiart.cryptpacket.core.crypto.CryptoException;
import io.github.siiart.cryptpacket.core.suite.StaticKey;
import io.github.siiart.cryptpacket.core.trust.Fingerprint;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;

class IdentityKeysTest {

    private static final byte[] BINDING = "handshake hash".getBytes(StandardCharsets.US_ASCII);

    private static final List<List<IdentityAlgorithm>> SETS = List.of(
            List.of(IdentityAlgorithm.ML_DSA_65),
            List.of(IdentityAlgorithm.ED25519),
            List.of(IdentityAlgorithm.ML_DSA_65, IdentityAlgorithm.ED25519));

    @Test
    void everySetOfAlgorithmsSignsAndVerifies() {
        for (List<IdentityAlgorithm> algorithms : SETS) {
            StaticKey identity = IdentityKeys.generate(algorithms);
            byte[] signatures = IdentityKeys.sign(identity.privateKey(), BINDING);
            IdentityKeys.verify(identity.publicKey(), signatures, BINDING);
            assertEquals(algorithms, IdentityKeys.algorithms(identity.privateKey()));
        }
    }

    @Test
    void theKeysCanBeRebuiltFromTheSecretAlone() {
        for (List<IdentityAlgorithm> algorithms : SETS) {
            StaticKey identity = IdentityKeys.generate(algorithms);
            StaticKey rebuilt = IdentityKeys.fromSecret(identity.privateKey());
            assertArrayEquals(identity.publicKey(), rebuilt.publicKey());
            IdentityKeys.verify(identity.publicKey(), IdentityKeys.sign(rebuilt.privateKey(), BINDING), BINDING);
        }
    }

    @Test
    void aSignatureCoversOnlyTheBindingItWasMadeFor() {
        for (List<IdentityAlgorithm> algorithms : SETS) {
            StaticKey identity = IdentityKeys.generate(algorithms);
            byte[] signatures = IdentityKeys.sign(identity.privateKey(), BINDING);
            byte[] other = BINDING.clone();
            other[0] ^= 1;
            assertThrows(CryptoException.class, () -> IdentityKeys.verify(identity.publicKey(), signatures, other));
        }
    }

    @Test
    void anotherServersKeyDoesNotVerify() {
        StaticKey real = IdentityKeys.generate(IdentityAlgorithm.DEFAULT);
        StaticKey other = IdentityKeys.generate(IdentityAlgorithm.DEFAULT);
        byte[] signatures = IdentityKeys.sign(other.privateKey(), BINDING);
        assertThrows(CryptoException.class, () -> IdentityKeys.verify(real.publicKey(), signatures, BINDING));
    }

    @Test
    void bothSignaturesAreRequiredWhenTheIdentityHasTwoKeys() {
        StaticKey both = IdentityKeys.generate(List.of(IdentityAlgorithm.ML_DSA_65, IdentityAlgorithm.ED25519));
        byte[] signatures = IdentityKeys.sign(both.privateKey(), BINDING);

        // Spoil the Ed25519 signature, the last 64 bytes.
        byte[] spoiled = signatures.clone();
        spoiled[spoiled.length - 1] ^= 1;
        assertThrows(CryptoException.class, () -> IdentityKeys.verify(both.publicKey(), spoiled, BINDING));

        // Spoil the ML-DSA signature, which comes first (after its 2-byte length).
        byte[] spoiledFirst = signatures.clone();
        spoiledFirst[10] ^= 1;
        assertThrows(CryptoException.class, () -> IdentityKeys.verify(both.publicKey(), spoiledFirst, BINDING));
    }

    @Test
    void aServerCannotDropAnAlgorithmFromItsKeyList() {
        StaticKey both = IdentityKeys.generate(List.of(IdentityAlgorithm.ML_DSA_65, IdentityAlgorithm.ED25519));
        StaticKey onlyMlDsa = IdentityKeys.fromSecret(Arrays.copyOf(both.privateKey(), 33));
        // The key list is part of what a client pins, so the two identities have different fingerprints.
        assertNotEquals(Fingerprint.of(both.publicKey()), Fingerprint.of(onlyMlDsa.publicKey()));
        // And a signature list for two keys does not fit a key list of one.
        byte[] signatures = IdentityKeys.sign(both.privateKey(), BINDING);
        assertThrows(CryptoException.class, () -> IdentityKeys.verify(onlyMlDsa.publicKey(), signatures, BINDING));
    }

    @Test
    void malformedDataIsRejectedNotMisread() {
        StaticKey identity = IdentityKeys.generate(IdentityAlgorithm.DEFAULT);
        byte[] signatures = IdentityKeys.sign(identity.privateKey(), BINDING);
        byte[] publicPart = identity.publicKey();

        assertThrows(CryptoException.class, () -> IdentityKeys.verify(new byte[0], signatures, BINDING));
        assertThrows(CryptoException.class, () -> IdentityKeys.verify(publicPart, new byte[0], BINDING));
        assertThrows(CryptoException.class,
                () -> IdentityKeys.verify(Arrays.copyOf(publicPart, publicPart.length - 1), signatures, BINDING));
        assertThrows(CryptoException.class,
                () -> IdentityKeys.verify(publicPart, Arrays.copyOf(signatures, signatures.length + 1), BINDING));
        byte[] unknown = publicPart.clone();
        unknown[1] = 99;
        assertThrows(CryptoException.class, () -> IdentityKeys.verify(unknown, signatures, BINDING));
        assertThrows(IllegalArgumentException.class, () -> IdentityKeys.fromSecret(new byte[10]));
        assertThrows(IllegalArgumentException.class, () -> IdentityKeys.generate(List.of()));
    }

    /** The expanded keys are cached per identity; more identities than the cache holds must all keep signing. */
    @Test
    void identitiesSignCorrectlyWhetherOrNotTheirKeysAreStillCached() {
        List<StaticKey> identities = new java.util.ArrayList<>();
        for (int i = 0; i < 7; i++) {
            identities.add(IdentityKeys.generate(SETS.get(i % SETS.size())));
        }
        for (int round = 0; round < 3; round++) {
            for (StaticKey identity : identities) {
                byte[] signatures = IdentityKeys.sign(identity.privateKey(), BINDING);
                IdentityKeys.verify(identity.publicKey(), signatures, BINDING);
            }
        }
    }

    @Test
    void oneIdentityCanSignFromManyThreadsAtOnce() throws Exception {
        for (List<IdentityAlgorithm> algorithms : SETS) {
            StaticKey identity = IdentityKeys.generate(algorithms);
            java.util.concurrent.ExecutorService pool = java.util.concurrent.Executors.newFixedThreadPool(8);
            try {
                List<java.util.concurrent.Future<?>> results = new java.util.ArrayList<>();
                for (int i = 0; i < 64; i++) {
                    byte[] binding = ("binding " + i).getBytes(StandardCharsets.US_ASCII);
                    results.add(pool.submit(() -> {
                        byte[] signatures = IdentityKeys.sign(identity.privateKey(), binding);
                        IdentityKeys.verify(identity.publicKey(), signatures, binding);
                    }));
                }
                for (java.util.concurrent.Future<?> result : results) {
                    result.get();
                }
            } finally {
                pool.shutdownNow();
            }
        }
    }

    @Test
    void theAlgorithmListIsReadFromTextInWireOrder() {
        assertEquals(List.of(IdentityAlgorithm.ML_DSA_65, IdentityAlgorithm.ED25519),
                IdentityAlgorithm.parse("Ed25519 + ml-dsa-65"));
        assertEquals("ml-dsa-65+ed25519", IdentityAlgorithm.describe(IdentityAlgorithm.parse("ed25519+ml-dsa-65")));
        assertThrows(IllegalArgumentException.class, () -> IdentityAlgorithm.parse("rsa"));
        assertThrows(IllegalArgumentException.class, () -> IdentityAlgorithm.parse("ed25519+ed25519"));
        assertThrows(IllegalArgumentException.class, () -> IdentityAlgorithm.parse(""));
    }

    @Test
    void theKeyLengthsInTheTableMatchWhatTheLibraryProduces() {
        for (IdentityAlgorithm algorithm : IdentityAlgorithm.values()) {
            StaticKey identity = IdentityKeys.generate(List.of(algorithm));
            byte[] signatures = IdentityKeys.sign(identity.privateKey(), BINDING);
            assertEquals(1 + 1 + 2 + algorithm.publicKeyLength(), identity.publicKey().length);
            assertEquals(2 + algorithm.signatureLength(), signatures.length);
        }
    }
}
