package io.github.siiart.cryptpacket.velocity;

import com.electronwill.nightconfig.core.Config;
import com.electronwill.nightconfig.toml.TomlParser;
import io.github.siiart.cryptpacket.core.suite.NoiseNxSuite;
import io.github.siiart.cryptpacket.server.ConfigException;
import io.github.siiart.cryptpacket.server.PluginConfig;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/** Reads {@code config.toml} into the settings shared by all platforms. */
final class TomlConfig {

    static final String DEFAULT_TEXT = """
            # Suites offered to clients, in order of preference.
            suites = ["%s", "%s"]

            # Disconnect clients that do not support CryptPacket.
            require-encryption = false
            """.formatted(NoiseNxSuite.HYBRID_ID, NoiseNxSuite.DEFAULT_ID);

    private TomlConfig() {
    }

    static PluginConfig load(Path file) throws ConfigException {
        try {
            if (Files.notExists(file)) {
                Files.createDirectories(file.toAbsolutePath().getParent());
                Files.writeString(file, DEFAULT_TEXT);
            }
            return parse(Files.readString(file));
        } catch (IOException e) {
            throw new ConfigException("cannot read " + file + ": " + e.getMessage(), e);
        }
    }

    static PluginConfig parse(String text) throws ConfigException {
        Config toml;
        try {
            toml = new TomlParser().parse(text);
        } catch (RuntimeException e) {
            throw new ConfigException("invalid TOML: " + e.getMessage(), e);
        }
        return PluginConfig.of(toml.get("suites"), toml.get("require-encryption"));
    }
}
