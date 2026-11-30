package dev.cryptpacket.fabric.common;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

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
        assertEquals("::1:25565", ServerId.normalize("::1"));
    }

    @Test
    void sameServerSameId() {
        assertEquals(ServerId.normalize("localhost:25565"), ServerId.normalize("LOCALHOST"));
    }

    @Test
    void rejectsInvalidInput() {
        assertThrows(IllegalArgumentException.class, () -> ServerId.normalize(""));
        assertThrows(IllegalArgumentException.class, () -> ServerId.normalize("host:abc"));
        assertThrows(IllegalArgumentException.class, () -> ServerId.normalize("host:70000"));
        assertThrows(IllegalArgumentException.class, () -> ServerId.normalize(":25565"));
    }
}
