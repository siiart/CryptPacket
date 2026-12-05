package io.github.siiart.cryptpacket.server;

import io.github.siiart.cryptpacket.core.suite.NoiseNxSuite;
import io.github.siiart.cryptpacket.core.suite.SuiteIds;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;

/**
 * Settings shared by every server-side plugin.
 *
 * @param suites suite ids offered to clients, in order of preference
 * @param requireEncryption disconnect clients that cannot negotiate encryption
 */
public record PluginConfig(List<String> suites, boolean requireEncryption) {

    public PluginConfig {
        suites = List.copyOf(suites);
    }

    /** Validates raw values read from a configuration file; {@code null} means "not set". */
    public static PluginConfig of(Object suites, Object requireEncryption) throws ConfigException {
        if (requireEncryption != null && !(requireEncryption instanceof Boolean)) {
            throw new ConfigException("require-encryption must be true or false");
        }
        return new PluginConfig(readSuites(suites), Boolean.TRUE.equals(requireEncryption));
    }

    /**
     * For a plugin that cannot start: false only when the raw {@code require-encryption} value is unset or false.
     * Anything else may be meant to require encryption, so logins must be refused rather than left unencrypted.
     */
    public static boolean mayRequireEncryption(Object requireEncryption) {
        return requireEncryption != null && !Boolean.FALSE.equals(requireEncryption);
    }

    private static List<String> readSuites(Object value) throws ConfigException {
        if (value == null) {
            return List.of(NoiseNxSuite.HYBRID_ID, NoiseNxSuite.DEFAULT_ID, NoiseNxSuite.HYBRID_1024_ID);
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
