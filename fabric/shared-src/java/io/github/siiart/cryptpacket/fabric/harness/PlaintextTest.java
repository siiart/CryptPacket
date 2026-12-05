package io.github.siiart.cryptpacket.fabric.harness;

import io.github.siiart.cryptpacket.fabric.McCompat;
import io.github.siiart.cryptpacket.fabric.mixin.ConnectionAccessor;
import java.util.stream.Collectors;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.screens.ConfirmScreen;
import net.minecraft.client.gui.screens.ConnectScreen;
import net.minecraft.client.gui.screens.DisconnectedScreen;
import net.minecraft.client.gui.screens.PauseScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.multiplayer.resolver.ServerAddress;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Development-only: on the refusal of a server that stopped encrypting, declines once, then allows one connection,
 * leaves and connects again, which must now work without asking. Used together with {@code autoconnect} and
 * {@code keepOpen}.
 */
public final class PlaintextTest {

    private static final Logger LOG = LoggerFactory.getLogger("cryptpacket-harness");
    private static final int PAUSE = 40;
    private static final int GIVE_UP = 3000;
    private static int ticks;
    private static int step;

    private PlaintextTest() {
    }

    public static void install() {
        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            ticks++;
            if (ticks % PAUSE != 0) {
                return;
            }
            try {
                run(client, HarnessCompat.currentScreen(client));
            } catch (Exception | LinkageError e) {
                LOG.error("CRYPTPACKET_RESULT once failed step={}", step, e);
                client.stop();
            }
            if (ticks > GIVE_UP) {
                LOG.error("CRYPTPACKET_RESULT once timeout step={}", step);
                client.stop();
            }
        });
    }

    // Each step waits for its screen (or for the world) and then moves on.
    private static void run(Minecraft client, Screen screen) throws Exception {
        String join = Component.translatable("cryptpacket.plaintext.button").getString();
        switch (step) {
            case 0, 2 -> {
                if (screen instanceof DisconnectedScreen) {
                    log(client, "once-" + (step + 1) + "-refused", screen);
                    UiTest.press(screen, join);
                    step++;
                }
            }
            case 1, 3 -> {
                if (screen instanceof ConfirmScreen) {
                    log(client, "once-" + (step + 1) + "-warning", screen);
                    UiTest.press(screen, (step == 1 ? CommonComponents.GUI_NO : CommonComponents.GUI_YES).getString());
                    step++;
                }
            }
            case 4 -> {
                if (inWorld(client, screen)) {
                    logJoined(client, "once joined");
                    client.getConnection().getConnection().disconnect(Component.literal("harness leaving"));
                    step++;
                }
            }
            case 5 -> {
                if (screen instanceof DisconnectedScreen) {
                    LOG.info("CRYPTPACKET_RESULT once left button={}", has(screen, join));
                    String target = System.getProperty("cryptpacket.autoconnect");
                    ConnectScreen.startConnecting(new TitleScreen(), client, ServerAddress.parseString(target),
                            new ServerData("harness", target, ServerData.Type.OTHER), false, null);
                    step++;
                }
            }
            case 6 -> {
                if (screen instanceof DisconnectedScreen) {
                    log(client, "once-7-refused", screen);
                    step++;
                    client.stop();
                } else if (inWorld(client, screen)) {
                    logJoined(client, "once joined_again");
                    step++;
                    client.stop();
                }
            }
            default -> {
            }
        }
    }

    // The pause screen opens by itself when the window is not in front; the player is still in the world.
    static boolean inWorld(Minecraft client, Screen screen) {
        return client.level != null && client.getConnection() != null
                && (screen == null || screen instanceof PauseScreen);
    }

    static void logJoined(Minecraft client, String name) {
        var connection = client.getConnection().getConnection();
        var channel = ((ConnectionAccessor) (Object) connection).cryptpacket$channel();
        LOG.info("CRYPTPACKET_RESULT {} record_layer={}", name,
                channel.pipeline().get("cryptpacket-decoder") != null);
    }

    private static boolean has(Screen screen, String label) {
        return McCompat.widgets(screen).stream().anyMatch(w -> w.getMessage().getString().equals(label));
    }

    private static void log(Minecraft client, String name, Screen screen) throws Exception {
        LOG.info("CRYPTPACKET_RESULT once {} screen={} size={}x{} widgets={}", name,
                screen.getClass().getSimpleName(), screen.width, screen.height, McCompat.widgets(screen).stream()
                        .map((AbstractWidget w) -> w.getMessage().getString() + " @" + w.getX() + "," + w.getY() + " "
                                + w.getWidth() + "x" + w.getHeight())
                        .collect(Collectors.joining(" | ")));
        HarnessCompat.screenshot(client, name + ".png");
    }
}
