package io.github.siiart.cryptpacket.server;

import com.electronwill.nightconfig.core.Config;
import com.electronwill.nightconfig.toml.TomlParser;
import io.github.siiart.cryptpacket.core.suite.NoiseNxSuite;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/** Reads a TOML configuration file into the settings shared by all platforms (Velocity and Fabric). */
public final class TomlConfig {

    public static final String DEFAULT_TEXT = """
            # Suites offered to clients, in order of preference. A client takes the first one it accepts.
            # An id names the key exchange (25519 is X25519; mlkem768 or mlkem1024 adds post-quantum ML-KEM) and the cipher.
            # All ids: https://github.com/siiart/CryptPacket#server-configuration
            suites = ["%s", "%s", "%s"]

            # The signature keys with which the server proves its identity, one of: "ml-dsa-65" (secure against a
            # quantum computer), "ed25519", or "ml-dsa-65+ed25519" (both must verify).
            # Read only when keys/identity.key is created; if the file exists, its keys are kept (with a warning).
            # To switch: delete keys/identity.key and restart. Every player is then asked to approve the new key.
            identity = "ml-dsa-65"

            # Disconnect clients that do not support CryptPacket.
            require-encryption = false

            # Let CryptPacket clients show in their server list that this server supports it (blue ping bars).
            # Anyone who pings the server can then see that it runs CryptPacket, and its key fingerprint.
            show-in-server-list = true
            """.formatted(NoiseNxSuite.HYBRID_ID, NoiseNxSuite.DEFAULT_ID, NoiseNxSuite.HYBRID_1024_ID);

    private TomlConfig() {
    }

    public static PluginConfig load(Path file) throws ConfigException {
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

    /** See {@link PluginConfig#mayRequireEncryption}; also true when the file exists but cannot be read. */
    public static boolean mayRequireEncryption(Path file) {
        try {
            if (Files.notExists(file)) {
                return false;
            }
            Config toml = new TomlParser().parse(Files.readString(file));
            return PluginConfig.mayRequireEncryption(toml.get("require-encryption"));
        } catch (IOException | RuntimeException e) {
            return true;
        }
    }

    public static PluginConfig parse(String text) throws ConfigException {
        Config toml;
        try {
            toml = new TomlParser().parse(text);
        } catch (RuntimeException e) {
            throw new ConfigException("invalid TOML: " + e.getMessage(), e);
        }
        return PluginConfig.of(toml.get("suites"), toml.get("require-encryption"), toml.get("show-in-server-list"),
                toml.get("identity"));
    }
}
