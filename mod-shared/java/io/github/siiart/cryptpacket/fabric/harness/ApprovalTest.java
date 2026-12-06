package io.github.siiart.cryptpacket.fabric.harness;

import io.github.siiart.cryptpacket.fabric.McCompat;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.stream.Collectors;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.ConfirmScreen;
import net.minecraft.client.gui.screens.ConnectScreen;
import net.minecraft.client.gui.screens.DisconnectedScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.multiplayer.resolver.ServerAddress;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Development-only: after a key change, shows an unrelated disconnect screen, then approves the key while the trust
 * file cannot be written, and again once it can. Used together with {@code autoconnect}, {@code keepOpen},
 * {@code configDir} and a {@code pin} that does not match the server.
 */
public final class ApprovalTest {

    private static final Logger LOG = LoggerFactory.getLogger("cryptpacket-harness");
    private static final String OFFER = "Trust the new key";
    private static final String NOT_SAVED = "Could not save the key";
    private static final int PAUSE = 40;
    private static final int GIVE_UP = 3000;
    private static int ticks;
    private static int step;
    private static int shownAt;

    private ApprovalTest() {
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
                LOG.error("CRYPTPACKET_RESULT approval failed step={}", step, e);
                client.stop();
            }
            if (ticks > GIVE_UP) {
                Screen open = HarnessCompat.currentScreen(client);
                LOG.error("CRYPTPACKET_RESULT approval timeout step={} screen={}", step,
                        open == null ? null : open.getClass().getName());
                client.stop();
            }
        });
    }

    // Each step waits for its screen (or for the world) and then moves on.
    private static void run(Minecraft client, Screen screen) throws Exception {
        // A directory where the temporary file goes makes every write of the trust file fail.
        Path blocker = Path.of(System.getProperty("cryptpacket.configDir"), "cryptpacket", "trust.json.tmp");
        switch (step) {
            case 0 -> {
                if (screen instanceof DisconnectedScreen) {
                    report(client, "refused", screen);
                    McCompat.showScreen(client, new DisconnectedScreen(new TitleScreen(), Component.literal("harness"),
                            Component.literal("an unrelated disconnect")));
                    step++;
                }
            }
            case 1 -> {
                if (screen instanceof DisconnectedScreen) {
                    if (shownAt == 0) {
                        report(client, "unrelated", screen);
                        shownAt = ticks;
                    } else if (ticks - shownAt >= 3 * PAUSE) {
                        // Waited, because the proxy refuses logins that follow each other too quickly.
                        connect(client);
                        step++;
                    }
                }
            }
            case 2 -> {
                if (screen instanceof DisconnectedScreen) {
                    report(client, "refused_again", screen);
                    Files.createDirectory(blocker);
                    UiTest.press(screen, OFFER);
                    step++;
                }
            }
            case 3, 5 -> {
                if (screen instanceof ConfirmScreen) {
                    UiTest.press(screen, CommonComponents.GUI_YES.getString());
                    step++;
                }
            }
            case 4 -> {
                if (screen instanceof DisconnectedScreen) {
                    report(client, "not_saved", screen);
                    Files.delete(blocker);
                    UiTest.press(screen, NOT_SAVED);
                    step++;
                }
            }
            case 6 -> {
                if (screen instanceof DisconnectedScreen) {
                    report(client, "saved", screen);
                    step++;
                }
            }
            case 7 -> {
                // The countdown reconnects by itself.
                if (PlaintextTest.inWorld(client, screen)) {
                    PlaintextTest.logJoined(client, "approval joined");
                    step++;
                    client.stop();
                }
            }
            default -> {
            }
        }
    }

    private static void connect(Minecraft client) {
        String target = System.getProperty("cryptpacket.autoconnect");
        ConnectScreen.startConnecting(new TitleScreen(), client, ServerAddress.parseString(target),
                new ServerData("harness", target, ServerData.Type.OTHER), false, null);
    }

    private static void report(Minecraft client, String name, Screen screen) throws Exception {
        String widgets = McCompat.widgets(screen).stream()
                .map(widget -> widget.getMessage().getString() + (widget.active ? "" : " (inactive)"))
                .collect(Collectors.joining(" | "));
        // The refusal reason spans lines; the checks match one log line.
        LOG.info("CRYPTPACKET_RESULT approval {} widgets={}", name, widgets.replaceAll("\\R", " "));
        HarnessCompat.screenshot(client, "approval-" + name + ".png");
    }
}
