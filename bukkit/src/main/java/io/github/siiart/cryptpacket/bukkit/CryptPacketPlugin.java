package io.github.siiart.cryptpacket.bukkit;

import io.github.siiart.cryptpacket.server.ChannelInjector;
import io.github.siiart.cryptpacket.server.ConfigException;
import io.github.siiart.cryptpacket.server.CryptPacketServer;
import io.github.siiart.cryptpacket.server.Interceptors;
import io.github.siiart.cryptpacket.server.PluginConfig;
import java.util.logging.Level;
import org.bukkit.command.PluginCommand;
import org.bukkit.plugin.java.JavaPlugin;

/** Bukkit, Spigot, Paper and Folia: negotiates CryptPacket in the login phase with a raw Netty handler. */
public final class CryptPacketPlugin extends JavaPlugin {

    private ChannelInjector injector;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        PluginConfig config;
        CryptPacketServer state;
        try {
            config = PluginConfig.of(getConfig().get("suites"), getConfig().get("require-encryption"));
            state = CryptPacketServer.create(config, getDataFolder().toPath());
        } catch (ConfigException | RuntimeException e) {
            getLogger().log(Level.SEVERE, "CryptPacket is disabled: " + e.getMessage(), e);
            return;
        }
        state.fingerprints().forEach((id, fingerprint) ->
                getLogger().info("suite " + id + " key fingerprint " + fingerprint));

        injector = new ChannelInjector(Interceptors.factory(state, getLogger()));
        boolean intercepting = false;
        try {
            ServerChannels.hook(injector);
            intercepting = true;
        } catch (ReflectiveOperationException | RuntimeException e) {
            getLogger().log(Level.SEVERE, "Cannot hook the server's connections (" + e + "); this version of the "
                    + "server is not supported. Logins are "
                    + (config.requireEncryption() ? "refused" : "continuing without encryption") + ".", e);
            if (config.requireEncryption()) {
                getServer().getPluginManager().registerEvents(new LoginGuard(), this);
            }
        }
        PluginCommand command = getCommand("cryptpacket");
        if (command != null) {
            command.setExecutor(new InfoCommand(state.fingerprints(), config.requireEncryption(), intercepting));
        }
    }

    @Override
    public void onDisable() {
        if (injector != null) {
            injector.close();
            injector = null;
        }
    }
}
