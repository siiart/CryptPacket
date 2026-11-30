package dev.cryptpacket.core.suite;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import dev.cryptpacket.core.HandshakeException;
import dev.cryptpacket.core.HandshakeException.Reason;
import dev.cryptpacket.core.noise.NoiseNx;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;

class NoiseNxSuiteTest {

    private static final byte[] PROLOGUE = "test".getBytes(StandardCharsets.US_ASCII);

    private final NoiseNxSuite suite = new NoiseNxSuite();

    @Test
    void serverRejectsPayloadInFirstMessage() {
        byte[] first = NoiseNx.initiator(PROLOGUE).writeMessage(new byte[] {1});
        HandshakeSuite.ServerSession server = suite.newServer(PROLOGUE, suite.generateIdentity());

        HandshakeException e = assertThrows(HandshakeException.class, () -> server.respond(first));
        assertEquals(Reason.BAD_MESSAGE, e.reason());
    }

    @Test
    void serverAcceptsEmptyFirstMessage() throws HandshakeException {
        byte[] first = NoiseNx.initiator(PROLOGUE).writeMessage(new byte[0]);
        HandshakeSuite.ServerSession server = suite.newServer(PROLOGUE, suite.generateIdentity());

        assertNotNull(server.respond(first));
    }
}