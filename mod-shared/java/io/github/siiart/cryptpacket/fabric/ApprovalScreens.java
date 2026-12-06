package io.github.siiart.cryptpacket.fabric;

import io.github.siiart.cryptpacket.fabric.common.ClientRuntime;
import io.github.siiart.cryptpacket.fabric.common.PendingApproval;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.ConfirmScreen;
import net.minecraft.client.gui.screens.ConnectScreen;
import net.minecraft.client.gui.screens.DisconnectedScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.gui.screens.multiplayer.JoinMultiplayerScreen;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.multiplayer.resolver.ServerAddress;
import net.minecraft.network.chat.Component;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Adds "Trust the new key..." to the disconnect screen after a key change, behind a confirmation.
 * Once the key is trusted the same button reconnects with the server-list entry that was refused, by itself after a
 * short countdown unless the player leaves the screen first.
 */
final class ApprovalScreens {

    private static final Logger LOG = LoggerFactory.getLogger("cryptpacket");
    private static final int WIDTH = 200;
    private static final int HEIGHT = 20;
    private static final long COUNTDOWN_NANOS = 5_000_000_000L;

    /** The button of the disconnect screen being shown, with what it needs after the key is trusted. */
    private static final class Offer {
        final Screen screen;
        final PendingApproval.Request request;
        final ServerData server;
        final Button button;
        boolean trusted;
        long deadline;
        int shown;

        Offer(Screen screen, PendingApproval.Request request, ServerData server, Button button) {
            this.screen = screen;
            this.request = request;
            this.server = server;
            this.button = button;
        }
    }

    private static volatile String refusedId;
    private static volatile ServerData refusedServer;
    private static volatile Offer current;

    private ApprovalScreens() {
    }

    /**
     * Lets go of the disconnect screens once the player has left them (joined a server, or went back to the menus):
     * a closed screen is not kept alive, and the tick has nothing left to move or count down.
     */
    static void release() {
        current = null;
        PlaintextScreens.release();
    }

    /** Remembers the server-list entry of a refused connection, so reconnecting uses exactly the same address. */
    static void remember(String serverId, ServerData server) {
        refusedServer = server;
        refusedId = serverId;
    }

    /** A screen was initialized (opened, resized or returned to). */
    static void screenInit(Minecraft client, Screen screen, ClientRuntime runtime) {
        // Reaching any of these means a permitted connection never started; the permission must not linger.
        if (screen instanceof DisconnectedScreen || screen instanceof JoinMultiplayerScreen
                || screen instanceof TitleScreen) {
            runtime.plaintext().revoke();
            runtime.transfers().forget();
        }
        if (screen instanceof JoinMultiplayerScreen || screen instanceof TitleScreen) {
            release();
            return;
        }
        if (!(screen instanceof DisconnectedScreen)) {
            cancelCountdown(screen);
            return;
        }
        // A server that stopped encrypting is the newer refusal; both buttons share one place.
        if (PlaintextScreens.attach(client, screen, runtime)) {
            current = null;
            return;
        }
        // Initializing the same screen again (resize, returning from the dialog) keeps its button.
        if (current != null && current.screen == screen) {
            if (!McCompat.widgets(screen).contains(current.button)) {
                McCompat.widgets(screen).add(current.button);
            }
            return;
        }
        current = null;
        runtime.approvals().take().ifPresent(request -> current = add(client, screen, runtime, request));
    }

    /**
     * The end of a client tick. Resizing the window does not rebuild this screen, and per-screen events are reset on
     * every init.
     */
    static void endTick(Minecraft client) {
        PlaintextScreens.reposition();
        Offer offer = current;
        if (offer != null) {
            place(offer.button, offer.screen);
            countDown(client, offer);
        }
    }

