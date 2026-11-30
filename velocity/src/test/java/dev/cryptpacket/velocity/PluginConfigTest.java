package dev.cryptpacket.velocity;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.cryptpacket.core.suite.NoiseNxSuite;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class PluginConfigTest {

    @TempDir
    Path directory;

    @Test
    void defaultTextParsesToTheDefaults() throws ConfigException {
        PluginConfig config = PluginConfig.parse(PluginConfig.DEFAULT_TEXT);
        assertEquals(List.of(NoiseNxSuite.DEFAULT_ID), config.suites());
        assertFalse(config.requireEncryption());
    }

    @Test
    void readsConfiguredValues() throws ConfigException {
        PluginConfig config = PluginConfig.parse("""
                suites = ["noise-nx-test-a", "noise-nx-test-b"]
                require-encryption = true
                """);
        assertEquals(List.of("noise-nx-test-a", "noise-nx-test-b"), config.suites());
        assertTrue(config.requireEncryption());
    }

    @Test
    void emptyTextUsesDefaults() throws ConfigException {
        PluginConfig config = PluginConfig.parse("");
        assertEquals(List.of(NoiseNxSuite.DEFAULT_ID), config.suites());
        assertFalse(config.requireEncryption());
    }

    @Test
    void rejectsInvalidSuiteLists() {
        assertThrows(ConfigException.class, () -> PluginConfig.parse("suites = []"));
        assertThrows(ConfigException.class, () -> PluginConfig.parse("suites = \"x\""));
        assertThrows(ConfigException.class, () -> PluginConfig.parse("suites = [1]"));
        assertThrows(ConfigException.class, () -> PluginConfig.parse("suites = [\"Bad Id\"]"));
        assertThrows(ConfigException.class, () -> PluginConfig.parse("suites = [\"a\", \"a\"]"));
    }

    @Test
    void rejectsNonBooleanRequireEncryption() {
        assertThrows(ConfigException.class, () -> PluginConfig.parse("require-encryption = \"yes\""));
    }

    @Test
    void rejectsMalformedToml() {
        assertThrows(ConfigException.class, () -> PluginConfig.parse("suites = ["));
    }

    @Test
    void loadCreatesTheDefaultFileWhenMissing() throws IOException, ConfigException {
        Path file = directory.resolve("nested").resolve("config.toml");

        PluginConfig config = PluginConfig.load(file);

        assertEquals(PluginConfig.DEFAULT_TEXT, Files.readString(file));
        assertEquals(PluginConfig.parse(PluginConfig.DEFAULT_TEXT), config);
    }

    @Test
    void loadReadsAnExistingFile() throws IOException, ConfigException {
        Path file = directory.resolve("config.toml");
        Files.writeString(file, "require-encryption = true\n");

        assertTrue(PluginConfig.load(file).requireEncryption());
    }
}
