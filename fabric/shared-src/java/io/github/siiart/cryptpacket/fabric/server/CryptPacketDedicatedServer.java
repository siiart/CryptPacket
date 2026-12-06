package io.github.siiart.cryptpacket.fabric.server;

import java.nio.file.Path;
import net.fabricmc.api.DedicatedServerModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.loader.api.FabricLoader;

/**
 * The Fabric entry point of the server side: it reads {@code config/cryptpacket/server.toml}, keeps its keys in
 * {@code config/cryptpacket/keys} and connects {@link DedicatedServerSupport} to the Fabric API.
 */
public final class CryptPacketDedicatedServer implements DedicatedServerModInitializer {

    @Override
    public void onInitializeServer() {
        String override = System.getProperty("cryptpacket.configDir");
        Path configDirectory = override != null ? Path.of(override) : FabricLoader.getInstance().getConfigDir();
        DedicatedServerSupport support = DedicatedServerSupport.open(configDirectory.resolve("cryptpacket"));
        if (support == null) {
            return;
        }
        ServerLifecycleEvents.SERVER_STARTING.register(server -> support.hook(server.getConnection()));
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> support.close());
    }
}
