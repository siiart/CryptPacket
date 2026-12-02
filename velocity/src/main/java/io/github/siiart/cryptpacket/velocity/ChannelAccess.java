package io.github.siiart.cryptpacket.velocity;

import com.velocitypowered.api.proxy.LoginPhaseConnection;
import io.github.siiart.cryptpacket.server.ChannelUnavailableException;
import io.netty.channel.Channel;
import java.lang.reflect.Method;

/** The only place that reaches into Velocity internals to obtain a connection's channel. */
final class ChannelAccess {

    private ChannelAccess() {
    }

    static Channel channelOf(LoginPhaseConnection login) throws ChannelUnavailableException {
        try {
            Method delegated = login.getClass().getDeclaredMethod("delegatedConnection");
            delegated.setAccessible(true);
            Object connection = delegated.invoke(login);
            return (Channel) connection.getClass().getMethod("getChannel").invoke(connection);
        } catch (ReflectiveOperationException | RuntimeException e) {
            throw new ChannelUnavailableException("Velocity internals changed", e);
        }
    }
}
