package dev.cryptpacket.velocity;

import com.velocitypowered.api.proxy.LoginPhaseConnection;
import com.velocitypowered.api.proxy.messages.MinecraftChannelIdentifier;
import io.netty.channel.Channel;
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
    public void close() {
        try {
            channel().close();
        } catch (ChannelUnavailableException e) {
            throw new IllegalStateException("cannot close the connection", e);
        }
    }
}
