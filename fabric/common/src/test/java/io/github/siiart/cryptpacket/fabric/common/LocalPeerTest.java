package io.github.siiart.cryptpacket.fabric.common;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.netty.channel.local.LocalAddress;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.UnknownHostException;
import org.junit.jupiter.api.Test;

class LocalPeerTest {

    private static InetSocketAddress at(String ip) throws UnknownHostException {
        return new InetSocketAddress(InetAddress.getByName(ip), 25565);
    }

    @Test
    void integratedServerAndLoopbackAreLocal() throws UnknownHostException {
        assertTrue(LocalPeer.isLocal(new LocalAddress("integrated")));
        assertTrue(LocalPeer.isLocal(at("127.0.0.1")));
        assertTrue(LocalPeer.isLocal(at("127.5.6.7")));
        assertTrue(LocalPeer.isLocal(at("::1")));
    }

    @Test
    void lanAndPublicAddressesAreNotLocal() throws UnknownHostException {
        assertFalse(LocalPeer.isLocal(at("192.168.1.20")));
        assertFalse(LocalPeer.isLocal(at("10.0.0.5")));
        assertFalse(LocalPeer.isLocal(at("203.0.113.9")));
        assertFalse(LocalPeer.isLocal(at("0.0.0.0")));
    }

    @Test
    void unknownPeersAreNotLocal() {
        assertFalse(LocalPeer.isLocal(null));
        assertFalse(LocalPeer.isLocal(InetSocketAddress.createUnresolved("localhost", 25565)));
    }
}
