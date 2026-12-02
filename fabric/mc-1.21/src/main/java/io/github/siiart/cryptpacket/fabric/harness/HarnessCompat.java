package io.github.siiart.cryptpacket.fabric.harness;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;

/** Development-only differences between Minecraft versions; excluded from the distributable jar. */
final class HarnessCompat {

    private HarnessCompat() {
    }

    static Screen currentScreen(Minecraft client) {
        return client.screen;
    }
}
