package io.github.siiart.cryptpacket.fabric.server;

import io.github.siiart.cryptpacket.server.ChannelInjector;
import io.github.siiart.cryptpacket.server.ConfigException;
import io.github.siiart.cryptpacket.server.CryptPacketServer;
import io.github.siiart.cryptpacket.server.Interceptors;
import io.github.siiart.cryptpacket.server.PluginConfig;
import io.github.siiart.cryptpacket.server.TomlConfig;
import java.nio.file.Path;
import java.util.logging.Level;
import net.fabricmc.api.DedicatedServerModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.loader.api.FabricLoader;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The server side of the mod, for dedicated servers only (a single-player world does not need it). It reads
 * {@code config/cryptpacket/server.toml}, keeps its keys in {@code config/cryptpacket/keys} and negotiates
 * CryptPacket in the login phase with a raw Netty handler, as the Paper and Velocity plugins do. No Minecraft
 * class other than the server's connection listener is touched.
 *
 * <p>When encryption is, or may be, required and cannot be offered, the server stops instead of letting players
 * in unencrypted.
 */
public final class CryptPacketDedicatedServer implements DedicatedServerModInitializer {

    private static final Logger LOG = LoggerFactory.getLogger("cryptpacket");

    /** Start the server with {@code -Dcryptpacket.simulateHookFailure=true} to exercise the failure path. */
    static final String SIMULATE_FAILURE_PROPERTY = "cryptpacket.simulateHookFailure";

    private ChannelInjector injector;

    @Override
    public void onInitializeServer() {
        String override = System.getProperty("cryptpacket.configDir");
        Path configDirectory = override != null ? Path.of(override) : FabricLoader.getInstance().getConfigDir();
        Path directory = configDirectory.resolve("cryptpacket");
        Path file = directory.resolve("server.toml");

        PluginConfig config;
        CryptPacketServer state;
        try {
            config = TomlConfig.load(file);
            state = CryptPacketServer.create(config, directory);
        } catch (ConfigException | RuntimeException e) {
            boolean refuse = TomlConfig.mayRequireEncryption(file);
            LOG.error("CryptPacket is disabled: {}", e.getMessage(), e);
            if (refuse) {
                throw new IllegalStateException("CryptPacket could not start and encryption is, or may be, "
                        + "required, so the server stops: " + e.getMessage(), e);
            }
            LOG.error("Logins are continuing without encryption.");
            return;
        }
        state.fingerprints().forEach((id, fingerprint) -> LOG.info("suite {} key fingerprint {}", id, fingerprint));

        injector = new ChannelInjector(Interceptors.factory(state, CryptPacketDedicatedServer::log));
        ServerLifecycleEvents.SERVER_STARTING.register(server -> hook(server.getConnection(), config));
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> {
            injector.close();
        });
    }

    private void hook(Object connection, PluginConfig config) {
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

    private static void log(Level level, String message) {
        if (level.intValue() >= Level.WARNING.intValue()) {
            LOG.warn("{}", message);
        } else {
            LOG.debug("{}", message);
        }
    }
}
