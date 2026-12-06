package io.github.siiart.cryptpacket.server;

import io.github.siiart.cryptpacket.core.identity.IdentityAlgorithm;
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
 * @param showInServerList tell clients that ping the server that it supports CryptPacket
 * @param identity the signature algorithms of the identity key; used when the key file is created
 */
public record PluginConfig(List<String> suites, boolean requireEncryption, boolean showInServerList,
        List<IdentityAlgorithm> identity) {

    public PluginConfig {
        suites = List.copyOf(suites);
        identity = List.copyOf(identity);
    }

    public PluginConfig(List<String> suites, boolean requireEncryption, boolean showInServerList) {
        this(suites, requireEncryption, showInServerList, IdentityAlgorithm.DEFAULT);
    }

    /** Validates raw values read from a configuration file; {@code null} means "not set". */
    public static PluginConfig of(Object suites, Object requireEncryption, Object showInServerList)
            throws ConfigException {
        return of(suites, requireEncryption, showInServerList, null);
    }

    /** As above; {@code identity} is {@code ml-dsa-65}, {@code ed25519} or {@code ml-dsa-65+ed25519}. */
    public static PluginConfig of(Object suites, Object requireEncryption, Object showInServerList, Object identity)
            throws ConfigException {
        boolean require = readFlag("require-encryption", requireEncryption, false);
        boolean show = readFlag("show-in-server-list", showInServerList, true);
        return new PluginConfig(readSuites(suites), require, show, readIdentity(identity));
    }

    private static List<IdentityAlgorithm> readIdentity(Object value) throws ConfigException {
        if (value == null) {
            return IdentityAlgorithm.DEFAULT;
        }
        try {
            if (value instanceof String text) {
                return IdentityAlgorithm.parse(text);
            }
        } catch (IllegalArgumentException e) {
            throw new ConfigException("identity: " + e.getMessage()
                    + " (use ml-dsa-65, ed25519 or ml-dsa-65+ed25519)");
        }
        throw new ConfigException("identity must be ml-dsa-65, ed25519 or ml-dsa-65+ed25519");
    }

    /**
     * For a plugin that cannot start: false only when the raw {@code require-encryption} value is unset or false.
     * Anything else may be meant to require encryption, so logins must be refused rather than left unencrypted.
     */
    public static boolean mayRequireEncryption(Object requireEncryption) {
        return requireEncryption != null && !Boolean.FALSE.equals(requireEncryption);
    }

    private static boolean readFlag(String name, Object value, boolean unset) throws ConfigException {
        if (value == null) {
            return unset;
        }
        if (!(value instanceof Boolean flag)) {
            throw new ConfigException(name + " must be true or false");
        }
        return flag;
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
