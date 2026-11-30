package dev.cryptpacket.velocity;

import com.electronwill.nightconfig.core.Config;
import com.electronwill.nightconfig.toml.TomlParser;
import dev.cryptpacket.core.suite.NoiseNxSuite;
import dev.cryptpacket.core.suite.SuiteIds;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;

/**
 * Plugin settings.
 *
 * @param suites suite ids offered to clients, in order of preference
 * @param requireEncryption disconnect clients that cannot negotiate encryption
 */
public record PluginConfig(List<String> suites, boolean requireEncryption) {

    public static final String DEFAULT_TEXT = """
            # Suites offered to clients, in order of preference.
            suites = ["%s"]

            # Disconnect clients that do not support CryptPacket.
            require-encryption = false
            """.formatted(NoiseNxSuite.DEFAULT_ID);

    public PluginConfig {
        suites = List.copyOf(suites);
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

    public static PluginConfig parse(String text) throws ConfigException {
        Config toml;
        try {
            toml = new TomlParser().parse(text);
        } catch (RuntimeException e) {
            throw new ConfigException("invalid TOML: " + e.getMessage(), e);
        }
        Object require = toml.get("require-encryption");
        if (require != null && !(require instanceof Boolean)) {
            throw new ConfigException("require-encryption must be true or false");
        }
        return new PluginConfig(readSuites(toml.get("suites")), Boolean.TRUE.equals(require));
    }

    private static List<String> readSuites(Object value) throws ConfigException {
        if (value == null) {
            return List.of(NoiseNxSuite.DEFAULT_ID);
        }
        if (!(value instanceof List<?> list) || list.isEmpty()) {
            throw new ConfigException("suites must be a non-empty list of strings");
        }
        List<String> suites = new ArrayList<>();
        for (Object element : list) {
            if (!(element instanceof String id) || !SuiteIds.isValid(id)) {
                throw new ConfigException("invalid suite id: " + element);
            }
            suites.add(id);
        }
        if (new HashSet<>(suites).size() != suites.size()) {
            throw new ConfigException("duplicate suite in suites");
        }
        return suites;
    }
}
