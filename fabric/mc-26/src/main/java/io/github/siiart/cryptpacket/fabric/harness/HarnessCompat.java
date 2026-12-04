package io.github.siiart.cryptpacket.fabric.harness;

import com.mojang.blaze3d.pipeline.RenderTarget;
import java.lang.reflect.Method;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.screens.Screen;

/** Development-only differences between Minecraft versions; excluded from the distributable jar. */
final class HarnessCompat {

    private HarnessCompat() {
    }

    // 26.1 has the main render target on Minecraft; later versions on the game renderer.
    static void screenshot(Minecraft client, String name) throws ReflectiveOperationException {
        Object target;
        try {
            target = Minecraft.class.getMethod("getMainRenderTarget").invoke(client);
        } catch (NoSuchMethodException newer) {
            target = client.gameRenderer.getClass().getMethod("mainRenderTarget").invoke(client.gameRenderer);
        }
        Screenshot.grab(client.gameDirectory, name, (RenderTarget) target, 1, message -> {
        });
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
