package io.github.siiart.cryptpacket.fabric.harness;

import java.lang.reflect.Method;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;

/** Development-only differences between Minecraft versions; excluded from the distributable jar. */
final class HarnessCompat {

    private HarnessCompat() {
    }

    // 26.1 keeps the screen in Minecraft.screen; later versions expose it as Minecraft.gui.screen().
    static Screen currentScreen(Minecraft client) {
        try {
            Object gui = Minecraft.class.getField("gui").get(client);
            Method accessor = gui.getClass().getMethod("screen");
            return (Screen) accessor.invoke(gui);
        } catch (ReflectiveOperationException | RuntimeException newer) {
            try {
                return (Screen) Minecraft.class.getField("screen").get(client);
            } catch (ReflectiveOperationException e) {
                throw new IllegalStateException("cannot read the current screen", e);
            }
        }
    }
}
