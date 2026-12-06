package io.github.siiart.cryptpacket.fabric.harness;

import io.github.siiart.cryptpacket.core.suite.NoiseNxSuite;
import io.github.siiart.cryptpacket.fabric.CryptPacketClient;
import io.github.siiart.cryptpacket.fabric.common.ServerId;
import java.lang.reflect.Method;
import java.util.function.Consumer;
import net.minecraft.client.Minecraft;
import io.github.siiart.cryptpacket.fabric.McCompat;
import net.minecraft.client.gui.components.AbstractSelectionList;
import net.minecraft.client.gui.screens.ConnectScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.network.chat.Component;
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
        if (Boolean.getBoolean("cryptpacket.modList")) {
            ticker.accept(NeoForgeHarness::modList);
        }
    }

    // The debug screen (F3): 26.1 and later keep it in the debug entry list of the game, before that it is an option.
    private static void toggleDebugScreen(Minecraft client) throws ReflectiveOperationException {
        try {
            Object entries = Minecraft.class.getField("debugEntries").get(client);
            entries.getClass().getMethod("toggleDebugOverlay").invoke(entries);
        } catch (NoSuchFieldException older) {
            Object options = Minecraft.class.getField("options").get(client);
            options.getClass().getField("renderDebug").setBoolean(options, true);
        }
        LOG.info("CRYPTPACKET_RESULT f3 toggled");
    }

    // Shows NeoForge's Mods screen with CryptPacket selected, to look at the icon of mods.toml. The screen is a
    // different class from NeoForge 26.3 on, so everything is reached by reflection.
    private static void modList(Minecraft client) {
        ticks++;
        Screen screen = HarnessCompat.currentScreen(client);
        try {
            if (ticks == 300 && screen != null) {
                Class<?> type;
                try {
                    type = Class.forName("net.neoforged.neoforge.client.gui.modlist.ModListScreen");
                    screen = (Screen) type.getMethod("create", Screen.class).invoke(null, new TitleScreen());
                } catch (ClassNotFoundException older) {
                    type = Class.forName("net.neoforged.neoforge.client.gui.ModListScreen");
                    screen = (Screen) type.getConstructor(Screen.class).newInstance(new TitleScreen());
                }
                McCompat.showScreen(client, screen);
            } else if (ticks == 340 && screen != null) {
                select(screen);
            } else if (ticks == 420 && screen != null) {
                LOG.info("CRYPTPACKET_RESULT modlist screen={}", screen.getClass().getName());
                HarnessCompat.screenshot(client, "modlist.png");
            } else if (ticks == 440) {
                client.stop();
            }
        } catch (Exception | LinkageError e) {
            LOG.error("CRYPTPACKET_RESULT modlist failed", e);
            client.stop();
        }
    }

    private static void select(Screen screen) throws ReflectiveOperationException {
        for (var child : screen.children()) {
            if (!(child instanceof AbstractSelectionList<?> list)) {
                continue;
            }
            for (Object entry : list.children()) {
                Method narration = entry.getClass().getMethod("getNarration");
                narration.setAccessible(true);
                String text = ((Component) narration.invoke(entry)).getString();
                if (!text.contains("CryptPacket")) {
                    continue;
                }
                // The older screen shows the details of the entry given to its own setSelected.
                for (Object target : new Object[] {screen, list}) {
                    for (Method method : target.getClass().getMethods()) {
                        if (method.getName().equals("setSelected") && method.getParameterCount() == 1
                                && method.getParameterTypes()[0].isInstance(entry)) {
                            method.setAccessible(true);
                            method.invoke(target, entry);
                            LOG.info("CRYPTPACKET_RESULT modlist selected via {}", target.getClass().getSimpleName());
                            return;
                        }
                    }
                }
            }
        }
        throw new IllegalStateException("CryptPacket is not in the mod list");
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
        if (joinedAt >= 0 && Boolean.getBoolean("cryptpacket.debugScreen")) {
            // F3 on, a screenshot of the world with it, then leave as usual.
            try {
                if (ticks - joinedAt == 40) {
                    toggleDebugScreen(client);
                } else if (ticks - joinedAt == 100) {
                    HarnessCompat.screenshot(client, "f3.png");
                    LOG.info("CRYPTPACKET_RESULT f3 screenshot taken");
                }
            } catch (ReflectiveOperationException e) {
                LOG.error("CRYPTPACKET_RESULT f3 failed", e);
                client.stop();
            }
        }
        if (joinedAt >= 0 && ticks - joinedAt > (Boolean.getBoolean("cryptpacket.debugScreen") ? 140 : 100)) {
            LOG.info("CRYPTPACKET_RESULT stopping");
            joinedAt = Integer.MAX_VALUE / 2;
            client.stop();
        } else if (started && joinedAt < 0 && ticks > 1500) {
            LOG.info("CRYPTPACKET_RESULT stopping_without_join");
            client.stop();
        }
    }
}
