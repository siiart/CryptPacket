package io.github.siiart.cryptpacket.neoforge.server;

import io.github.siiart.cryptpacket.fabric.server.DedicatedServerSupport;
import java.nio.file.Path;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.loading.FMLPaths;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.server.ServerAboutToStartEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;

/**
 * The NeoForge entry point of the server side: it reads {@code config/cryptpacket/server.toml}, keeps its keys in
 * {@code config/cryptpacket/keys} and connects {@link DedicatedServerSupport} to NeoForge.
 */
@Mod(value = "cryptpacket", dist = Dist.DEDICATED_SERVER)
public final class CryptPacketNeoForgeServer {

    public CryptPacketNeoForgeServer() {
        String override = System.getProperty("cryptpacket.configDir");
        Path configDirectory = override != null ? Path.of(override) : FMLPaths.CONFIGDIR.get();
        DedicatedServerSupport support = DedicatedServerSupport.open(configDirectory.resolve("cryptpacket"));
        if (support == null) {
            return;
        }
        // Before the server starts to listen (ServerStartingEvent comes after the worlds are loaded), so that no
        // connection is accepted without the handler.
        NeoForge.EVENT_BUS.addListener(ServerAboutToStartEvent.class,
                event -> support.hook(event.getServer().getConnection()));
        NeoForge.EVENT_BUS.addListener(ServerStoppedEvent.class, event -> support.close());
    }
}
