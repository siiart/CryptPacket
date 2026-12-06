package io.github.siiart.cryptpacket.server;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.siiart.cryptpacket.core.identity.IdentityAlgorithm;
import io.github.siiart.cryptpacket.core.suite.NoiseNxSuite;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class TomlConfigTest {

    @TempDir
    Path directory;

    @Test
    void defaultTextParsesToTheDefaults() throws ConfigException {
        PluginConfig config = TomlConfig.parse(TomlConfig.DEFAULT_TEXT);
        assertEquals(List.of(NoiseNxSuite.HYBRID_ID, NoiseNxSuite.DEFAULT_ID, NoiseNxSuite.HYBRID_1024_ID), config.suites());
        assertFalse(config.requireEncryption());
    }

    @Test
    void readsConfiguredValues() throws ConfigException {
        PluginConfig config = TomlConfig.parse("""
                suites = ["noise-nx-test-a", "noise-nx-test-b"]
                require-encryption = true
                """);
        assertEquals(List.of("noise-nx-test-a", "noise-nx-test-b"), config.suites());
        assertTrue(config.requireEncryption());
    }

    @Test
    void readsWhetherSupportIsShownInTheServerList() throws ConfigException {
        assertTrue(TomlConfig.parse(TomlConfig.DEFAULT_TEXT).showInServerList());
        assertTrue(TomlConfig.parse("").showInServerList(), "configurations written before the setting existed");
        assertFalse(TomlConfig.parse("show-in-server-list = false").showInServerList());
        assertThrows(ConfigException.class, () -> TomlConfig.parse("show-in-server-list = \"no\""));
    }

    @Test
    void readsTheIdentityAlgorithms() throws ConfigException {
        assertEquals(List.of(IdentityAlgorithm.ML_DSA_65), TomlConfig.parse(TomlConfig.DEFAULT_TEXT).identity());
        assertEquals(List.of(IdentityAlgorithm.ML_DSA_65), TomlConfig.parse("").identity(), "not set");
        assertEquals(List.of(IdentityAlgorithm.ED25519), TomlConfig.parse("identity = \"ed25519\"").identity());
        assertEquals(List.of(IdentityAlgorithm.ML_DSA_65, IdentityAlgorithm.ED25519),
                TomlConfig.parse("identity = \"ed25519+ml-dsa-65\"").identity());
        assertThrows(ConfigException.class, () -> TomlConfig.parse("identity = \"rsa\""));
        assertThrows(ConfigException.class, () -> TomlConfig.parse("identity = 1"));
        assertThrows(ConfigException.class, () -> TomlConfig.parse("identity = [\"ed25519\"]"));
    }

    @Test
    void emptyTextUsesDefaults() throws ConfigException {
        PluginConfig config = TomlConfig.parse("");
        assertEquals(List.of(NoiseNxSuite.HYBRID_ID, NoiseNxSuite.DEFAULT_ID, NoiseNxSuite.HYBRID_1024_ID), config.suites());
        assertFalse(config.requireEncryption());
    }

    @Test
    void rejectsInvalidSuiteLists() {
        assertThrows(ConfigException.class, () -> TomlConfig.parse("suites = []"));
        assertThrows(ConfigException.class, () -> TomlConfig.parse("suites = \"x\""));
        assertThrows(ConfigException.class, () -> TomlConfig.parse("suites = [1]"));
        assertThrows(ConfigException.class, () -> TomlConfig.parse("suites = [\"Bad Id\"]"));
        assertThrows(ConfigException.class, () -> TomlConfig.parse("suites = [\"a\", \"a\"]"));
    }

    @Test
    void rejectsNonBooleanRequireEncryption() {
        assertThrows(ConfigException.class, () -> TomlConfig.parse("require-encryption = \"yes\""));
    }

    @Test
    void rejectsMalformedToml() {
        assertThrows(ConfigException.class, () -> TomlConfig.parse("suites = ["));
    }

    @Test
    void loadCreatesTheDefaultFileWhenMissing() throws IOException, ConfigException {
        Path file = directory.resolve("nested").resolve("config.toml");

        PluginConfig config = TomlConfig.load(file);

        assertEquals(TomlConfig.DEFAULT_TEXT, Files.readString(file));
        assertEquals(TomlConfig.parse(TomlConfig.DEFAULT_TEXT), config);
    }

    @Test
    void aBrokenConfigMayRequireEncryptionUnlessItPlainlyDoesNot() throws IOException {
        Path file = directory.resolve("config.toml");
        assertFalse(TomlConfig.mayRequireEncryption(file), "no file, so nothing was required");

        Files.writeString(file, "suites = []\n");
        assertFalse(TomlConfig.mayRequireEncryption(file));
        Files.writeString(file, "suites = []\nrequire-encryption = false\n");
        assertFalse(TomlConfig.mayRequireEncryption(file));

        Files.writeString(file, "suites = []\nrequire-encryption = true\n");
        assertTrue(TomlConfig.mayRequireEncryption(file));
        Files.writeString(file, "require-encryption = \"yes\"\n");
        assertTrue(TomlConfig.mayRequireEncryption(file));
        Files.writeString(file, "require-encryption = false\nsuites = [\n");
        assertTrue(TomlConfig.mayRequireEncryption(file), "a file that cannot be parsed says nothing");
    }

    @Test
    void loadReadsAnExistingFile() throws IOException, ConfigException {
        Path file = directory.resolve("config.toml");
        Files.writeString(file, "require-encryption = true\n");

        assertTrue(TomlConfig.load(file).requireEncryption());
    }
}
