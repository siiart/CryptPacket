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
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** The client entry point: connects {@link CryptPacketClient} and {@link ClientHooks} to NeoForge. */
@Mod(value = "cryptpacket", dist = Dist.CLIENT)
public final class CryptPacketNeoForge {

    private static final Logger LOG = LoggerFactory.getLogger("cryptpacket");

    public CryptPacketNeoForge(ModContainer container) {
        String override = System.getProperty("cryptpacket.configDir");
        CryptPacketClient.open(override != null ? Path.of(override) : FMLPaths.CONFIGDIR.get());

        NeoForge.EVENT_BUS.addListener(ScreenEvent.Init.Post.class,
                event -> ClientHooks.screenInit(Minecraft.getInstance(), event.getScreen()));
        NeoForge.EVENT_BUS.addListener(ClientTickEvent.Post.class,
                event -> ClientHooks.endTick(Minecraft.getInstance()));
        container.registerExtensionPoint(IConfigScreenFactory.class,
                (mod, parent) -> ClientHooks.configScreen(parent));

        if (System.getProperty("cryptpacket.autoconnect") != null || Boolean.getBoolean("cryptpacket.uiTest")
                || Boolean.getBoolean("cryptpacket.approvalTest") || Boolean.getBoolean("cryptpacket.pingTest")
                || Boolean.getBoolean("cryptpacket.modList")
                || Boolean.getBoolean("cryptpacket.debugScreen")) {
            installHarness();
        }
    }

    // The development harness is not in the distributable jar.
    private static void installHarness() {
        try {
            Class.forName("io.github.siiart.cryptpacket.fabric.harness.NeoForgeHarness").getMethod("install")
                    .invoke(null);
        } catch (ReflectiveOperationException e) {
            LOG.warn("test harness unavailable", e);
        }
    }
}
