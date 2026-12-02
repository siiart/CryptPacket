package io.github.siiart.cryptpacket.server;

import io.netty.channel.Channel;
import java.util.function.Consumer;

/** What {@link LoginNegotiation} needs from the proxy: login plugin queries, the channel, and close. */
public interface LoginTransport {

    String HELLO = "cryptpacket:hello";
    String HANDSHAKE = "cryptpacket:handshake";

    /** Sends a login query; the callback receives the response payload, or null if the client did not understand it. */
    void query(String channel, byte[] payload, Consumer<byte[]> response);

    Channel channel() throws ChannelUnavailableException;

    /** Shows {@code reason} to the player where possible and closes the connection; it is closed regardless. */
    void disconnect(String reason);
}
