package io.github.siiart.cryptpacket.fabric;

import io.github.siiart.cryptpacket.fabric.mixin.ScreenInvoker;
import java.util.AbstractList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.screens.Screen;

/** The only code that differs between Minecraft families, as in the Fabric modules (see the sibling module). */
public final class McCompat {

    // As text, like in the 1.21 module (the game's class for a name is Identifier here).
    public static final String HELLO = "cryptpacket:hello";
    public static final String HANDSHAKE = "cryptpacket:handshake";

    private McCompat() {
    }

    /** The debug screen is also drawn while F3 is off, for the entries set to "always". */
    public static boolean debugScreenOpen(Minecraft client) {
        return client.debugEntries.isOverlayVisible();
    }

    public static void showScreen(Minecraft client, Screen screen) {
        client.setScreenAndShow(screen);
    }

    /** The widgets of a screen, to look in and to add to (the Fabric API offers the same with its own list). */
    public static List<AbstractWidget> widgets(Screen screen) {
        return new Widgets(screen);
    }

    private static final class Widgets extends AbstractList<AbstractWidget> {
        private final Screen screen;

        Widgets(Screen screen) {
            this.screen = screen;
        }

        private List<AbstractWidget> snapshot() {
            return screen.children().stream().filter(AbstractWidget.class::isInstance)
                    .map(AbstractWidget.class::cast).toList();
        }

        @Override
        public AbstractWidget get(int index) {
            return snapshot().get(index);
        }

        @Override
        public int size() {
            return snapshot().size();
        }

        @Override
        public boolean contains(Object o) {
            return screen.children().contains(o);
        }

        @Override
        public void add(int index, AbstractWidget widget) {
            ((ScreenInvoker) screen).cryptpacket$addRenderableWidget(widget);
        }
    }
}
