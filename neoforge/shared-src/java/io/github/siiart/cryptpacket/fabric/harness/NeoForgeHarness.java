package io.github.siiart.cryptpacket.fabric.harness;

import io.github.siiart.cryptpacket.core.suite.NoiseNxSuite;
import io.github.siiart.cryptpacket.fabric.CryptPacketClient;
import io.github.siiart.cryptpacket.fabric.common.ServerId;
import java.util.function.Consumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.ConnectScreen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.multiplayer.resolver.ServerAddress;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.common.NeoForge;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Development-only: starts the walk-throughs of the settings screen ({@code uiTest}) and of the approval screens
 * ({@code approvalTest}), and joins {@code autoconnect} first with a {@code pin} that does not match the server.
 * Excluded from the distributable jar.
 */
public final class NeoForgeHarness {

    private static final Logger LOG = LoggerFactory.getLogger("cryptpacket-harness");
    private static int ticks;
    private static boolean started;
    private static int joinedAt = -1;

    private NeoForgeHarness() {
    }

    public static void install() {
        Consumer<Consumer<Minecraft>> ticker = handler ->
                NeoForge.EVENT_BUS.addListener(ClientTickEvent.Post.class, event -> handler.accept(Minecraft.getInstance()));
        String pin = System.getProperty("cryptpacket.pin");
        if (pin != null && !pin.isEmpty()) {
            CryptPacketClient.runtime().trust().pinIfAbsent(ServerId.normalize(pin), NoiseNxSuite.HYBRID_ID,
                    "SHA256:bogus");
        }
        if (System.getProperty("cryptpacket.autoconnect") != null && !Boolean.getBoolean("cryptpacket.pingTest")) {
            ticker.accept(NeoForgeHarness::connectOnce);
        }
        if (Boolean.getBoolean("cryptpacket.uiTest")) {
            UiTest.install(ticker);
        }
        if (Boolean.getBoolean("cryptpacket.approvalTest")) {
            ApprovalTest.install(ticker);
        }
        if (Boolean.getBoolean("cryptpacket.pingTest")) {
            PingTest.install(ticker);
        }
    }

    private static void connectOnce(Minecraft client) {
        ticks++;
        if (!started && ticks > 100 && client.level == null && HarnessCompat.currentScreen(client) != null) {
            started = true;
            String target = System.getProperty("cryptpacket.autoconnect");
            LOG.info("CRYPTPACKET_RESULT connecting target={}", target);
            ConnectScreen.startConnecting(new TitleScreen(), client, ServerAddress.parseString(target),
                    new ServerData("harness", target, ServerData.Type.OTHER), false, null);
        }
        // Without a walk-through that goes on after the join, leave once joined (or when nothing happens).
        if (Boolean.getBoolean("cryptpacket.approvalTest") || Boolean.getBoolean("cryptpacket.keepOpen")) {
            return;
        }
        if (client.level != null && client.getConnection() != null && joinedAt < 0) {
            joinedAt = ticks;
            LOG.info("CRYPTPACKET_RESULT play_joined");
        }
        if (joinedAt >= 0 && ticks - joinedAt > 100) {
            LOG.info("CRYPTPACKET_RESULT stopping");
            joinedAt = Integer.MAX_VALUE / 2;
            client.stop();
        } else if (started && joinedAt < 0 && ticks > 1500) {
            LOG.info("CRYPTPACKET_RESULT stopping_without_join");
            client.stop();
        }
    }
}
