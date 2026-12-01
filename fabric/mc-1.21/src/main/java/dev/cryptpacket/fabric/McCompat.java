package dev.cryptpacket.fabric;

import java.util.List;
import net.fabricmc.fabric.api.client.screen.v1.Screens;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.resources.ResourceLocation;

/** The only code that differs between Minecraft families; see the sibling module for the other variant. */
public final class McCompat {

    public static final ResourceLocation HELLO = ResourceLocation.fromNamespaceAndPath("cryptpacket", "hello");
    public static final ResourceLocation HANDSHAKE =
            ResourceLocation.fromNamespaceAndPath("cryptpacket", "handshake");

    private McCompat() {
    }

    public static void showScreen(Minecraft client, Screen screen) {
        client.setScreen(screen);
    }

    public static Screen currentScreen(Minecraft client) {
        return client.screen;
    }

    public static List<AbstractWidget> widgets(Screen screen) {
        return Screens.getButtons(screen);
    }
}
