package dev.cryptpacket.velocity;

import com.velocitypowered.api.proxy.LoginPhaseConnection;
import com.velocitypowered.api.proxy.messages.MinecraftChannelIdentifier;
import dev.cryptpacket.server.ChannelUnavailableException;
import dev.cryptpacket.server.LoginDisconnect;
import dev.cryptpacket.server.LoginTransport;
import io.netty.channel.Channel;
import io.netty.channel.ChannelFutureListener;
import java.util.function.Consumer;

final class VelocityLoginTransport implements LoginTransport {

    private final LoginPhaseConnection login;

    VelocityLoginTransport(LoginPhaseConnection login) {
        this.login = login;
    }

    @Override
    public void query(String channel, byte[] payload, Consumer<byte[]> response) {
        login.sendLoginPluginMessage(MinecraftChannelIdentifier.from(channel), payload, response::accept);
    }

    @Override
    public Channel channel() throws ChannelUnavailableException {
        return ChannelAccess.channelOf(login);
    }

    @Override
    public void disconnect(String reason) {
        Channel channel;
        try {
            channel = channel();
        } catch (ChannelUnavailableException e) {
            throw new IllegalStateException("cannot close the connection", e);
        }
        try {
            channel.writeAndFlush(LoginDisconnect.encode(reason)).addListener(ChannelFutureListener.CLOSE);
        } catch (RuntimeException e) {
            channel.close();
            throw e;
        }
    }
}
