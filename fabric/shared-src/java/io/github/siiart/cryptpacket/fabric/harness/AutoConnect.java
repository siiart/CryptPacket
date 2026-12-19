package io.github.siiart.cryptpacket.fabric.harness;

import io.github.siiart.cryptpacket.core.netty.RecordLayer;
import io.github.siiart.cryptpacket.core.suite.NoiseNxSuite;
import io.github.siiart.cryptpacket.fabric.CryptPacketClient;
import io.github.siiart.cryptpacket.fabric.McCompat;
import io.github.siiart.cryptpacket.fabric.common.ServerId;
import io.github.siiart.cryptpacket.fabric.mixin.CommonListenerAccessor;
import io.github.siiart.cryptpacket.fabric.mixin.ConnectionAccessor;
import java.lang.reflect.Field;
import java.lang.reflect.RecordComponent;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientConfigurationConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientLoginNetworking;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.ConnectScreen;
import net.minecraft.client.gui.screens.DisconnectedScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.multiplayer.ClientConfigurationPacketListenerImpl;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.multiplayer.resolver.ServerAddress;
import net.minecraft.network.chat.Component;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Development-only: connects automatically and logs results that integration/verify-fabric.ps1 reads. */
public final class AutoConnect {

    private static final Logger LOG = LoggerFactory.getLogger("cryptpacket-harness");
    private static boolean started;
    private static int ticks;
    private static int joinedAt = -1;

    private AutoConnect() {
    }

    public static void install() {
        String pin = System.getProperty("cryptpacket.pin");
        if (pin != null && !pin.isEmpty()) {
            CryptPacketClient.runtime().trust().pinIfAbsent(ServerId.normalize(pin), NoiseNxSuite.HYBRID_ID,
                    "SHA256:bogus");
        }
        if (Boolean.getBoolean("cryptpacket.disabled")) {
            ClientLoginNetworking.unregisterGlobalReceiver(McCompat.HELLO);
            ClientLoginNetworking.unregisterGlobalReceiver(McCompat.HANDSHAKE);
            LOG.info("CRYPTPACKET_RESULT disabled");
        }
        ClientConfigurationConnectionEvents.INIT.register((handler, client) ->
                LOG.info("CRYPTPACKET_RESULT login_finished record_layer={}", isUpgraded(handler)));
        ClientPlayConnectionEvents.JOIN.register((handler, sender, client) -> {
            LOG.info("CRYPTPACKET_RESULT play_joined");
            joinedAt = ticks;
        });
        ScreenEvents.AFTER_INIT.register((client, screen, width, height) -> {
            if (screen instanceof DisconnectedScreen) {
                boolean offered = McCompat.widgets(screen).stream()
                        .anyMatch(widget -> widget.getMessage().getString().startsWith("Trust the new key"));
                LOG.info("CRYPTPACKET_RESULT disconnected approval_button={} reason={}", offered,
                        reasonOf(screen));
            }
        });
        ClientTickEvents.END_CLIENT_TICK.register(AutoConnect::onTick);
    }

    // The F3+F6 screen, searched for the entry; the class is missing from the version the 1.21.x module compiles with.
    private static void openDebugOptions(Minecraft client) throws ReflectiveOperationException {
        Class<?> type;
        try {
            type = Class.forName("net.minecraft.class_11644");
        } catch (ClassNotFoundException named) {
            type = Class.forName("net.minecraft.client.gui.screens.debug.DebugOptionsScreen");
        }
        Screen screen = (Screen) type.getConstructor().newInstance();
        McCompat.showScreen(client, screen);
        McCompat.widgets(screen).stream().filter(EditBox.class::isInstance).map(EditBox.class::cast)
                .forEach(search -> search.setValue("cryptpacket"));
    }

    // The reason's storage differs between Minecraft versions, so read every text field the screen holds.
    private static String reasonOf(Screen screen) {
        StringBuilder text = new StringBuilder();
        for (Field field : DisconnectedScreen.class.getDeclaredFields()) {
            try {
                field.setAccessible(true);
                Object value = field.get(screen);
                if (value instanceof Component component) {
                    text.append(component.getString()).append(' ');
                } else if (value != null && value.getClass().isRecord()) {
                    // Production runtimes use intermediary names, so find the component by type, not by name.
                    for (RecordComponent part : value.getClass().getRecordComponents()) {
                        if (part.getType() == Component.class
                                && part.getAccessor().invoke(value) instanceof Component reason) {
                            text.append(reason.getString()).append(' ');
                        }
                    }
                }
            } catch (ReflectiveOperationException | RuntimeException ignored) {
                // not a text field
            }
        }
        return text.toString().replace('\n', ' ').trim();
    }

    private static boolean isUpgraded(ClientConfigurationPacketListenerImpl handler) {
        var connection = ((CommonListenerAccessor) (Object) handler).cryptpacket$connection();
        var channel = ((ConnectionAccessor) (Object) connection).cryptpacket$channel();
        return channel.pipeline().get(RecordLayer.DECODER_NAME) != null;
    }

    private static void onTick(Minecraft client) {
        ticks++;
        String target = System.getProperty("cryptpacket.autoconnect");
        if (!started && ticks > 100 && client.level == null && HarnessCompat.currentScreen(client) != null) {
            started = true;
            LOG.info("CRYPTPACKET_RESULT connecting target={}", target);
            ConnectScreen.startConnecting(new TitleScreen(), client, ServerAddress.parseString(target),
                    new ServerData("harness", target, ServerData.Type.OTHER), false, null);
        }
        if (Boolean.getBoolean("cryptpacket.keepOpen")) {
            return;
        }
        // -Dcryptpacket.debugShot=open|closed|options: a screenshot after the join, with F3 on or off, or of F3+F6.
        String shot = System.getProperty("cryptpacket.debugShot");
        if (shot != null && joinedAt >= 0) {
            try {
                if (ticks - joinedAt == 40 && shot.equals("open")) {
                    HarnessCompat.toggleDebugScreen(client);
                } else if (ticks - joinedAt == 40 && shot.equals("options")) {
                    openDebugOptions(client);
                } else if (ticks - joinedAt == 90) {
                    HarnessCompat.screenshot(client, "f3-" + shot + ".png");
                    LOG.info("CRYPTPACKET_RESULT debug_screenshot {}", shot);
                }
            } catch (ReflectiveOperationException e) {
                LOG.error("CRYPTPACKET_RESULT debug_screenshot failed", e);
            }
        }
        if (joinedAt >= 0 && ticks - joinedAt > 100) {
            LOG.info("CRYPTPACKET_RESULT stopping");
            joinedAt = -1;
            client.stop();
        }
        if (started && joinedAt < 0 && ticks > 500 && client.level == null
                && !(HarnessCompat.currentScreen(client) instanceof ConnectScreen)) {
            LOG.info("CRYPTPACKET_RESULT stopping_without_join");
            started = false;
            client.stop();
        }
    }
}
