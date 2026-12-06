package io.github.siiart.cryptpacket.bukkit;

import io.github.siiart.cryptpacket.server.ChannelInjector;
import io.github.siiart.cryptpacket.server.ConfigException;
import io.github.siiart.cryptpacket.server.CryptPacketServer;
import io.github.siiart.cryptpacket.server.Interceptors;
import io.github.siiart.cryptpacket.server.PluginConfig;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.logging.Level;
import org.bukkit.command.PluginCommand;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.java.JavaPlugin;

/** Bukkit, Spigot, Paper and Folia: negotiates CryptPacket in the login phase with a raw Netty handler. */
public final class CryptPacketPlugin extends JavaPlugin {

    private ChannelInjector injector;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        File file = new File(getDataFolder(), "config.yml");
        PluginConfig config;
        CryptPacketServer state;
        // Until the setting has been read there is no telling whether logins may go on unencrypted.
        boolean refuseIfDisabled = !Files.notExists(file.toPath());
        try {
            // Not getConfig(): on a syntax error it logs and silently hands back the defaults.
            YamlConfiguration yaml = new YamlConfiguration();
            if (refuseIfDisabled) {
                yaml.load(file);
            }
            Object require = yaml.get("require-encryption");
            refuseIfDisabled = PluginConfig.mayRequireEncryption(require);
            config = PluginConfig.of(yaml.get("suites"), require, yaml.get("show-in-server-list"),
                    yaml.get("identity"));
            state = CryptPacketServer.create(config, getDataFolder().toPath(), getLogger()::warning);
        } catch (IOException | InvalidConfigurationException | ConfigException | RuntimeException e) {
            getLogger().log(Level.SEVERE, "CryptPacket is disabled: " + e.getMessage(), e);
            getLogger().severe("Logins are " + (refuseIfDisabled ? "refused" : "continuing without encryption") + ".");
            if (refuseIfDisabled) {
                getServer().getPluginManager().registerEvents(new LoginGuard(), this);
            }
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
            command.setExecutor(new InfoCommand(state.fingerprints(), state.identity(), config.requireEncryption(), intercepting));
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
