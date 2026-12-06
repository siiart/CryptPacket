package io.github.siiart.cryptpacket.neoforge;

import io.github.siiart.cryptpacket.fabric.ClientHooks;
import io.github.siiart.cryptpacket.fabric.CryptPacketClient;
import java.nio.file.Path;
import net.minecraft.client.Minecraft;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.loading.FMLPaths;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.ScreenEvent;
import net.neoforged.neoforge.client.gui.IConfigScreenFactory;
import net.neoforged.neoforge.common.NeoForge;

/** The client entry point: connects {@link CryptPacketClient} and {@link ClientHooks} to NeoForge. */
@Mod(value = "cryptpacket", dist = Dist.CLIENT)
public final class CryptPacketNeoForge {

    public CryptPacketNeoForge(ModContainer container) {
        String override = System.getProperty("cryptpacket.configDir");
        CryptPacketClient.open(override != null ? Path.of(override) : FMLPaths.CONFIGDIR.get());

        NeoForge.EVENT_BUS.addListener(ScreenEvent.Init.Post.class,
                event -> ClientHooks.screenInit(Minecraft.getInstance(), event.getScreen()));
        NeoForge.EVENT_BUS.addListener(ClientTickEvent.Post.class,
                event -> ClientHooks.endTick(Minecraft.getInstance()));
        container.registerExtensionPoint(IConfigScreenFactory.class,
                (mod, parent) -> ClientHooks.configScreen(parent));
    }
}
