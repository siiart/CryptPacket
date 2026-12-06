package io.github.siiart.cryptpacket.fabric;

import io.github.siiart.cryptpacket.fabric.common.ClientRuntime;
import java.util.Optional;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.ConfirmScreen;
import net.minecraft.client.gui.screens.ConnectScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.multiplayer.resolver.ServerAddress;
import net.minecraft.network.chat.Component;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Adds "Join without encryption..." to the disconnect screen when a pinned server stopped encrypting, behind a
 * warning. Confirming reconnects with the same server-list entry; once that join succeeds the player is not asked
 * again until the server offers encryption. The pinned key is kept.
 */
final class PlaintextScreens {

    private static final Logger LOG = LoggerFactory.getLogger("cryptpacket");
    private static final int WIDTH = 200;
    private static final int HEIGHT = 20;

    /** The disconnect screen that carries the button. */
    private record Shown(Screen screen, Button button) {
    }

    private static volatile ServerData refusedServer;
    // Written from the render thread and from the thread that starts a connection (see release()).
    private static volatile Shown shown;

    private PlaintextScreens() {
    }

    /**
     * Lets go of the screen once the player has left it (joined a server, or went back to the menus), so a closed
     * screen is not kept alive and the tick has nothing left to move.
     */
    static void release() {
        shown = null;
    }

    /** Called when such a connection is refused. Without the server-list entry there is nothing to reconnect with. */
    static void offer(ClientRuntime runtime, String serverId, ServerData server) {
        if (server != null) {
            refusedServer = server;
            runtime.plaintext().offer(serverId);
        }
    }

    /** Adds the button when this disconnect screen belongs to such a refusal; true if the screen has it. */
    static boolean attach(Minecraft client, Screen screen, ClientRuntime runtime) {
        Shown current = shown;
        if (current == null || current.screen != screen) {
            Optional<String> offered = runtime.plaintext().takeOffer();
            if (offered.isEmpty()) {
                return false;
            }
            current = new Shown(screen, create(client, screen, runtime, offered.get(), refusedServer));
            shown = current;
        }
        if (!McCompat.widgets(screen).contains(current.button)) {
            McCompat.widgets(screen).add(current.button);
        }
        place(current);
        return true;
    }

    // Resizing the window does not rebuild the disconnect screen.
    static void reposition() {
        Shown current = shown;
        if (current != null) {
            place(current);
        }
    }

    private static void place(Shown current) {
        current.button.setX(current.screen.width / 2 - WIDTH / 2);
        current.button.setY(current.screen.height - 30);
    }

    private static Button create(Minecraft client, Screen screen, ClientRuntime runtime, String serverId,
            ServerData server) {
        return Button.builder(Component.translatable("cryptpacket.plaintext.button"),
                pressed -> McCompat.showScreen(client, new ConfirmScreen(accepted -> {
                    if (!accepted) {
                        McCompat.showScreen(client, screen);
                        return;
                    }
                    runtime.plaintext().grant(serverId);
                    LOG.warn("event=unencrypted_accepted server={}", serverId);
                    ConnectScreen.startConnecting(screen, client, ServerAddress.parseString(server.ip), server,
                            false, null);
                }, Component.translatable("cryptpacket.plaintext.title"),
                        Component.translatable("cryptpacket.plaintext.message", serverId))))
                .bounds(0, 0, WIDTH, HEIGHT).build();
    }
}
