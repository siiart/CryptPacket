package dev.cryptpacket.fabric;

import dev.cryptpacket.fabric.common.ClientRuntime;
import dev.cryptpacket.fabric.common.PendingApproval;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.ConfirmScreen;
import net.minecraft.client.gui.screens.DisconnectedScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Adds "Trust the new key..." to the disconnect screen after a key change, behind a confirmation. */
final class ApprovalScreens {

    private static final Logger LOG = LoggerFactory.getLogger("cryptpacket");

    private ApprovalScreens() {
    }

    static void register(ClientRuntime runtime) {
        ScreenEvents.AFTER_INIT.register((client, screen, width, height) -> {
            if (!(screen instanceof DisconnectedScreen)) {
                return;
            }
            runtime.approvals().peek().ifPresent(request -> {
                Button button = Button.builder(Component.literal("Trust the new key..."),
                        pressed -> McCompat.showScreen(client, confirmation(client, screen, runtime, request)))
                        .bounds(width / 2 - 100, height - 30, 200, 20).build();
                McCompat.widgets(screen).add(button);
            });
        });
    }

    private static Screen confirmation(Minecraft client, Screen parent, ClientRuntime runtime,
            PendingApproval.Request request) {
        Component message = Component.literal(request.serverId()
                + "\nPinned:    " + request.pinnedFingerprint()
                + "\nPresented: " + request.presentedFingerprint()
                + "\nAccept only if the server operator published the presented fingerprint.");
        return new ConfirmScreen(accepted -> {
            if (accepted && !runtime.approvals().approve(request, runtime.trust())) {
                LOG.warn("event=approval_superseded server={}", request.serverId());
            }
            McCompat.showScreen(client, parent);
        }, Component.literal("Trust the new server key?"), message);
    }
}
