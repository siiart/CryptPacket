package io.github.siiart.cryptpacket.core.suite;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import io.github.siiart.cryptpacket.core.HandshakeException;
import io.github.siiart.cryptpacket.core.HandshakeException.Reason;
import io.github.siiart.cryptpacket.core.noise.NoiseNx;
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
    void aesGcmSuiteCompletesAHandshakeAndProtectsRecords() throws HandshakeException {
        NoiseNxSuite aes = NoiseNxSuite.aesGcm();
        StaticKey identity = aes.generateIdentity();
        HandshakeSuite.ClientSession client = aes.newClient(PROLOGUE);
        HandshakeSuite.ServerSession server = aes.newServer(PROLOGUE, identity);

        client.receive(server.respond(client.firstMessage()));

        assertEquals(NoiseNxSuite.AES_GCM_ID, aes.id());
        assertArrayEquals(identity.publicKey(), client.serverPublicKey());
        byte[] record = client.transport().seal(new byte[] {1, 2, 3});
        assertArrayEquals(new byte[] {1, 2, 3}, server.transport().open(record));
    }

    @Test
    void theTwoCipherSuitesDoNotInteroperate() throws HandshakeException {
        StaticKey identity = suite.generateIdentity();
        byte[] first = NoiseNxSuite.aesGcm().newClient(PROLOGUE).firstMessage();
        HandshakeSuite.ServerSession server = suite.newServer(PROLOGUE, identity);
        HandshakeSuite.ClientSession client = NoiseNxSuite.aesGcm().newClient(PROLOGUE);
        byte[] reply = server.respond(first);

        assertThrows(HandshakeException.class, () -> client.receive(reply));
    }

    @Test
    void serverAcceptsEmptyFirstMessage() throws HandshakeException {
        byte[] first = NoiseNx.initiator(PROLOGUE).writeMessage(new byte[0]);
        HandshakeSuite.ServerSession server = suite.newServer(PROLOGUE, suite.generateIdentity());

        assertNotNull(server.respond(first));
    }
}