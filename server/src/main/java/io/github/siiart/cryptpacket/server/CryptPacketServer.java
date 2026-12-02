package io.github.siiart.cryptpacket.server;

import io.github.siiart.cryptpacket.core.negotiation.ServerNegotiator;
import io.github.siiart.cryptpacket.core.suite.HandshakeSuite;
import io.github.siiart.cryptpacket.core.suite.StaticKeyStore;
import io.github.siiart.cryptpacket.core.suite.SuiteRegistry;
import io.github.siiart.cryptpacket.core.trust.Fingerprint;
import java.nio.file.Path;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/** The server-side state every platform needs: the configuration, the identity keys and their fingerprints. */
public final class CryptPacketServer {

    private final PluginConfig config;
    private final SuiteRegistry registry;
    private final StaticKeyStore keys;
    private final Map<String, String> fingerprints;

    private CryptPacketServer(PluginConfig config, SuiteRegistry registry, StaticKeyStore keys,
            Map<String, String> fingerprints) {
        this.config = config;
        this.registry = registry;
        this.keys = keys;
        this.fingerprints = fingerprints;
    }

    /** Loads or creates the identity keys under {@code dataDirectory/keys}; throws if a configured suite is unknown. */
    public static CryptPacketServer create(PluginConfig config, Path dataDirectory) {
        SuiteRegistry registry = SuiteRegistry.defaults();
        StaticKeyStore keys = new StaticKeyStore(dataDirectory.resolve("keys"));
        new ServerNegotiator(registry, config.suites(), keys);
        Map<String, String> fingerprints = new LinkedHashMap<>();
        for (String id : config.suites()) {
            HandshakeSuite suite = registry.find(id).orElseThrow();
            fingerprints.put(id, Fingerprint.of(keys.identityFor(suite).publicKey()));
        }
        return new CryptPacketServer(config, registry, keys, Collections.unmodifiableMap(fingerprints));
    }

    public PluginConfig config() {
        return config;
    }

    /** Suite id to key fingerprint, in the order of {@link PluginConfig#suites()}. */
    public Map<String, String> fingerprints() {
        return fingerprints;
    }

    /** A negotiator for one login. */
    public ServerNegotiator newNegotiator() {
        return new ServerNegotiator(registry, config.suites(), keys);
    }
}
