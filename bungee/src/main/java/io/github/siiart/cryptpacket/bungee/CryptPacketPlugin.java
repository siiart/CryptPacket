package io.github.siiart.cryptpacket.bungee;

import io.github.siiart.cryptpacket.server.ConfigException;
import io.github.siiart.cryptpacket.server.CryptPacketServer;
import io.github.siiart.cryptpacket.server.Interceptors;
import io.github.siiart.cryptpacket.server.LoginInterceptor;
import io.github.siiart.cryptpacket.server.LoginNegotiation;
import io.github.siiart.cryptpacket.server.PluginConfig;
import io.netty.channel.Channel;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.util.function.Function;
import java.util.logging.Level;
import net.md_5.bungee.api.chat.TextComponent;
import net.md_5.bungee.api.event.PreLoginEvent;
import net.md_5.bungee.api.plugin.Listener;
import net.md_5.bungee.api.plugin.Plugin;
import net.md_5.bungee.config.Configuration;
import net.md_5.bungee.config.ConfigurationProvider;
import net.md_5.bungee.config.YamlConfiguration;
import net.md_5.bungee.event.EventHandler;
import net.md_5.bungee.event.EventPriority;
import net.md_5.bungee.protocol.channel.BungeeChannelInitializer;

/** BungeeCord and its forks: negotiates CryptPacket in the login phase with a raw Netty handler. */
public final class CryptPacketPlugin extends Plugin {

    private BungeeChannelInitializer original;
    private BungeeChannelInitializer installed;

    @Override
    public void onEnable() {
        File file = new File(getDataFolder(), "config.yml");
        PluginConfig config;
        CryptPacketServer state;
        // Until the setting has been read there is no telling whether logins may go on unencrypted.
        boolean refuseIfDisabled = !Files.notExists(file.toPath());
        try {
            Configuration yaml = loadConfig(file);
            Object require = yaml.get("require-encryption");
            refuseIfDisabled = PluginConfig.mayRequireEncryption(require);
            config = PluginConfig.of(yaml.get("suites"), require, yaml.get("show-in-server-list"),
                    yaml.get("identity"));
            state = CryptPacketServer.create(config, getDataFolder().toPath(), getLogger()::warning);
        } catch (ConfigException | IOException | RuntimeException e) {
            getLogger().log(Level.SEVERE, "CryptPacket is disabled: " + e.getMessage(), e);
            getLogger().severe("Logins are " + (refuseIfDisabled ? "refused" : "continuing without encryption") + ".");
            if (refuseIfDisabled) {
                getProxy().getPluginManager().registerListener(this, new LoginGuard());
            }
            return;
        }
        state.fingerprints().forEach((id, fingerprint) ->
                getLogger().info("suite " + id + " key fingerprint " + fingerprint));

        boolean intercepting = false;
        try {
            hook(Interceptors.factory(state, getLogger()));
            intercepting = true;
        } catch (LinkageError | RuntimeException e) {
            getLogger().log(Level.SEVERE, "Cannot hook the proxy's connections (" + e + "); this version of "
                    + "BungeeCord is not supported. Logins are "
                    + (config.requireEncryption() ? "refused" : "continuing without encryption") + ".", e);
            if (config.requireEncryption()) {
                getProxy().getPluginManager().registerListener(this, new LoginGuard());
            }
        }
        getProxy().getPluginManager().registerCommand(this,
                new InfoCommand(state.fingerprints(), state.identity(), config.requireEncryption(), intercepting));
    }

    @Override
    public void onDisable() {
        if (installed != null && getProxy().unsafe().getFrontendChannelInitializer() == installed) {
            getProxy().unsafe().setFrontendChannelInitializer(original);
        }
        installed = null;
    }

    /** Puts the interceptor in front of every connection a listener accepts from now on. */
    private void hook(Function<Channel, LoginInterceptor> interceptors) {
        // Start the proxy with -Dcryptpacket.simulateHookFailure=true to exercise the failure path.
        if (Boolean.getBoolean("cryptpacket.simulateHookFailure")) {
            throw new IllegalStateException("simulated by -Dcryptpacket.simulateHookFailure");
        }
        BungeeChannelInitializer previous = getProxy().unsafe().getFrontendChannelInitializer();
        BungeeChannelInitializer wrapped = BungeeChannelInitializer.create(channel -> {
            channel.pipeline().addFirst(LoginInterceptor.NAME, interceptors.apply(channel));
            return previous.getChannelAcceptor().accept(channel);
        });
        getProxy().unsafe().setFrontendChannelInitializer(wrapped);
        original = previous;
        installed = wrapped;
    }

    /** Reads {@code config.yml}, writing the default one first if there is none. */
    private Configuration loadConfig(File file) throws IOException {
        Files.createDirectories(getDataFolder().toPath());
        if (!file.exists()) {
            try (InputStream defaults = getResourceAsStream("config.yml")) {
                Files.copy(defaults, file.toPath());
            }
        }
        return ConfigurationProvider.getProvider(YamlConfiguration.class).load(file);
    }

    /**
     * Refuses every login when encryption is (or may be) required but cannot be offered: the plugin could not start,
     * or the connections could not be intercepted.
     * Public because BungeeCord invokes listener methods by reflection and cannot call into a private class.
     */
    public static final class LoginGuard implements Listener {
        @EventHandler(priority = EventPriority.LOWEST)
        public void onPreLogin(PreLoginEvent event) {
            event.setCancelled(true);
            event.setReason(new TextComponent(LoginNegotiation.FAILED_MESSAGE
                    + " (the proxy could not enable CryptPacket)"));
        }
    }
}
