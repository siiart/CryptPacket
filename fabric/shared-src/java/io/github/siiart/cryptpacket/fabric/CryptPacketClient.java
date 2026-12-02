package io.github.siiart.cryptpacket.fabric;

import io.github.siiart.cryptpacket.core.HandshakeException;
import io.github.siiart.cryptpacket.fabric.common.ClientLoginFlow;
import io.github.siiart.cryptpacket.fabric.common.ClientRuntime;
import io.github.siiart.cryptpacket.fabric.common.LocalPeer;
import io.github.siiart.cryptpacket.fabric.common.ServerId;
import io.github.siiart.cryptpacket.fabric.mixin.CommonListenerAccessor;
import io.github.siiart.cryptpacket.fabric.mixin.ConnectionAccessor;
import io.github.siiart.cryptpacket.fabric.mixin.HandshakeListenerAccessor;
import io.netty.buffer.Unpooled;
import io.netty.channel.Channel;
import java.nio.file.Path;
import java.util.Collections;
import java.util.Map;
import java.util.Optional;
import java.util.WeakHashMap;
import java.util.concurrent.CompletableFuture;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.networking.v1.ClientConfigurationConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientLoginConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientLoginNetworking;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.multiplayer.ClientConfigurationPacketListenerImpl;
import net.minecraft.client.multiplayer.ClientHandshakePacketListenerImpl;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.network.Connection;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public final class CryptPacketClient implements ClientModInitializer {

    private static final Logger LOG = LoggerFactory.getLogger("cryptpacket");
    private static final Map<ClientHandshakePacketListenerImpl, ClientLoginFlow> FLOWS =
            Collections.synchronizedMap(new WeakHashMap<>());
    private static volatile ClientRuntime runtime;

    public static ClientRuntime runtime() {
        return runtime;
    }

    @Override
    public void onInitializeClient() {
        String override = System.getProperty("cryptpacket.configDir");
        Path configDirectory = override != null ? Path.of(override) : FabricLoader.getInstance().getConfigDir();
        runtime = ClientRuntime.open(configDirectory);
        runtime.blockedReason().ifPresent(reason -> LOG.error("event=blocked reason={}", reason));

        ClientLoginConnectionEvents.INIT.register((handler, client) ->
                FLOWS.put(handler, runtime.newFlow(serverId(handler))));
        ClientLoginNetworking.registerGlobalReceiver(McCompat.HELLO,
                (client, handler, buf, listeners) -> onHello(handler, buf));
        ClientLoginNetworking.registerGlobalReceiver(McCompat.HANDSHAKE,
                (client, handler, buf, listeners) -> onHandshake(handler, buf));
        ClientConfigurationConnectionEvents.INIT.register((handler, client) -> refuseAtConfiguration(handler));
        ApprovalScreens.register(runtime);

        if (System.getProperty("cryptpacket.autoconnect") != null) {
            installHarness();
        }
    }

    /** Called before the vanilla encryption response; true means the connection was refused. */
    public static boolean refuseDowngrade(ClientHandshakePacketListenerImpl handler) {
        HandshakeListenerAccessor access = (HandshakeListenerAccessor) (Object) handler;
        return refuseIfNeeded(access.cryptpacket$connection(), serverId(handler));
    }

    // The configuration listener extends ClientCommonPacketListenerImpl, which carries the accessor.
    private static void refuseAtConfiguration(ClientConfigurationPacketListenerImpl handler) {
        CommonListenerAccessor access = (CommonListenerAccessor) (Object) handler;
        refuseIfNeeded(access.cryptpacket$connection(),
                idOf(access.cryptpacket$serverData(), access.cryptpacket$connection()));
    }

    private static boolean refuseIfNeeded(Connection connection, String serverId) {
        Optional<String> reason = runtime.blockedReason();
        if (reason.isPresent()) {
            // Unreadable trust data cannot be checked, but nobody sits between this machine and itself.
            reason = isLocal(connection) ? Optional.empty() : reason;
        } else {
            reason = runtime.guard().refusal(serverId, channelOf(connection));
        }
        reason.ifPresent(message -> {
            LOG.warn("event=downgrade_refused server={} reason={}", serverId, message);
            connection.disconnect(Component.literal("CryptPacket: " + message));
        });
        return reason.isPresent();
    }

    private static CompletableFuture<FriendlyByteBuf> onHello(ClientHandshakePacketListenerImpl handler,
            FriendlyByteBuf buf) {
        Connection connection = ((HandshakeListenerAccessor) (Object) handler).cryptpacket$connection();
        ClientLoginFlow flow = FLOWS.get(handler);
        if (runtime.blockedReason().isPresent()) {
            if (isLocal(connection)) {
                LOG.warn("event=blocked_local_passthrough reason={}", runtime.blockedReason().get());
                return CompletableFuture.completedFuture(null);
            }
            return refuse(connection, runtime.blockedReason().get());
        }
        if (flow == null) {
            return refuse(connection, "no login state");
        }
        try {
            byte[] reply = flow.onHello(read(buf));
            return CompletableFuture.completedFuture(reply == null ? null : wrap(reply));
        } catch (HandshakeException e) {
            return fail(connection, e, serverDataOf(handler));
        }
    }

    private static CompletableFuture<FriendlyByteBuf> onHandshake(ClientHandshakePacketListenerImpl handler,
            FriendlyByteBuf buf) {
        Connection connection = ((HandshakeListenerAccessor) (Object) handler).cryptpacket$connection();
        ClientLoginFlow flow = FLOWS.get(handler);
        if (flow == null) {
            return refuse(connection, "no login state");
        }
        try {
            return CompletableFuture.completedFuture(wrap(flow.onHandshake(read(buf), channelOf(connection))));
        } catch (HandshakeException e) {
            return fail(connection, e, serverDataOf(handler));
        }
    }

    private static ServerData serverDataOf(ClientHandshakePacketListenerImpl handler) {
        return ((HandshakeListenerAccessor) (Object) handler).cryptpacket$serverData();
    }

    private static CompletableFuture<FriendlyByteBuf> fail(Connection connection, HandshakeException e,
            ServerData server) {
        LOG.warn("event=handshake_failed reason={} message={}", e.reason(), e.getMessage());
        if (e.keyChange() != null) {
            LOG.warn("event=approval_offered server={}", e.keyChange().serverId());
            ApprovalScreens.remember(e.keyChange().serverId(), server);
        }
        return refuse(connection, describe(e));
    }

    private static CompletableFuture<FriendlyByteBuf> refuse(Connection connection, String message) {
        connection.disconnect(Component.literal("CryptPacket: " + message));
        return CompletableFuture.completedFuture(null);
    }

    private static String describe(HandshakeException e) {
        if (e.keyChange() != null) {
            var change = e.keyChange();
            if (change.pinnedFingerprint() == null) {
                return change.serverId() + " now uses " + change.suiteId() + ", which has no pinned key.\nPresented: "
                        + change.presentedFingerprint()
                        + "\nContinue only if the server operator announced the change.";
            }
            return "The key of " + change.serverId() + " has changed.\nPinned:    " + change.pinnedFingerprint()
                    + "\nPresented: " + change.presentedFingerprint()
                    + "\nContinue only if the server operator announced a new key.";
        }
        return e.getMessage();
    }

    private static String serverId(ClientHandshakePacketListenerImpl handler) {
        HandshakeListenerAccessor access = (HandshakeListenerAccessor) (Object) handler;
        return idOf(access.cryptpacket$serverData(), access.cryptpacket$connection());
    }

    private static String idOf(ServerData data, Connection connection) {
        try {
            return data != null ? ServerId.normalize(data.ip) : ServerId.of(connection.getRemoteAddress());
        } catch (IllegalArgumentException e) {
            return String.valueOf(connection.getRemoteAddress());
        }
    }

    private static boolean isLocal(Connection connection) {
        return LocalPeer.isLocal(channelOf(connection).remoteAddress());
    }

    private static Channel channelOf(Connection connection) {
        return ((ConnectionAccessor) (Object) connection).cryptpacket$channel();
    }

    private static byte[] read(FriendlyByteBuf buf) {
        byte[] payload = new byte[buf.readableBytes()];
        buf.readBytes(payload);
        return payload;
    }

    private static FriendlyByteBuf wrap(byte[] payload) {
        return new FriendlyByteBuf(Unpooled.wrappedBuffer(payload));
    }

    private static void installHarness() {
        try {
            Class.forName("io.github.siiart.cryptpacket.fabric.harness.AutoConnect").getMethod("install").invoke(null);
        } catch (ReflectiveOperationException e) {
            LOG.warn("test harness unavailable", e);
        }
    }
}
