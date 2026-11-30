package dev.cryptpacket.core.trust;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class TrustStoreTest {

    private static final byte[] KEY_A = {1, 2, 3};
    private static final byte[] KEY_B = {4, 5, 6};

    @Test
    void unknownUntilRemembered() {
        InMemoryTrustStore store = new InMemoryTrustStore();
        assertEquals(TrustDecision.UNKNOWN, store.check("host:1", "suite", KEY_A));
        assertFalse(store.expectsSecure("host:1"));

        store.remember("host:1", "suite", KEY_A);

        assertEquals(TrustDecision.TRUSTED, store.check("host:1", "suite", KEY_A));
        assertTrue(store.expectsSecure("host:1"));
    }

    @Test
    void reportsChangedKey() {
        InMemoryTrustStore store = new InMemoryTrustStore();
        store.remember("host:1", "suite", KEY_A);
        assertEquals(TrustDecision.CHANGED, store.check("host:1", "suite", KEY_B));
    }

    @Test
    void pinsAreScopedByServerAndSuite() {
        InMemoryTrustStore store = new InMemoryTrustStore();
        store.remember("host:1", "suite-a", KEY_A);
        assertEquals(TrustDecision.UNKNOWN, store.check("host:1", "suite-b", KEY_A));
        assertEquals(TrustDecision.UNKNOWN, store.check("host:2", "suite-a", KEY_A));
        assertFalse(store.expectsSecure("host:2"));
    }

    @Test
    void fingerprintIsStableAndKeySpecific() {
        String fingerprint = Fingerprint.of(KEY_A);
        assertTrue(fingerprint.startsWith("SHA256:"));
        assertEquals(fingerprint, Fingerprint.of(KEY_A));
        assertNotEquals(fingerprint, Fingerprint.of(KEY_B));
    }
}
