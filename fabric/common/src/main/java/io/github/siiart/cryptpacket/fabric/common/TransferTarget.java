package io.github.siiart.cryptpacket.fabric.common;

import io.netty.channel.Channel;
import io.netty.util.AttributeKey;
import java.util.Optional;

/**
 * Where a server transfer leads. The game keeps using the server-list entry of the server that sent the player on, so
 * the identity of a transferred connection has to be taken from the address the transfer named.
 */
public final class TransferTarget {

    private static final AttributeKey<String> ID = AttributeKey.valueOf("cryptpacket.transfer_target");

    private volatile String pending;

    /** A connection is about to be opened; {@code transferred} when a server sent the player there. */
    public void connecting(String host, int port, boolean transferred) {
        pending = transferred ? idOf(host, port) : null;
    }

    /** The login of the connection announced last starts on {@code channel}. */
    public void begin(Channel channel) {
        String target = pending;
        pending = null;
        if (target != null) {
            channel.attr(ID).set(target);
        }
    }

    /** The server id of a transferred connection; empty when the server-list entry applies. */
    public static Optional<String> of(Channel channel) {
        return Optional.ofNullable(channel.attr(ID).get());
    }

    /** The announced connection never logged in; a later one, such as a local world, must not inherit its target. */
    public void forget() {
        pending = null;
    }

    private static String idOf(String host, int port) {
        try {
            return ServerId.of(host, port);
        } catch (IllegalArgumentException e) {
            // Still not the sender's identity, which is what falling back to the server-list entry would use.
            return host + ":" + port;
        }
    }
}
