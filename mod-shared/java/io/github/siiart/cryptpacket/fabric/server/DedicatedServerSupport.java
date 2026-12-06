package io.github.siiart.cryptpacket.fabric.server;

import io.github.siiart.cryptpacket.server.ChannelInjector;
import io.github.siiart.cryptpacket.server.ConfigException;
import io.github.siiart.cryptpacket.server.CryptPacketServer;
import io.github.siiart.cryptpacket.server.Interceptors;
import io.github.siiart.cryptpacket.server.PluginConfig;
import io.github.siiart.cryptpacket.server.TomlConfig;
import java.nio.file.Path;
import java.util.logging.Level;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The server side of the mod for every mod loader, for dedicated servers only (a single-player world does not need
 * it). It reads {@code server.toml} and keeps its keys in a directory it is given, and negotiates CryptPacket in the
 * login phase with a raw Netty handler, as the Paper and Velocity plugins do. A loader only calls {@link #open} at
 * startup, {@link #hook} when the server's connection listener exists, and {@link #close} when the server stopped.
 *
 * <p>When encryption is, or may be, required and cannot be offered, the server stops instead of letting players
 * in unencrypted: {@link #open} and {@link #hook} then throw.
 */
public final class DedicatedServerSupport {

    private static final Logger LOG = LoggerFactory.getLogger("cryptpacket");

    /** Start the server with {@code -Dcryptpacket.simulateHookFailure=true} to exercise the failure path. */
    static final String SIMULATE_FAILURE_PROPERTY = "cryptpacket.simulateHookFailure";

    private final ChannelInjector injector;
    private final PluginConfig config;

    private DedicatedServerSupport(ChannelInjector injector, PluginConfig config) {
        this.injector = injector;
        this.config = config;
    }

    /**
     * Loads the configuration and the keys from the directory. Returns null when CryptPacket is disabled and logins
     * continue without it; throws when encryption is, or may be, required.
     */
    public static DedicatedServerSupport open(Path directory) {
        Path file = directory.resolve("server.toml");
        PluginConfig config;
        CryptPacketServer state;
        try {
            config = TomlConfig.load(file);
            state = CryptPacketServer.create(config, directory, message -> LOG.warn("{}", message));
        } catch (ConfigException | RuntimeException e) {
            boolean refuse = TomlConfig.mayRequireEncryption(file);
            LOG.error("CryptPacket is disabled: {}", e.getMessage(), e);
            if (refuse) {
                throw new IllegalStateException("CryptPacket could not start and encryption is, or may be, "
                        + "required, so the server stops: " + e.getMessage(), e);
            }
            LOG.error("Logins are continuing without encryption.");
            return null;
        }
        state.fingerprints().forEach((id, fingerprint) -> LOG.info("suite {} key fingerprint {}", id, fingerprint));
        return new DedicatedServerSupport(
                new ChannelInjector(Interceptors.factory(state, DedicatedServerSupport::log)), config);
    }

    /** Hooks the server's listening channels; {@code connection} is the game's {@code ServerConnectionListener}. */
    public void hook(Object connection) {
        try {
            if (Boolean.getBoolean(SIMULATE_FAILURE_PROPERTY)) {
                throw new NoSuchFieldException("simulated by -D" + SIMULATE_FAILURE_PROPERTY);
            }
            if (connection == null) {
                throw new NoSuchFieldException("the server has no connection listener");
            }
            injector.hookListeningChannels(connection);
        } catch (ReflectiveOperationException | RuntimeException e) {
            LOG.error("Cannot hook the server's connections ({}); this version of the server is not supported.",
                    e.toString(), e);
            if (config.requireEncryption()) {
                throw new IllegalStateException("CryptPacket cannot hook the server's connections and "
                        + "require-encryption is on, so the server stops", e);
            }
            LOG.error("Logins are continuing without encryption.");
        }
    }

    public void close() {
        injector.close();
    }

    private static void log(Level level, String message) {
        if (level.intValue() >= Level.WARNING.intValue()) {
            LOG.warn("{}", message);
        } else {
            LOG.debug("{}", message);
        }
    }
}
