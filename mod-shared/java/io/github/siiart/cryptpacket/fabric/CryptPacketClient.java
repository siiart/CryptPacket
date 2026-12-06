package io.github.siiart.cryptpacket.fabric;

import io.github.siiart.cryptpacket.core.HandshakeException;
import io.github.siiart.cryptpacket.fabric.common.ClientLoginFlow;
import io.github.siiart.cryptpacket.fabric.common.ClientRuntime;
import io.github.siiart.cryptpacket.fabric.common.ConnectionSwitch;
import io.github.siiart.cryptpacket.fabric.common.DowngradeGuard;
import io.github.siiart.cryptpacket.fabric.common.LocalPeer;
import io.github.siiart.cryptpacket.fabric.common.ServerId;
import io.github.siiart.cryptpacket.fabric.common.TransferTarget;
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
import net.minecraft.client.multiplayer.ClientConfigurationPacketListenerImpl;
import net.minecraft.client.multiplayer.ClientHandshakePacketListenerImpl;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.network.Connection;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The client side of the login, shared by every mod loader: a loader only calls the methods below at the right
 * moments (see {@code CryptPacketFabricClient}).
 */
public final class CryptPacketClient {

    private static final Logger LOG = LoggerFactory.getLogger("cryptpacket");
    private static final Map<ClientHandshakePacketListenerImpl, ClientLoginFlow> FLOWS =
            Collections.synchronizedMap(new WeakHashMap<>());
    private static volatile ClientRuntime runtime;

    public static ClientRuntime runtime() {
        return runtime;
    }

    private CryptPacketClient() {
    }

    /** Opens the client state under the loader's config directory; called once at startup. */
    public static void open(Path configDirectory) {
        runtime = ClientRuntime.open(configDirectory);
        runtime.blockedReason().ifPresent(reason -> LOG.error("event=blocked reason={}", reason));
    }

    /** A login begins: called when the handshake listener of a connection is created. */
    public static void loginInit(ClientHandshakePacketListenerImpl handler) {
        Channel channel = awaitChannel(((HandshakeListenerAccessor) (Object) handler).cryptpacket$connection());
        ConnectionSwitch.decide(channel, runtime.config().enabled());
        runtime.transfers().begin(channel);
        runtime.plaintext().begin(serverId(handler), channel);
        runtime.approvals().begin();
        if (!ConnectionSwitch.isOff(channel)) {
            FLOWS.put(handler, runtime.newFlow(serverId(handler)));
        }
    }

    /** The connection reached the configuration phase: called when its listener is created. */
    public static void configurationInit(ClientConfigurationPacketListenerImpl handler) {
        refuseAtConfiguration(handler);
    }

    /** Called before the vanilla encryption response; true means the connection was refused. */
    public static boolean refuseDowngrade(ClientHandshakePacketListenerImpl handler) {
        HandshakeListenerAccessor access = (HandshakeListenerAccessor) (Object) handler;
        return refuseIfNeeded(access.cryptpacket$connection(), access.cryptpacket$serverData());
    }

    // The configuration listener extends ClientCommonPacketListenerImpl, which carries the accessor.
    private static void refuseAtConfiguration(ClientConfigurationPacketListenerImpl handler) {
        CommonListenerAccessor access = (CommonListenerAccessor) (Object) handler;
        if (!refuseIfNeeded(access.cryptpacket$connection(), access.cryptpacket$serverData())) {
            rememberPlaintextJoin(access.cryptpacket$connection(), access.cryptpacket$serverData());
            // The login succeeded, so the disconnect screen of an earlier attempt is gone for good.
            ApprovalScreens.release();
        }
    }

    // Reaching the configuration phase means the login succeeded.
    private static void rememberPlaintextJoin(Connection connection, ServerData server) {
        if (ConnectionSwitch.isOff(channelOf(connection)) || runtime.blockedReason().isPresent()) {
            return;
        }
        String serverId = idOf(server, connection);
        try {
            if (runtime.guard().joined(serverId, channelOf(connection))) {
                LOG.warn("event=plaintext_remembered server={}", serverId);
            }
        } catch (RuntimeException e) {
            LOG.warn("event=plaintext_choice_not_saved server={}", serverId, e);
        }
    }

    // A server that speaks CryptPacket again gets its downgrade protection back.
    private static void forgetPlaintextChoice(String serverId) {
        try {
            if (runtime.guard().encryptionOffered(serverId)) {
                LOG.info("event=plaintext_forgotten server={}", serverId);
            }
        } catch (RuntimeException e) {
            LOG.warn("event=plaintext_choice_not_saved server={}", serverId, e);
        }
    }

