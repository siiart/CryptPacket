package io.github.siiart.cryptpacket.fabric;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.multiplayer.JoinMultiplayerScreen;
import net.minecraft.network.chat.Component;

/** Adds the button that opens the settings to the top right corner of the server list. */
final class ConfigButton {

    private static final int WIDTH = 90;
    private static final int HEIGHT = 20;

    private static Screen screen;
    private static Button button;

    private ConfigButton() {
    }

    static void register() {
        ScreenEvents.AFTER_INIT.register((client, opened, width, height) -> {
            if (!(opened instanceof JoinMultiplayerScreen)) {
                return;
            }
            // Initializing the same screen again (returning from a dialog, resizing) may keep its widgets.
            if (screen != opened) {
                screen = opened;
                button = Button.builder(Component.literal("CryptPacket"), pressed -> McCompat.showScreen(client,
                        new ConfigScreen(opened, CryptPacketClient.runtime()))).bounds(0, 0, WIDTH, HEIGHT).build();
            }
            if (!McCompat.widgets(opened).contains(button)) {
                McCompat.widgets(opened).add(button);
            }
            place();
        });
        // A resize does not always initialize the screen again.
        ClientTickEvents.END_CLIENT_TICK.register(client -> place());
    }

    private static void place() {
        if (button != null) {
            button.setX(screen.width - WIDTH - 6);
            button.setY(6);
        }
    }
}
