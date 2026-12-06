package io.github.siiart.cryptpacket.fabric;

import java.util.List;
import net.fabricmc.fabric.api.client.screen.v1.Screens;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;

/** The only code that differs between Minecraft families; see the sibling module for the other variant. */
public final class McCompat {

    public static final ResourceLocation HELLO = ResourceLocation.fromNamespaceAndPath("cryptpacket", "hello");
    public static final ResourceLocation HANDSHAKE =
            ResourceLocation.fromNamespaceAndPath("cryptpacket", "handshake");

    /**
     * Whether a tooltip is one line unless given as a list (from 1.21.6): setTooltipForNextFrame(Component, int, int)
     * exists then, under its Minecraft name or its intermediary name.
     */
    public static final boolean SINGLE_LINE_TOOLTIP = hasSingleLineTooltip();

    private McCompat() {
    }

    private static boolean hasSingleLineTooltip() {
        for (String name : new String[] {"setTooltipForNextFrame", "method_71276"}) {
            try {
                GuiGraphics.class.getMethod(name, Component.class, int.class, int.class);
                return true;
            } catch (NoSuchMethodException e) {
                // the other name, or an older game
            }
        }
        return false;
    }

    public static void showScreen(Minecraft client, Screen screen) {
        client.setScreen(screen);
    }

    public static List<AbstractWidget> widgets(Screen screen) {
        return Screens.getButtons(screen);
    }
}