    private static Offer add(Minecraft client, Screen screen, ClientRuntime runtime,
            PendingApproval.Request request) {
        ServerData server = request.serverId().equals(refusedId) ? refusedServer : null;
        Offer[] holder = new Offer[1];
        Button button = Button.builder(Component.literal("Trust the new key..."), pressed -> {
            Offer offer = holder[0];
            if (offer.trusted) {
                reconnect(client, screen, offer);
            } else {
                McCompat.showScreen(client, confirmation(client, screen, runtime, offer));
            }
        }).bounds(0, 0, WIDTH, HEIGHT).build();
        holder[0] = new Offer(screen, request, server, button);
        McCompat.widgets(screen).add(button);
        place(button, screen);
        return holder[0];
    }

    private static void place(Button button, Screen screen) {
        button.setX(screen.width / 2 - WIDTH / 2);
        button.setY(screen.height - 30);
    }

    private static void reconnect(Minecraft client, Screen parent, Offer offer) {
        offer.deadline = 0;
        ServerData server = offer.server;
        LOG.info("event=reconnect server={}", server.ip);
        ConnectScreen.startConnecting(parent, client, ServerAddress.parseString(server.ip), server, false, null);
    }

    private static void countDown(Minecraft client, Offer offer) {
        if (offer.deadline == 0) {
            return;
        }
        long left = offer.deadline - System.nanoTime();
        if (left <= 0) {
            LOG.info("event=auto_reconnect server={}", offer.server.ip);
            reconnect(client, offer.screen, offer);
            return;
        }
        int seconds = (int) ((left + 999_999_999L) / 1_000_000_000L);
        if (seconds != offer.shown) {
            offer.shown = seconds;
            offer.button.setMessage(Component.literal("Key trusted - reconnect (" + seconds + ")"));
        }
    }

    /** Any other screen opening means the player left; the reconnect must not pull them back. */
    private static void cancelCountdown(Screen opened) {
        Offer offer = current;
        if (offer != null && offer.screen != opened && offer.deadline != 0) {
            offer.deadline = 0;
            LOG.info("event=auto_reconnect_cancelled");
        }
    }

    private static Screen confirmation(Minecraft client, Screen parent, ClientRuntime runtime, Offer offer) {
        PendingApproval.Request request = offer.request;
        String pinned = request.pinnedFingerprint() != null ? request.pinnedFingerprint()
                : "(none for " + request.suiteId() + ")";
        Component message = Component.literal(request.serverId()
                + "\nPinned:    " + pinned
                + "\nPresented: " + request.presentedFingerprint()
                + "\nAccept only if the server operator published the presented fingerprint.");
        return new ConfirmScreen(accepted -> {
            if (accepted) {
                approve(runtime, offer);
            }
            McCompat.showScreen(client, parent);
        }, Component.literal("Trust the new server key?"), message);
    }

    private static void approve(ClientRuntime runtime, Offer offer) {
        PendingApproval.Request request = offer.request;
        boolean applied;
        try {
            applied = runtime.approvals().approve(request, runtime.trust());
        } catch (RuntimeException e) {
            // Nothing was approved; the button stays usable for when the trust file can be written again.
            LOG.warn("event=approval_not_saved server={}", request.serverId(), e);
            offer.button.setMessage(Component.literal("Could not save the key - see the log"));
            return;
        }
        if (applied) {
            LOG.info("event=approval_accepted server={}", request.serverId());
            trusted(offer);
        } else {
            LOG.warn("event=approval_superseded server={}", request.serverId());
            offer.button.setMessage(Component.literal("Not applied - a newer key change arrived"));
            offer.button.active = false;
        }
    }

    private static void trusted(Offer offer) {
        if (offer.server != null) {
            offer.trusted = true;
            offer.deadline = System.nanoTime() + COUNTDOWN_NANOS;
        } else {
            // Without the original server-list entry a reconnect could use another address (virtual hosts).
            offer.button.setMessage(Component.literal("Key trusted - reconnect from the server list"));
            offer.button.active = false;
        }
    }
}
