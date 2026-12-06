package io.github.siiart.cryptpacket.fabric;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;

/** The two client moments every mod loader reports: a screen was initialized, and a client tick ended. */
public final class ClientHooks {

    private ClientHooks() {
    }

    /** The settings screen, for a loader's own "settings" entry (for example the Mods screen of NeoForge). */
    public static Screen configScreen(Screen parent) {
        return new ConfigScreen(parent, CryptPacketClient.runtime());
    }

    public static void screenInit(Minecraft client, Screen screen) {
        ApprovalScreens.screenInit(client, screen, CryptPacketClient.runtime());
        ConfigButton.screenInit(client, screen);
    }

    public static void endTick(Minecraft client) {
        ApprovalScreens.endTick(client);
        ConfigButton.endTick();
    }
}
