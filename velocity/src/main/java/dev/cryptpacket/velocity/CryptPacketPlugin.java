package dev.cryptpacket.velocity;

import com.google.inject.Inject;
import com.velocitypowered.api.event.Subscribe;
import com.velocitypowered.api.event.connection.PreLoginEvent;
import com.velocitypowered.api.event.proxy.ProxyInitializeEvent;
import com.velocitypowered.api.plugin.Plugin;
import com.velocitypowered.api.plugin.annotation.DataDirectory;
import com.velocitypowered.api.proxy.LoginPhaseConnection;
import com.velocitypowered.api.proxy.ProxyServer;
import dev.cryptpacket.core.negotiation.ServerNegotiator;
import dev.cryptpacket.core.suite.HandshakeSuite;
import dev.cryptpacket.core.suite.StaticKeyStore;
import dev.cryptpacket.core.suite.SuiteRegistry;
import dev.cryptpacket.core.trust.Fingerprint;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import net.kyori.adventure.text.Component;
import org.slf4j.Logger;

@Plugin(id = "cryptpacket", name = "CryptPacket", version = "0.1.0-SNAPSHOT",
        description = "Authenticated encryption between Minecraft clients and the proxy")
public final class CryptPacketPlugin {

    private static final Component REQUIRED = Component.text("This server requires CryptPacket encryption.");

    private record Active(PluginConfig config, SuiteRegistry registry, StaticKeyStore keys) {
    }

    private final ProxyServer server;
    private final Logger logger;
    private final Path dataDirectory;
    private final AtomicBoolean channelWarned = new AtomicBoolean();
    private volatile Active active;

    @Inject
    public CryptPacketPlugin(ProxyServer server, Logger logger, @DataDirectory Path dataDirectory) {
        this.server = server;
        this.logger = logger;
        this.dataDirectory = dataDirectory;
    }

    @Subscribe
    public void onProxyInitialize(ProxyInitializeEvent event) {
        try {
            PluginConfig config = PluginConfig.load(dataDirectory.resolve("config.toml"));
            SuiteRegistry registry = SuiteRegistry.defaults();
            StaticKeyStore keys = new StaticKeyStore(dataDirectory.resolve("keys"));
            new ServerNegotiator(registry, config.suites(), keys);

            Map<String, String> fingerprints = new LinkedHashMap<>();
            for (String id : config.suites()) {
                HandshakeSuite suite = registry.find(id).orElseThrow();
                String fingerprint = Fingerprint.of(keys.identityFor(suite).publicKey());
                fingerprints.put(id, fingerprint);
                logger.info("suite {} key fingerprint {}", id, fingerprint);
            }
            server.getCommandManager().register(
                    server.getCommandManager().metaBuilder("cryptpacket").plugin(this).build(),
                    new InfoCommand(fingerprints, config.requireEncryption()));
            active = new Active(config, registry, keys);
        } catch (ConfigException | RuntimeException e) {
            logger.error("CryptPacket is disabled: {}", e.getMessage(), e);
        }
    }

    @Subscribe
    public void onPreLogin(PreLoginEvent event) {
        Active current = active;
        if (current == null || !event.getResult().isAllowed()) {
            return;
        }
        boolean require = current.config().requireEncryption();
        if (!(event.getConnection() instanceof LoginPhaseConnection login)) {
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
            ServerNegotiator negotiator =
                    new ServerNegotiator(current.registry(), current.config().suites(), current.keys());
            new LoginNegotiation(negotiator, new VelocityLoginTransport(login), require,
                    (outcome, detail) -> log(user, outcome, detail)).start();
        } catch (RuntimeException e) {
            logger.warn("[{}] could not start negotiation", user, e);
            if (require) {
                event.setResult(PreLoginEvent.PreLoginComponentResult.denied(REQUIRED));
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
