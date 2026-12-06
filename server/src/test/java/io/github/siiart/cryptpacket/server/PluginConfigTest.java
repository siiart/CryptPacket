package io.github.siiart.cryptpacket.server;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.siiart.cryptpacket.core.suite.NoiseNxSuite;
import java.util.List;
import org.junit.jupiter.api.Test;

class PluginConfigTest {

    @Test
    void usesTheDefaultSuiteAndOptionalEncryptionWhenNothingIsSet() throws Exception {
        PluginConfig config = PluginConfig.of(null, null, null);
        assertEquals(List.of(NoiseNxSuite.HYBRID_ID, NoiseNxSuite.DEFAULT_ID, NoiseNxSuite.HYBRID_1024_ID), config.suites());
        assertFalse(config.requireEncryption());
    }

    @Test
    void readsValuesAsYamlOrTomlParsersDeliverThem() throws Exception {
        PluginConfig config = PluginConfig.of(
                List.of("noise-nx-25519-aesgcm-sha256", "noise-nx-25519-chachapoly-sha256"), Boolean.TRUE, null);
        assertEquals(List.of("noise-nx-25519-aesgcm-sha256", "noise-nx-25519-chachapoly-sha256"), config.suites());
        assertTrue(config.requireEncryption());
    }

    @Test
    void rejectsValuesOfTheWrongType() {
        assertThrows(ConfigException.class, () -> PluginConfig.of(null, "yes", null));
        assertThrows(ConfigException.class, () -> PluginConfig.of("noise-nx-25519-chachapoly-sha256", null, null));
        assertThrows(ConfigException.class, () -> PluginConfig.of(List.of(), null, null));
        assertThrows(ConfigException.class, () -> PluginConfig.of(List.of(42), null, null));
    }

    /** For a plugin that cannot start: logins continue only when the setting is plainly off. */
    @Test
    void onlyAnUnsetOrFalseSettingLeavesNoDoubtThatEncryptionIsOptional() {
        assertFalse(PluginConfig.mayRequireEncryption(null));
        assertFalse(PluginConfig.mayRequireEncryption(Boolean.FALSE));
        assertTrue(PluginConfig.mayRequireEncryption(Boolean.TRUE));
        assertTrue(PluginConfig.mayRequireEncryption("true"));
        assertTrue(PluginConfig.mayRequireEncryption("false"));
        assertTrue(PluginConfig.mayRequireEncryption(1));
    }

    @Test
    void rejectsMalformedAndDuplicateSuiteIds() {
        assertThrows(ConfigException.class, () -> PluginConfig.of(List.of("Not A Suite!"), null, null));
        assertThrows(ConfigException.class, () -> PluginConfig.of(
                List.of("noise-nx-25519-aesgcm-sha256", "noise-nx-25519-aesgcm-sha256"), null, null));
    }

    @Test
    void showsSupportInTheServerListUnlessTurnedOff() throws Exception {
        assertTrue(PluginConfig.of(null, null, null).showInServerList());
        assertTrue(PluginConfig.of(null, null, Boolean.TRUE).showInServerList());
        assertFalse(PluginConfig.of(null, null, Boolean.FALSE).showInServerList());
        assertThrows(ConfigException.class, () -> PluginConfig.of(null, null, "false"));
    }
}