    private static boolean refuseIfNeeded(Connection connection, ServerData server) {
        if (ConnectionSwitch.isOff(channelOf(connection))) {
            return false;
        }
        String serverId = idOf(server, connection);
        Optional<DowngradeGuard.Refusal> refusal;
        if (runtime.blockedReason().isPresent()) {
            // Unreadable trust data cannot be checked, but nobody sits between this machine and itself.
            refusal = isLocal(connection) ? Optional.empty()
                    : runtime.blockedReason().map(reason -> new DowngradeGuard.Refusal(reason, false));
        } else {
            refusal = runtime.guard().refusal(serverId, channelOf(connection));
        }
        refusal.ifPresent(refused -> {
            LOG.warn("event=downgrade_refused server={} reason={}", serverId, refused.message());
            if (refused.mayBeAllowed()) {
                PlaintextScreens.offer(runtime, serverId, entryFor(connection, server));
            }
            connection.disconnect(Component.literal("CryptPacket: " + refused.message()));
        });
        return refusal.isPresent();
    }

    /** Answers the {@code cryptpacket:hello} login query; a null buffer means nothing to answer. */
    public static CompletableFuture<FriendlyByteBuf> onHello(ClientHandshakePacketListenerImpl handler,
            FriendlyByteBuf buf) {
        Connection connection = ((HandshakeListenerAccessor) (Object) handler).cryptpacket$connection();
        ClientLoginFlow flow = FLOWS.get(handler);
        if (ConnectionSwitch.isOff(channelOf(connection))) {
            return CompletableFuture.completedFuture(null);
        }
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
        forgetPlaintextChoice(serverId(handler));
        try {
            byte[] reply = flow.onHello(read(buf));
            if (reply == null) {
                LOG.warn("event=unencrypted_fallback reason=nothing_in_common_with_server server={}",
                        serverId(handler));
            }
            return CompletableFuture.completedFuture(reply == null ? null : wrap(reply));
        } catch (HandshakeException e) {
            return fail(connection, e, entryFor(connection, serverDataOf(handler)));
        }
    }

    /** Answers the {@code cryptpacket:handshake} login query. */
    public static CompletableFuture<FriendlyByteBuf> onHandshake(ClientHandshakePacketListenerImpl handler,
            FriendlyByteBuf buf) {
        Connection connection = ((HandshakeListenerAccessor) (Object) handler).cryptpacket$connection();
        ClientLoginFlow flow = FLOWS.get(handler);
        if (flow == null) {
            return refuse(connection, "no login state");
        }
        try {
            return CompletableFuture.completedFuture(wrap(flow.onHandshake(read(buf), channelOf(connection))));
        } catch (HandshakeException e) {
            return fail(connection, e, entryFor(connection, serverDataOf(handler)));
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
        // The cause of an internal error may name local paths, which belong in the log and not on the screen.
        return e.reason() == HandshakeException.Reason.INTERNAL
                ? "internal error - see the game log"
                : e.getMessage();
    }

    private static String serverId(ClientHandshakePacketListenerImpl handler) {
        HandshakeListenerAccessor access = (HandshakeListenerAccessor) (Object) handler;
        return idOf(access.cryptpacket$serverData(), access.cryptpacket$connection());
    }

    private static String idOf(ServerData data, Connection connection) {
        Optional<String> transferred = TransferTarget.of(channelOf(connection));
        if (transferred.isPresent()) {
            return transferred.get();
        }
        try {
            return data != null ? ServerId.normalize(data.ip) : ServerId.of(connection.getRemoteAddress());
        } catch (IllegalArgumentException e) {
            return String.valueOf(connection.getRemoteAddress());
        }
    }

    // After a transfer the server-list entry leads to the sender, so there is nothing to reconnect with.
    private static ServerData entryFor(Connection connection, ServerData server) {
        return TransferTarget.of(channelOf(connection)).isPresent() ? null : server;
    }

    private static boolean isLocal(Connection connection) {
        return LocalPeer.isLocal(channelOf(connection).remoteAddress());
    }

    // The game stores the channel when the event loop reports the connection as active, which can be a moment after
    // the thread that connects has been released (observed: a reconnect right after approving a key).
    private static Channel awaitChannel(Connection connection) {
        long deadline = System.nanoTime() + 5_000_000_000L;
        Channel channel = channelOf(connection);
        while (channel == null && System.nanoTime() < deadline) {
            try {
                Thread.sleep(1);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                break;
            }
            channel = channelOf(connection);
        }
        if (channel == null) {
            throw new IllegalStateException("the connection has no channel");
        }
        return channel;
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
}
