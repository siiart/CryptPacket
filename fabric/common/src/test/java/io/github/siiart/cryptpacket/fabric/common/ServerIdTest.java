package io.github.siiart.cryptpacket.fabric.common;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.SocketAddress;
import org.junit.jupiter.api.Test;

class ServerIdTest {

    @Test
    void lowercasesAndAddsTheDefaultPort() {
        assertEquals("example.com:25565", ServerId.normalize("Example.COM"));
    }

    @Test
    void keepsAnExplicitPort() {
        assertEquals("example.com:25566", ServerId.normalize("example.com:25566"));
    }

    @Test
    void stripsATrailingDotAndWhitespace() {
        assertEquals("example.com:25565", ServerId.normalize("  example.com.  "));
    }

    @Test
    void handlesBracketedIpv6() {
        assertEquals("[::1]:25565", ServerId.normalize("[::1]"));
        assertEquals("[::1]:1234", ServerId.normalize("[::1]:1234"));
    }

    @Test
    void treatsABareIpv6AddressAsAHostWithTheDefaultPort() {
        assertEquals("[::1]:25565", ServerId.normalize("::1"));
    }

    @Test
    void anIpv6AddressHasOneIdWithOrWithoutBrackets() {
        assertEquals(ServerId.normalize("[2001:db8::1]"), ServerId.normalize("2001:DB8::1"));
        assertEquals(ServerId.normalize("[2001:db8::1]:25565"), ServerId.of("2001:db8::1", 25565));
    }

    @Test
    void sameServerSameId() {
        assertEquals(ServerId.normalize("localhost:25565"), ServerId.normalize("LOCALHOST"));
    }

    @Test
    void anAddressWithoutAServerListEntryUsesTheNameItWasOpenedWith() throws Exception {
        InetAddress resolved = InetAddress.getByAddress("Play.Example.com", new byte[] {10, 0, 0, 1});
        assertEquals("play.example.com:25566", ServerId.of(new InetSocketAddress(resolved, 25566)));
        assertEquals("play.example.com:25565",
                ServerId.of(InetSocketAddress.createUnresolved("play.example.com", 25565)));
        assertEquals("10.0.0.1:25565", ServerId.of(new InetSocketAddress(
                InetAddress.getByAddress(new byte[] {10, 0, 0, 1}), 25565)));
        assertEquals(ServerId.normalize("play.example.com"),
                ServerId.of(new InetSocketAddress(resolved, 25565)));
    }

    @Test
    void anIpv6LiteralKeepsItsBrackets() throws Exception {
        String id = ServerId.of(new InetSocketAddress(InetAddress.getByName("::1"), 25565));
        assertTrue(id.startsWith("[") && id.endsWith("]:25565"), id);
    }

    @Test
    void aNonInternetAddressHasNoIdentity() {
        assertThrows(IllegalArgumentException.class, () -> ServerId.of(new SocketAddress() { }));
        assertThrows(IllegalArgumentException.class, () -> ServerId.of(null));
    }

    @Test
    void aHostAndPortGetTheSameIdAsTheTypedAddress() {
        assertEquals(ServerId.normalize("play.example.com:25566"), ServerId.of("Play.Example.com.", 25566));
        assertEquals("[::1]:25566", ServerId.of("::1", 25566));
        assertEquals("[::1]:25566", ServerId.of("[::1]", 25566));
    }

    @Test
    void rejectsInvalidInput() {
        assertThrows(IllegalArgumentException.class, () -> ServerId.normalize(""));
        assertThrows(IllegalArgumentException.class, () -> ServerId.normalize("host:abc"));
        assertThrows(IllegalArgumentException.class, () -> ServerId.normalize("host:70000"));
        assertThrows(IllegalArgumentException.class, () -> ServerId.normalize(":25565"));
    }
}
