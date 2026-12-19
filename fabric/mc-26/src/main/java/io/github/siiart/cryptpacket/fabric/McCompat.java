package io.github.siiart.cryptpacket.fabric;

import java.util.List;
import net.fabricmc.fabric.api.client.screen.v1.Screens;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.resources.Identifier;

/** The only code that differs between Minecraft families; see the sibling module for the other variant. */
public final class McCompat {

    public static final Identifier HELLO = Identifier.fromNamespaceAndPath("cryptpacket", "hello");
    public static final Identifier HANDSHAKE = Identifier.fromNamespaceAndPath("cryptpacket", "handshake");

    private McCompat() {
    }

    /** The debug screen is also drawn while F3 is off, for the entries set to "always". */
    public static boolean debugScreenOpen(Minecraft client) {
        return client.debugEntries.isOverlayVisible();
    }

    public static void showScreen(Minecraft client, Screen screen) {
        client.setScreenAndShow(screen);
    }

    public static List<AbstractWidget> widgets(Screen screen) {
        return Screens.getWidgets(screen);
    }
}
