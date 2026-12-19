package io.github.siiart.cryptpacket.fabric.harness;

import com.mojang.blaze3d.pipeline.RenderTarget;
import java.io.File;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.function.Consumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.multiplayer.ServerSelectionList;

/** Development-only differences between Minecraft versions; excluded from the distributable jar. */
final class HarnessCompat {

    private HarnessCompat() {
    }

    /** Where to point the mouse for the tooltip of an entry's ping bars; rows are 305 wide and 36 high. */
    static int[] pingIcon(Screen screen, ServerSelectionList.OnlineServerEntry entry, int index) {
        return new int[] {screen.width / 2 + 141, 40 + 36 * index};
    }

    static Screen currentScreen(Minecraft client) {
        return client.screen;
    }

    // F3 is a debug entry list from 1.21.9, reached by name; before that the overlay is compiled against.
    static void toggleDebugScreen(Minecraft client) throws ReflectiveOperationException {
        for (String[] names : new String[][] {{"field_61504", "method_72774"}, {"debugEntries", "toggleDebugOverlay"}}) {
            try {
                Object entries = Minecraft.class.getField(names[0]).get(client);
                entries.getClass().getMethod(names[1]).invoke(entries);
                return;
            } catch (NoSuchFieldException e) {
                // the other name, or an older game
            }
        }
        client.getDebugOverlay().toggleOverlay();
    }

    // The parameters of Screenshot.grab changed during 1.21.x (and its name differs at runtime), so match by type.
    static void screenshot(Minecraft client, String name) throws ReflectiveOperationException {
        RenderTarget target = client.getMainRenderTarget();
        for (Method method : Screenshot.class.getDeclaredMethods()) {
            Class<?>[] types = method.getParameterTypes();
            if (!Modifier.isStatic(method.getModifiers()) || types.length < 4 || types[0] != File.class
                    || types[1] != String.class || !types[2].isInstance(target)
                    || types[types.length - 1] != Consumer.class) {
                continue;
            }
            Object[] arguments = new Object[types.length];
            arguments[0] = client.gameDirectory;
            arguments[1] = name;
            arguments[2] = target;
            for (int i = 3; i < types.length - 1; i++) {
                arguments[i] = 1;
            }
            arguments[types.length - 1] = (Consumer<Object>) message -> {
            };
            method.setAccessible(true);
            method.invoke(null, arguments);
            return;
        }
        throw new NoSuchMethodException("Screenshot.grab");
    }
}
