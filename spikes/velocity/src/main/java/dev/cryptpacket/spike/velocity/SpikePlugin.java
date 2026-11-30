package dev.cryptpacket.spike.velocity;

import com.google.inject.Inject;
import com.velocitypowered.api.event.Subscribe;
import com.velocitypowered.api.event.connection.PreLoginEvent;
import com.velocitypowered.api.plugin.Plugin;
import com.velocitypowered.api.plugin.annotation.DataDirectory;
import com.velocitypowered.api.proxy.LoginPhaseConnection;
import com.velocitypowered.api.proxy.messages.MinecraftChannelIdentifier;
import dev.cryptpacket.core.HandshakeException;
import dev.cryptpacket.core.negotiation.ServerNegotiator;
import dev.cryptpacket.core.netty.RecordLayer;
import dev.cryptpacket.core.record.RecordCipher;
import dev.cryptpacket.core.suite.NoiseNxSuite;
import dev.cryptpacket.core.suite.StaticKeyStore;
import dev.cryptpacket.core.suite.SuiteRegistry;
import io.netty.channel.Channel;
import java.lang.reflect.Method;
import java.nio.file.Path;
import java.util.List;
import org.slf4j.Logger;

@Plugin(id = "cryptpacket-spike", name = "CryptPacket Spike", version = "0.0.0")
public final class SpikePlugin {

    private static final MinecraftChannelIdentifier HELLO = MinecraftChannelIdentifier.create("cryptpacket", "hello");
    private static final MinecraftChannelIdentifier HANDSHAKE =
            MinecraftChannelIdentifier.create("cryptpacket", "handshake");

    private final Logger logger;
    private final SuiteRegistry registry = SuiteRegistry.defaults();
    private final StaticKeyStore keys;

    @Inject
    public SpikePlugin(Logger logger, @DataDirectory Path dataDirectory) {
        this.logger = logger;
        this.keys = new StaticKeyStore(dataDirectory.resolve("keys"));
    }

    @Subscribe
    public void onPreLogin(PreLoginEvent event) {
        if (!(event.getConnection() instanceof LoginPhaseConnection login)) {
            return;
        }
        String user = event.getUsername();
        ServerNegotiator negotiator = new ServerNegotiator(registry, List.of(NoiseNxSuite.DEFAULT_ID), keys);
        try {
            login.sendLoginPluginMessage(HELLO, negotiator.hello(), selection -> {
                if (selection == null) {
                    logger.info("[{}] client does not understand {}; continuing as vanilla", user, HELLO.getId());
                    return;
                }
                onSelection(user, login, negotiator, selection);
            });
        } catch (HandshakeException | RuntimeException e) {
            logger.warn("[{}] could not start negotiation", user, e);
        }
    }

    private void onSelection(String user, LoginPhaseConnection login, ServerNegotiator negotiator, byte[] selection) {
        try {
            byte[] reply = negotiator.onSelection(selection);
            login.sendLoginPluginMessage(HANDSHAKE, reply, confirmation -> {
                if (confirmation == null) {
                    logger.warn("[{}] client rejected the handshake", user);
                    close(login);
                    return;
                }
                onConfirmation(user, login, negotiator, confirmation);
            });
        } catch (HandshakeException | RuntimeException e) {
            logger.warn("[{}] negotiation failed: {}", user, e.getMessage());
            close(login);
        }
    }

    private void onConfirmation(String user, LoginPhaseConnection login, ServerNegotiator negotiator,
            byte[] confirmation) {
        try {
            RecordCipher cipher = negotiator.onConfirmation(confirmation);
            Channel channel = channelOf(login);
            int pending = pendingFrameBytes(channel);
            logger.info("[{}] installing record layer, in event loop: {}, pending bytes in frame-decoder: {}", user,
                    channel.eventLoop().inEventLoop(), pending);
            if (pending > 0) {
                logger.warn("[{}] plaintext bytes followed the confirmation; refusing to upgrade", user);
                close(login);
                return;
            }
            RecordLayer.install(channel.pipeline(), cipher);
            logger.info("[{}] pipeline after: {}", user, channel.pipeline().names());
        } catch (HandshakeException | ReflectiveOperationException | RuntimeException e) {
            logger.warn("[{}] could not install the record layer", user, e);
            close(login);
        }
    }

    private void close(LoginPhaseConnection login) {
        try {
            channelOf(login).close();
        } catch (ReflectiveOperationException | RuntimeException e) {
            logger.warn("could not close the connection", e);
        }
    }

    private static int pendingFrameBytes(Channel channel) throws ReflectiveOperationException {
        io.netty.channel.ChannelHandler decoder = channel.pipeline().get("frame-decoder");
        Method internal = io.netty.handler.codec.ByteToMessageDecoder.class.getDeclaredMethod("internalBuffer");
        internal.setAccessible(true);
        return ((io.netty.buffer.ByteBuf) internal.invoke(decoder)).readableBytes();
    }

    private static Channel channelOf(LoginPhaseConnection login) throws ReflectiveOperationException {
        Method delegated = login.getClass().getDeclaredMethod("delegatedConnection");
        delegated.setAccessible(true);
        Object connection = delegated.invoke(login);
        return (Channel) connection.getClass().getMethod("getChannel").invoke(connection);
    }
}
