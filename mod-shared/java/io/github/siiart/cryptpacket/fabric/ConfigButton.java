package io.github.siiart.cryptpacket.fabric;

import io.github.siiart.cryptpacket.fabric.common.ButtonPlacement;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.multiplayer.JoinMultiplayerScreen;
import net.minecraft.network.chat.Component;

/**
 * Adds the button that opens the settings to the top right corner of the server list, or just left of the buttons
 * other mods have put there.
 */
final class ConfigButton {

    private static final int WIDTH = 90;
    private static final int HEIGHT = 20;
    private static final int MARGIN = 6;
    private static final int TITLE_HALF_WIDTH = 56;
    private static final int MAX_OTHER_HEIGHT = 40;

    private static Screen screen;
    private static Button button;

    private ConfigButton() {
    }

    /** A screen was initialized (opened, resized or returned to). */
    static void screenInit(Minecraft client, Screen opened) {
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
    }

    /** The end of a client tick: a resize does not always initialize the screen again. */
    static void endTick() {
        place();
    }

    private static void place() {
        if (button == null) {
            return;
        }
        List<ButtonPlacement.Box> others = new ArrayList<>();
        // Other mods may have put buttons in the same corner. The list of servers fills the screen and is not one of
        // them: nothing that tall is a button.
        for (AbstractWidget widget : McCompat.widgets(screen)) {
            if (widget != button && widget.visible && widget.getHeight() <= MAX_OTHER_HEIGHT) {
                others.add(new ButtonPlacement.Box(widget.getX(), widget.getY(), widget.getWidth(),
                        widget.getHeight()));
            }
        }
        // Not left of the title, which is in the middle of the screen.
        ButtonPlacement.Position position = ButtonPlacement.place(screen.width, WIDTH, HEIGHT, MARGIN,
                screen.width / 2 + TITLE_HALF_WIDTH, others);
        button.setX(position.x());
        button.setY(position.y());
    }
}
