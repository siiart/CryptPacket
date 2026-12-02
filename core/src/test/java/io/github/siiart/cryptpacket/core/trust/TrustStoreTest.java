package io.github.siiart.cryptpacket.core.trust;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Optional;
import org.junit.jupiter.api.Test;

class TrustStoreTest {

    private static final byte[] KEY_A = {1, 2, 3};
    private static final byte[] KEY_B = {4, 5, 6};
    private static final String FP_A = Fingerprint.of(KEY_A);
    private static final String FP_B = Fingerprint.of(KEY_B);

    @Test
    void emptyUntilPinned() {
        InMemoryTrustStore store = new InMemoryTrustStore();
        assertEquals(Optional.empty(), store.pinned("host:1", "suite"));
        assertFalse(store.expectsSecure("host:1"));

        assertTrue(store.pinIfAbsent("host:1", "suite", FP_A));

        assertEquals(Optional.of(FP_A), store.pinned("host:1", "suite"));
        assertTrue(store.expectsSecure("host:1"));
    }

    @Test
    void pinIfAbsentNeverOverwrites() {
        InMemoryTrustStore store = new InMemoryTrustStore();
        assertTrue(store.pinIfAbsent("host:1", "suite", FP_A));
        assertFalse(store.pinIfAbsent("host:1", "suite", FP_B));
        assertEquals(Optional.of(FP_A), store.pinned("host:1", "suite"));
    }

    @Test
    void replaceOverwrites() {
        InMemoryTrustStore store = new InMemoryTrustStore();
        store.pinIfAbsent("host:1", "suite", FP_A);
        store.replace("host:1", "suite", FP_B);
        assertEquals(Optional.of(FP_B), store.pinned("host:1", "suite"));
    }

    @Test
    void pinsAreScopedByServerAndSuite() {
        InMemoryTrustStore store = new InMemoryTrustStore();
        store.pinIfAbsent("host:1", "suite-a", FP_A);
        assertEquals(Optional.empty(), store.pinned("host:1", "suite-b"));
        assertEquals(Optional.empty(), store.pinned("host:2", "suite-a"));
        assertFalse(store.expectsSecure("host:2"));
    }

    @Test
    void fingerprintIsStableAndKeySpecific() {
        assertTrue(FP_A.startsWith("SHA256:"));
        assertEquals(FP_A, Fingerprint.of(KEY_A));
        assertNotEquals(FP_A, FP_B);
    }
}
