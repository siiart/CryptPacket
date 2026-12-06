package io.github.siiart.cryptpacket.velocity;

import com.google.inject.Inject;
import com.velocitypowered.api.event.Subscribe;
import com.velocitypowered.api.event.connection.PreLoginEvent;
import com.velocitypowered.api.event.proxy.ProxyInitializeEvent;
import com.velocitypowered.api.event.proxy.ProxyPingEvent;
import com.velocitypowered.api.network.ProtocolVersion;
import com.velocitypowered.api.plugin.Plugin;
import com.velocitypowered.api.plugin.annotation.DataDirectory;
import com.velocitypowered.api.proxy.LoginPhaseConnection;
import com.velocitypowered.api.proxy.ProxyServer;
import io.github.siiart.cryptpacket.core.negotiation.ServerNegotiator;
import io.github.siiart.cryptpacket.server.ChannelUnavailableException;
import io.github.siiart.cryptpacket.server.ConfigException;
import io.github.siiart.cryptpacket.server.CryptPacketServer;
import io.github.siiart.cryptpacket.server.LoginNegotiation;
import io.github.siiart.cryptpacket.server.PluginConfig;
import io.github.siiart.cryptpacket.server.StatusMarker;
import io.github.siiart.cryptpacket.server.TomlConfig;
import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicBoolean;
import net.kyori.adventure.text.Component;
import org.slf4j.Logger;

@Plugin(id = "cryptpacket", name = "CryptPacket", version = "0.1.0",
        description = "Authenticated encryption between Minecraft Java clients and servers",
        authors = "siiart")
public final class CryptPacketPlugin {

    private static final Component REQUIRED = Component.text(LoginNegotiation.REQUIRED_MESSAGE);
    private static final Component DISABLED = Component.text(LoginNegotiation.FAILED_MESSAGE
            + " (the proxy could not enable CryptPacket)");

    private final ProxyServer server;
    private final Logger logger;
    private final Path dataDirectory;
    private final AtomicBoolean channelWarned = new AtomicBoolean();
    private final AtomicBoolean pingWarned = new AtomicBoolean();
    private volatile CryptPacketServer active;
    /** Set when the plugin could not start although encryption is, or may be, required. */
    private volatile boolean refuseLogins;

    @Inject
    public CryptPacketPlugin(ProxyServer server, Logger logger, @DataDirectory Path dataDirectory) {
        this.server = server;
        this.logger = logger;
        this.dataDirectory = dataDirectory;
    }

    @Subscribe
    public void onProxyInitialize(ProxyInitializeEvent event) {
        Path file = dataDirectory.resolve("config.toml");
        try {
            PluginConfig config = TomlConfig.load(file);
            CryptPacketServer state = CryptPacketServer.create(config, dataDirectory, logger::warn);
            state.fingerprints().forEach((id, fingerprint) ->
                    logger.info("suite {} key fingerprint {}", id, fingerprint));
            server.getCommandManager().register(
                    server.getCommandManager().metaBuilder("cryptpacket").plugin(this).build(),
                    new InfoCommand(state.fingerprints(), state.identity(), config.requireEncryption()));
            active = state;
        } catch (ConfigException | RuntimeException e) {
            refuseLogins = TomlConfig.mayRequireEncryption(file);
            logger.error("CryptPacket is disabled: {}", e.getMessage(), e);
            logger.error("Logins are {}.", refuseLogins ? "refused" : "continuing without encryption");
        }
    }

    @Subscribe
    public void onPreLogin(PreLoginEvent event) {
        if (!event.getResult().isAllowed()) {
            return;
        }
        CryptPacketServer current = active;
        if (current == null) {
            if (refuseLogins) {
                event.setResult(PreLoginEvent.PreLoginComponentResult.denied(DISABLED));
            }
            return;
        }
        boolean require = current.config().requireEncryption();
        // Login plugin messages carry the negotiation, and Velocity cannot send them to anything older than 1.13.
        if (event.getConnection().getProtocolVersion().getProtocol() < ProtocolVersion.MINECRAFT_1_13.getProtocol()
                || !(event.getConnection() instanceof LoginPhaseConnection login)) {
            if (require) {
                event.setResult(PreLoginEvent.PreLoginComponentResult.denied(REQUIRED));
            }
            return;
        }
        String user = event.getUsername();
        try {
            ChannelAccess.channelOf(login);
        } catch (ChannelUnavailableException e) {
            if (channelWarned.compareAndSet(false, true)) {
                logger.warn("Cannot reach connection channels ({}); logins are {} without encryption",
                        e.getMessage(), require ? "refused" : "continuing", e);
            }
            if (require) {
                event.setResult(PreLoginEvent.PreLoginComponentResult.denied(REQUIRED));
            }
            return;
        }
        try {
            ServerNegotiator negotiator = current.newNegotiator();
            new LoginNegotiation(negotiator, new VelocityLoginTransport(login), require,
                    (outcome, detail) -> log(user, outcome, detail)).start();
        } catch (RuntimeException e) {
            logger.warn("[{}] could not start negotiation", user, e);
            if (require) {
                event.setResult(PreLoginEvent.PreLoginComponentResult.denied(REQUIRED));
            }
        }
    }

    /** Marks the response to a server list ping; a ping that cannot be marked is answered as usual. */
    @Subscribe
    public void onPing(ProxyPingEvent event) {
        CryptPacketServer current = active;
        // The answer to a legacy ping has no JSON to mark.
        if (current == null || current.advertisedKeys().isEmpty()
                || event.getConnection().getProtocolVersion() == ProtocolVersion.LEGACY) {
            return;
        }
        try {
            ChannelAccess.statusChannelOf(event.getConnection()).pipeline()
                    .addFirst(StatusMarker.NAME, new StatusMarker(current.advertisedKeys()));
        } catch (ChannelUnavailableException | RuntimeException e) {
            if (pingWarned.compareAndSet(false, true)) {
                logger.warn("Cannot mark server list pings ({}); they are answered without the mark", e.getMessage(), e);
            }
        }
    }

    private void log(String user, LoginNegotiation.Outcome outcome, String detail) {
        switch (outcome) {
            case UPGRADED -> logger.debug("[{}] connection encrypted", user);
            case VANILLA -> logger.debug("[{}] not encrypted: {}", user, detail);
            case REJECTED -> logger.warn("[{}] rejected: {}", user, detail);
        }
    }
}
