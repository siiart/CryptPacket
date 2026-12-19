package io.github.siiart.cryptpacket.fabric;

import io.github.siiart.cryptpacket.fabric.common.DebugScreenState;
import io.github.siiart.cryptpacket.fabric.mixin.ScreenInvoker;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.util.AbstractList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/** The only code that differs between Minecraft families, as in the Fabric modules (see the sibling module). */
public final class McCompat {

    // As text: the game's class for a name is ResourceLocation, or Identifier from Minecraft 1.21.11.
    public static final String HELLO = "cryptpacket:hello";
    public static final String HANDSHAKE = "cryptpacket:handshake";

    // One method under two names (renderComponentTooltip, then setComponentTooltipForNextFrame from 1.21.6).
    // NeoForge runs the game with the names of the Minecraft version, which Fabric's stable names hide.
    private static final MethodHandle TOOLTIP = tooltipHandle();

    /** Whether a tooltip is one line unless given as a list: setComponentTooltipForNextFrame exists from 1.21.6. */
    public static final boolean SINGLE_LINE_TOOLTIP = hasMethod("setComponentTooltipForNextFrame");

    private McCompat() {
    }

    private static MethodHandle tooltipHandle() {
        for (String name : new String[] {"renderComponentTooltip", "setComponentTooltipForNextFrame"}) {
            try {
                return MethodHandles.publicLookup().findVirtual(GuiGraphics.class, name,
                        MethodType.methodType(void.class, Font.class, List.class, int.class, int.class));
            } catch (ReflectiveOperationException e) {
                // the other name
            }
        }
        return null;
    }

    private static boolean hasMethod(String name) {
        try {
            GuiGraphics.class.getMethod(name, Font.class, List.class, int.class, int.class);
            return true;
        } catch (NoSuchMethodException e) {
            return false;
        }
    }

    /** Draws the tooltip lines; false when this game version offers no such method. */
    public static boolean tooltip(GuiGraphics graphics, Font font, List<Component> lines, int x, int y) {
        if (TOOLTIP == null) {
            return false;
        }
        try {
            TOOLTIP.invoke(graphics, font, lines, x, y);
            return true;
        } catch (Throwable e) {
            throw new IllegalStateException(e);
        }
    }

    // Minecraft.debugEntries and its isOverlayVisible (isF3Visible before 1.21.11).
    private static final DebugScreenState DEBUG_SCREEN = DebugScreenState.of(Minecraft.class,
            List.of("debugEntries"), List.of("isOverlayVisible", "isF3Visible"));

    public static boolean debugScreenOpen(Minecraft client) {
        return DEBUG_SCREEN.isOpen(client);
    }

    public static void showScreen(Minecraft client, Screen screen) {
        client.setScreen(screen);
    }

    /**
     * Replaces the status icon of a server list entry with its blue copy. The icon is a ResourceLocation, or an
     * Identifier from Minecraft 1.21.11, so the field and the methods are reached by name.
     */
    public static void blueStatusIcon(Object entry) {
        try {
            java.lang.reflect.Field field = entry.getClass().getDeclaredField("statusIcon");
            field.setAccessible(true);
            Object icon = field.get(entry);
            Class<?> type = icon.getClass();
            String path = (String) type.getMethod("getPath").invoke(icon);
            field.set(entry, type.getMethod("withDefaultNamespace", String.class)
                    .invoke(null, "gui/sprites/" + path + "_cryptpacket"));
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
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
