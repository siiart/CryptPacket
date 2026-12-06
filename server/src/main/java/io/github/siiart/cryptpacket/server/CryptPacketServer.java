package io.github.siiart.cryptpacket.server;

import io.github.siiart.cryptpacket.core.identity.IdentityAlgorithm;
import io.github.siiart.cryptpacket.core.identity.IdentityKeys;
import io.github.siiart.cryptpacket.core.negotiation.ServerNegotiator;
import io.github.siiart.cryptpacket.core.suite.HandshakeSuite;
import io.github.siiart.cryptpacket.core.suite.StaticKey;
import io.github.siiart.cryptpacket.core.suite.StaticKeyStore;
import io.github.siiart.cryptpacket.core.suite.SuiteRegistry;
import io.github.siiart.cryptpacket.core.trust.Fingerprint;
import java.nio.file.Path;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Supplier;
import java.util.logging.Logger;

/** The server-side state every platform needs: the configuration, the identity keys and their fingerprints. */
public final class CryptPacketServer {

    private final PluginConfig config;
    private final Supplier<ServerNegotiator> negotiators;
    private final Map<String, String> fingerprints;
    private final String identity;

    private CryptPacketServer(PluginConfig config, Supplier<ServerNegotiator> negotiators,
            Map<String, String> fingerprints, String identity) {
        this.config = config;
        this.negotiators = negotiators;
        this.fingerprints = fingerprints;
        this.identity = identity;
    }

    /** Loads or creates the identity keys under {@code dataDirectory/keys}; throws if a configured suite is unknown. */
    public static CryptPacketServer create(PluginConfig config, Path dataDirectory) {
        return create(config, dataDirectory, message -> Logger.getLogger("CryptPacket").warning(message));
    }

    /**
     * As {@link #create(PluginConfig, Path)}; {@code warnings} receives a message when {@code keys/identity.key}
     * holds other algorithms than the configuration asks for. The key file is used as it is.
     */
    public static CryptPacketServer create(PluginConfig config, Path dataDirectory, Consumer<String> warnings) {
        SuiteRegistry registry = SuiteRegistry.defaults();
        StaticKeyStore keys = new StaticKeyStore(dataDirectory.resolve("keys"), config.identity(), warnings);
        // Checks the configured suites once; each login then gets a negotiator without checking them again.
        Supplier<ServerNegotiator> negotiators = ServerNegotiator.factory(registry, config.suites(), keys);
        Map<String, String> fingerprints = new LinkedHashMap<>();
        Set<String> identities = new LinkedHashSet<>();
        for (String id : config.suites()) {
            HandshakeSuite suite = registry.find(id).orElseThrow();
            StaticKey key = keys.identityFor(suite);
            fingerprints.put(id, Fingerprint.of(key.publicKey()));
            identities.add(IdentityAlgorithm.describe(IdentityKeys.algorithms(key.privateKey())));
        }
        return new CryptPacketServer(config, negotiators, Collections.unmodifiableMap(fingerprints),
                String.join(", ", identities));
    }

    public PluginConfig config() {
        return config;
    }

    /**
     * The signature algorithms of the identity key the server really uses, as in the configuration (for example
     * {@code ml-dsa-65}). They come from the key file, so they differ from {@link PluginConfig#identity()} when the
     * file was made with other algorithms.
     */
    public String identity() {
        return identity;
    }

    /** Suite id to key fingerprint, in the order of {@link PluginConfig#suites()}. */
    public Map<String, String> fingerprints() {
        return fingerprints;
    }

    /**
     * The key fingerprints to show clients that ping the server, each once: suites can share an identity key.
     * Empty when the server is not to be shown as supporting CryptPacket.
     */
    public List<String> advertisedKeys() {
        return config.showInServerList() ? fingerprints.values().stream().distinct().toList() : List.of();
    }

    /** A negotiator for one login. */
    public ServerNegotiator newNegotiator() {
        return negotiators.get();
    }
}
