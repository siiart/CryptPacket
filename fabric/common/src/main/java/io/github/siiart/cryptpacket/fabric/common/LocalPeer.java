package io.github.siiart.cryptpacket.fabric.common;

import io.netty.channel.local.LocalAddress;
import java.net.InetSocketAddress;
import java.net.SocketAddress;

/** Peers that no network attacker sits between: this machine's own integrated server and loopback sockets. */
public final class LocalPeer {

    private LocalPeer() {
    }

    public static boolean isLocal(SocketAddress address) {
        if (address instanceof LocalAddress) {
            return true;
        }
        return address instanceof InetSocketAddress inet && inet.getAddress() != null
                && inet.getAddress().isLoopbackAddress();
    }
}
