package io.github.siiart.cryptpacket.core.suite;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class SuiteRegistryTest {

    @Test
    void rejectsInvalidSuiteIds() {
        assertThrows(IllegalArgumentException.class, () -> SuiteRegistry.of(new NoiseNxSuite("../x")));
        assertThrows(IllegalArgumentException.class, () -> SuiteRegistry.of(new NoiseNxSuite("Bad Id")));
        assertThrows(IllegalArgumentException.class, () -> SuiteRegistry.of(new NoiseNxSuite("-leading")));
    }

    @Test
    void rejectsDuplicateSuiteIds() {
        assertThrows(IllegalArgumentException.class,
                () -> SuiteRegistry.of(new NoiseNxSuite("a"), new NoiseNxSuite("a")));
    }

    @Test
    void findsRegisteredSuites() {
        assertTrue(SuiteRegistry.defaults().find(NoiseNxSuite.DEFAULT_ID).isPresent());
        assertTrue(SuiteRegistry.defaults().find(NoiseNxSuite.AES_GCM_ID).isPresent());
        assertTrue(SuiteRegistry.defaults().find(NoiseNxSuite.HYBRID_ID).isPresent());
        assertTrue(SuiteRegistry.defaults().find(NoiseNxSuite.HYBRID_AES_GCM_ID).isPresent());
        assertTrue(SuiteRegistry.defaults().find("noise-nxhfs-25519+mlkem1024-chachapoly-sha256").isPresent());
        assertTrue(SuiteRegistry.defaults().find("noise-nxhfs-25519+mlkem1024-aesgcm-sha256").isPresent());
    }
}