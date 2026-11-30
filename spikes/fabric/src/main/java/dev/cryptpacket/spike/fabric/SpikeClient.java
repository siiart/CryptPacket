package dev.cryptpacket.spike.fabric;

import dev.cryptpacket.core.HandshakeException;
import dev.cryptpacket.core.negotiation.ClientNegotiator;
import dev.cryptpacket.core.negotiation.ClientPolicy;
import dev.cryptpacket.core.netty.RecordLayer;
import dev.cryptpacket.core.record.RecordCipher;
import dev.cryptpacket.core.suite.SuiteRegistry;
import dev.cryptpacket.core.trust.InMemoryTrustStore;
import io.netty.buffer.Unpooled;
import io.netty.channel.Channel;
import java.lang.reflect.Field;
import java.util.Collections;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.concurrent.CompletableFuture;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientConfigurationConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientLoginConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientLoginNetworking;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.ConnectScreen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.multiplayer.ClientHandshakePacketListenerImpl;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.multiplayer.resolver.ServerAddress;
import net.minecraft.network.Connection;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public final class SpikeClient implements ClientModInitializer {

    private static final Logger LOG = LoggerFactory.getLogger("cryptpacket-spike");
    private static final Identifier HELLO = Identifier.fromNamespaceAndPath("cryptpacket", "hello");
    private static final Identifier HANDSHAKE = Identifier.fromNamespaceAndPath("cryptpacket", "handshake");

    private final InMemoryTrustStore trust = new InMemoryTrustStore();
    private final Map<ClientHandshakePacketListenerImpl, ClientNegotiator> negotiators =
            Collections.synchronizedMap(new WeakHashMap<>());
    private boolean connectStarted;
    private int ticks;
    private int joinedTicks = -1;

    @Override
    public void onInitializeClient() {
        String pin = System.getProperty("cryptpacket.pin", "");
        if (!pin.isEmpty()) {
            trust.pinIfAbsent(pin, dev.cryptpacket.core.suite.NoiseNxSuite.DEFAULT_ID, "SHA256:bogus");
        }
        if (Boolean.getBoolean("cryptpacket.disabled")) {
            LOG.info("CRYPTPACKET_RESULT disabled");
            registerPlayEvents();
            return;
        }
        ClientLoginConnectionEvents.INIT.register((handler, client) ->
                negotiators.put(handler, new ClientNegotiator(SuiteRegistry.defaults(), ClientPolicy.defaults(),
                        trust, serverId(ClientHandshakePacketListenerImpl.class, handler))));
        ClientLoginNetworking.registerGlobalReceiver(HELLO, this::onHello);
        ClientLoginNetworking.registerGlobalReceiver(HANDSHAKE, this::onHandshake);

        ClientConfigurationConnectionEvents.INIT.register((handler, client) -> {
            try {
                Connection connection = (Connection) field(handler.getClass().getSuperclass(), "connection")
                        .get(handler);
                Channel channel = channelOf(connection);
                boolean upgraded = channel.pipeline().get(RecordLayer.DECODER_NAME) != null;
                String serverId = serverId(net.minecraft.client.multiplayer.ClientCommonPacketListenerImpl.class, handler);
                LOG.info("CRYPTPACKET_RESULT login_finished record_layer={} expects_secure={}", upgraded,
                        trust.expectsSecure(serverId));
                if (!upgraded && trust.expectsSecure(serverId)) {
                    LOG.warn("CRYPTPACKET_RESULT downgrade_refused");
                    connection.disconnect(Component.literal("CryptPacket: server no longer offers encryption"));
                }
            } catch (ReflectiveOperationException e) {
                LOG.error("CRYPTPACKET_RESULT inspect_failed", e);
            }
        });
        ClientConfigurationConnectionEvents.DISCONNECT.register((handler, client) ->
                LOG.info("CRYPTPACKET_RESULT configuration_disconnected"));
        ClientLoginConnectionEvents.DISCONNECT.register((handler, client) ->
                LOG.info("CRYPTPACKET_RESULT login_disconnected"));

        registerPlayEvents();
    }

    private void registerPlayEvents() {
        ClientPlayConnectionEvents.JOIN.register((handler, sender, client) -> {
            LOG.info("CRYPTPACKET_RESULT play_joined");
            joinedTicks = ticks;
        });
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) ->
                LOG.info("CRYPTPACKET_RESULT play_disconnected"));
        ClientTickEvents.END_CLIENT_TICK.register(this::onTick);
    }

    private CompletableFuture<FriendlyByteBuf> onHello(Minecraft client, ClientHandshakePacketListenerImpl handler,
            FriendlyByteBuf buf, java.util.function.Consumer<io.netty.channel.ChannelFutureListener> listeners) {
        try {
            ClientNegotiator negotiator = negotiators.get(handler);
            byte[] reply = negotiator.onHello(read(buf));
            LOG.info("CRYPTPACKET_RESULT hello_handled thread={}", Thread.currentThread().getName());
            return CompletableFuture.completedFuture(wrap(reply));
        } catch (HandshakeException e) {
            return abort(handler, e);
        }
    }

    private CompletableFuture<FriendlyByteBuf> onHandshake(Minecraft client,
            ClientHandshakePacketListenerImpl handler, FriendlyByteBuf buf,
            java.util.function.Consumer<io.netty.channel.ChannelFutureListener> listeners) {
        try {
            ClientNegotiator negotiator = negotiators.get(handler);
            byte[] reply = negotiator.onServerHandshake(read(buf));
            Channel channel = channelOf((Connection) field(ClientHandshakePacketListenerImpl.class, "connection")
                    .get(handler));
            RecordLayer.requireNoPendingInput(channel.pipeline());
            RecordCipher cipher = negotiator.transport();
            RecordLayer.installDecoder(channel.pipeline(), cipher);
            RecordLayer.installEncoderAfterNextWrite(channel.pipeline(), cipher);
            channel.pipeline().addFirst("spy-wire", new WireSpy());
            channel.pipeline().addAfter(RecordLayer.DECODER_NAME, "spy-exc", new ExceptionSpy());
            LOG.info("CRYPTPACKET_RESULT record_layer_installed in_event_loop={} pipeline={}",
                    channel.eventLoop().inEventLoop(), channel.pipeline().names());
            return CompletableFuture.completedFuture(wrap(reply));
        } catch (HandshakeException e) {
            return abort(handler, e);
        } catch (ReflectiveOperationException e) {
            LOG.error("CRYPTPACKET_RESULT install_failed", e);
            return CompletableFuture.completedFuture(null);
        }
    }

    private CompletableFuture<FriendlyByteBuf> abort(ClientHandshakePacketListenerImpl handler,
            HandshakeException e) {
        LOG.warn("CRYPTPACKET_RESULT handshake_failed reason={} message={}", e.reason(), e.getMessage());
        try {
            ((Connection) field(ClientHandshakePacketListenerImpl.class, "connection").get(handler))
                    .disconnect(Component.literal("CryptPacket: " + e.getMessage()));
        } catch (ReflectiveOperationException ex) {
            LOG.error("could not disconnect", ex);
        }
        return CompletableFuture.completedFuture(null);
    }

    private void onTick(Minecraft client) {
        ticks++;
        String target = System.getProperty("cryptpacket.autoconnect", "");
        if (!connectStarted && !target.isEmpty() && ticks > 100 && client.level == null
                && client.gui.screen() != null) {
            connectStarted = true;
            LOG.info("CRYPTPACKET_RESULT connecting target={}", target);
            ConnectScreen.startConnecting(new TitleScreen(), client, ServerAddress.parseString(target),
                    new ServerData("spike", target, ServerData.Type.OTHER), false, null);
        }
        if (joinedTicks >= 0 && ticks - joinedTicks > 200) {
            LOG.info("CRYPTPACKET_RESULT stopping");
            joinedTicks = -1;
            client.stop();
        }
        if (connectStarted && client.level == null && ticks > 400
                && !(client.gui.screen() instanceof ConnectScreen)) {
            LOG.info("CRYPTPACKET_RESULT stopping_without_join");
            connectStarted = false;
            client.stop();
        }
    }

    private static String serverId(Class<?> declaring, Object listener) {
        try {
            ServerData server = (ServerData) field(declaring, "serverData").get(listener);
            return server != null ? server.ip : "unknown";
        } catch (ReflectiveOperationException e) {
            return "unknown";
        }
    }

    private static byte[] read(FriendlyByteBuf buf) {
        byte[] payload = new byte[buf.readableBytes()];
        buf.readBytes(payload);
        return payload;
    }

    private static FriendlyByteBuf wrap(byte[] payload) {
        return new FriendlyByteBuf(Unpooled.wrappedBuffer(payload));
    }

    private static Channel channelOf(Connection connection) throws ReflectiveOperationException {
        return (Channel) field(Connection.class, "channel").get(connection);
    }

    private static Field field(Class<?> type, String name) throws NoSuchFieldException {
        Field field = type.getDeclaredField(name);
        field.setAccessible(true);
        return field;
    }

    private static final class WireSpy extends io.netty.channel.ChannelDuplexHandler {
        @Override
        public void channelRead(io.netty.channel.ChannelHandlerContext ctx, Object msg) throws Exception {
            if (msg instanceof io.netty.buffer.ByteBuf b) {
                LOG.info("WIRE in {} bytes", b.readableBytes());
            }
            super.channelRead(ctx, msg);
        }

        @Override
        public void write(io.netty.channel.ChannelHandlerContext ctx, Object msg,
                io.netty.channel.ChannelPromise promise) throws Exception {
            if (msg instanceof io.netty.buffer.ByteBuf b) {
                LOG.info("WIRE out {} bytes", b.readableBytes());
            }
            super.write(ctx, msg, promise);
        }

        @Override
        public void channelInactive(io.netty.channel.ChannelHandlerContext ctx) throws Exception {
            LOG.info("WIRE inactive");
            super.channelInactive(ctx);
        }
    }

    private static final class ExceptionSpy extends io.netty.channel.ChannelInboundHandlerAdapter {
        @Override
        public void channelRead(io.netty.channel.ChannelHandlerContext ctx, Object msg) throws Exception {
            if (msg instanceof io.netty.buffer.ByteBuf b) {
                LOG.info("WIRE decrypted {} bytes", b.readableBytes());
            }
            super.channelRead(ctx, msg);
        }

        @Override
        public void exceptionCaught(io.netty.channel.ChannelHandlerContext ctx, Throwable cause) throws Exception {
            LOG.warn("WIRE exception", cause);
            super.exceptionCaught(ctx, cause);
        }
    }
}
