package io.github.siiart.cryptpacket.fabric.common;

import io.netty.channel.Channel;
import io.netty.util.AttributeKey;

/**
 * Whether CryptPacket was turned off when a connection was opened. It is decided once, so changing the setting while
 * playing does not affect the connection that already exists.
 */
public final class ConnectionSwitch {

    private static final AttributeKey<Boolean> OFF = AttributeKey.valueOf("cryptpacket.off");

    private ConnectionSwitch() {
    }

    public static void decide(Channel channel, boolean enabled) {
        channel.attr(OFF).set(!enabled);
    }

    public static boolean isOff(Channel channel) {
        return Boolean.TRUE.equals(channel.attr(OFF).get());
    }
}
