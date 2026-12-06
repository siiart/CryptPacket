package io.github.siiart.cryptpacket.fabric.harness;

import io.github.siiart.cryptpacket.fabric.CryptPacketClient;
import io.github.siiart.cryptpacket.fabric.McCompat;
import java.lang.reflect.Field;
import java.util.function.Consumer;
import java.util.stream.Collectors;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.gui.screens.multiplayer.JoinMultiplayerScreen;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Development-only: walks through the settings screen, logging what is shown and taking screenshots. */
public final class UiTest {

    private static final Logger LOG = LoggerFactory.getLogger("cryptpacket-harness");
    private static final int PAUSE = 30;
    private static int ticks;
    private static int step;

    private UiTest() {
    }

    public static void install(Consumer<Consumer<Minecraft>> ticker) {
        ticker.accept(client -> {
            ticks++;
            if (ticks < 300 || ticks % PAUSE != 0 || HarnessCompat.currentScreen(client) == null) {
                return;
            }
            try {
                run(client, HarnessCompat.currentScreen(client), step++);
            } catch (Exception | LinkageError e) {
                LOG.error("CRYPTPACKET_RESULT ui failed step={}", step - 1, e);
                client.stop();
            }
        });
    }

    private static void run(Minecraft client, Screen screen, int current) throws Exception {
        switch (current) {
            case 0 -> McCompat.showScreen(client, new JoinMultiplayerScreen(new TitleScreen()));
            case 1 -> {
                shot(client, "ui-1-multiplayer", screen);
                press(screen, "CryptPacket");
            }
            case 2 -> {
                shot(client, "ui-2-settings", screen);
                press(screen, "X25519+ML-KEM-768");
            }
            case 3 -> {
                shot(client, "ui-3-exchange-off", screen);
                press(screen, CommonComponents.GUI_DONE.getString());
            }
            case 4 -> {
                shot(client, "ui-4-back", screen);
                press(screen, "CryptPacket");
            }
            case 5 -> press(screen, Component.translatable("cryptpacket.options.encryption").getString());
            case 6 -> {
                shot(client, "ui-5-confirm", screen);
                press(screen, CommonComponents.GUI_YES.getString());
            }
            case 7 -> {
                shot(client, "ui-6-off", screen);
                press(screen, CommonComponents.GUI_DONE.getString());
            }
            case 8 -> {
                var config = CryptPacketClient.runtime().config();
                LOG.info("CRYPTPACKET_RESULT ui saved enabled={} suites={}", config.enabled(), config.suites());
                if (hasModMenu()) {
                    // Mod Menu's own lookup: proves that the entry point is found and builds a screen.
                    Screen fromModMenu = (Screen) Class.forName("com.terraformersmc.modmenu.ModMenu")
                            .getMethod("getConfigScreen", String.class, Screen.class)
                            .invoke(null, "cryptpacket", screen);
                    LOG.info("CRYPTPACKET_RESULT ui modmenu_screen={}",
                            fromModMenu == null ? "none" : fromModMenu.getClass().getSimpleName());
                    if (fromModMenu != null) {
                        McCompat.showScreen(client, fromModMenu);
                    }
                }
            }
            default -> {
                shot(client, "ui-7-last", screen);
                LOG.info("CRYPTPACKET_RESULT ui done");
                client.stop();
            }
        }
    }

    private static boolean hasModMenu() {
        try {
            Class.forName("com.terraformersmc.modmenu.ModMenu");
            return true;
        } catch (ClassNotFoundException e) {
            return false;
        }
    }

    private static void shot(Minecraft client, String name, Screen screen) throws Exception {
        LOG.info("CRYPTPACKET_RESULT ui {} screen={} size={}x{} widgets={}", name, screen.getClass().getSimpleName(),
                screen.width, screen.height, McCompat.widgets(screen).stream().map(UiTest::describe)
                        .collect(Collectors.joining(" | ")));
        HarnessCompat.screenshot(client, name + ".png");
    }

    private static String describe(AbstractWidget widget) {
        return widget.getMessage().getString() + (widget.active ? "" : " (inactive)") + " @" + widget.getX() + ","
                + widget.getY() + " " + widget.getWidth() + "x" + widget.getHeight();
    }

    // A click's signature differs between versions; the button's press action does not.
    static void press(Screen screen, String label) throws Exception {
        for (AbstractWidget widget : McCompat.widgets(screen)) {
            if (widget instanceof Button button && widget.getMessage().getString().startsWith(label)) {
                for (Class<?> type = button.getClass(); type != null; type = type.getSuperclass()) {
                    for (Field field : type.getDeclaredFields()) {
                        if (field.getType() == Button.OnPress.class) {
                            field.setAccessible(true);
                            ((Button.OnPress) field.get(button)).onPress(button);
                            return;
                        }
                    }
                }
            }
        }
        throw new IllegalStateException("no button " + label + " on " + screen.getClass().getName());
    }
}
