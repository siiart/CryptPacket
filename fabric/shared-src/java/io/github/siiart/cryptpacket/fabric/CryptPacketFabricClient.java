package io.github.siiart.cryptpacket.fabric;

import java.nio.file.Path;
import java.util.function.Consumer;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientConfigurationConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientLoginConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientLoginNetworking;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** The Fabric entry point: connects {@link CryptPacketClient} and {@link ClientHooks} to the Fabric API. */
public final class CryptPacketFabricClient implements ClientModInitializer {

    private static final Logger LOG = LoggerFactory.getLogger("cryptpacket");

    @Override
    public void onInitializeClient() {
        String override = System.getProperty("cryptpacket.configDir");
        Path configDirectory = override != null ? Path.of(override) : FabricLoader.getInstance().getConfigDir();
        CryptPacketClient.open(configDirectory);

        ClientLoginConnectionEvents.INIT.register((handler, client) -> CryptPacketClient.loginInit(handler));
        ClientLoginNetworking.registerGlobalReceiver(McCompat.HELLO,
                (client, handler, buf, listeners) -> CryptPacketClient.onHello(handler, buf));
        ClientLoginNetworking.registerGlobalReceiver(McCompat.HANDSHAKE,
                (client, handler, buf, listeners) -> CryptPacketClient.onHandshake(handler, buf));
        ClientConfigurationConnectionEvents.INIT.register((handler, client) ->
                CryptPacketClient.configurationInit(handler));
        ScreenEvents.AFTER_INIT.register((client, screen, width, height) -> ClientHooks.screenInit(client, screen));
        ClientTickEvents.END_CLIENT_TICK.register(ClientHooks::endTick);

        if (Boolean.getBoolean("cryptpacket.pingTest")) {
            installHarness("PingTest");
        }
        if (System.getProperty("cryptpacket.autoconnect") != null) {
            installHarness("AutoConnect");
        }
        if (Boolean.getBoolean("cryptpacket.uiTest")) {
            installHarness("UiTest");
        }
        if (Boolean.getBoolean("cryptpacket.allowOnce")) {
            installHarness("PlaintextTest");
        }
        if (Boolean.getBoolean("cryptpacket.approvalTest")) {
            installHarness("ApprovalTest");
        }
    }

    private static void installHarness(String name) {
        try {
            Class<?> harness = Class.forName("io.github.siiart.cryptpacket.fabric.harness." + name);
            try {
                // Harness classes shared with NeoForge take the registration of their tick handler.
                Consumer<Consumer<Minecraft>> ticker = handler -> ClientTickEvents.END_CLIENT_TICK.register(handler::accept);
                harness.getMethod("install", Consumer.class).invoke(null, ticker);
            } catch (NoSuchMethodException plain) {
                harness.getMethod("install").invoke(null);
            }
        } catch (ReflectiveOperationException e) {
            LOG.warn("test harness unavailable", e);
        }
    }
}
