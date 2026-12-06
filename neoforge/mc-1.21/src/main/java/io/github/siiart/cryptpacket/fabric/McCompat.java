package io.github.siiart.cryptpacket.fabric;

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
import net.minecraft.resources.ResourceLocation;

/** The only code that differs between Minecraft families, as in the Fabric modules (see the sibling module). */
public final class McCompat {

    public static final ResourceLocation HELLO = ResourceLocation.fromNamespaceAndPath("cryptpacket", "hello");
    public static final ResourceLocation HANDSHAKE =
            ResourceLocation.fromNamespaceAndPath("cryptpacket", "handshake");

    // One method under two names (renderComponentTooltip, then setComponentTooltipForNextFrame from 1.21.6).
    // NeoForge runs the game with the names of the Minecraft version, which Fabric's stable names hide.
    private static final MethodHandle TOOLTIP = tooltipHandle();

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

    public static void showScreen(Minecraft client, Screen screen) {
        client.setScreen(screen);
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
