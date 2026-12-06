package io.github.siiart.cryptpacket.core.suite;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.siiart.cryptpacket.core.HandshakeException;
import io.github.siiart.cryptpacket.core.HandshakeException.Reason;
import io.github.siiart.cryptpacket.core.identity.IdentityAlgorithm;
import io.github.siiart.cryptpacket.core.identity.IdentityKeys;
import io.github.siiart.cryptpacket.core.noise.NoiseNx;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;

class NoiseNxSuiteTest {

    private static final byte[] PROLOGUE = "test".getBytes(StandardCharsets.US_ASCII);

    private final NoiseNxSuite suite = new NoiseNxSuite();

    @Test
    void serverRejectsPayloadInFirstMessage() {
        byte[] first = NoiseNx.initiator(PROLOGUE).writeMessage(new byte[] {1});
        HandshakeSuite.ServerSession server = suite.newServer(PROLOGUE, IdentityKeys.generate(IdentityAlgorithm.DEFAULT));

        HandshakeException e = assertThrows(HandshakeException.class, () -> server.respond(first));
        assertEquals(Reason.BAD_MESSAGE, e.reason());
    }

    @Test
    void aesGcmSuiteCompletesAHandshakeAndProtectsRecords() throws HandshakeException {
        NoiseNxSuite aes = NoiseNxSuite.aesGcm();
        StaticKey identity = IdentityKeys.generate(IdentityAlgorithm.DEFAULT);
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
        StaticKey identity = IdentityKeys.generate(IdentityAlgorithm.DEFAULT);
        byte[] first = NoiseNxSuite.aesGcm().newClient(PROLOGUE).firstMessage();
        HandshakeSuite.ServerSession server = suite.newServer(PROLOGUE, identity);
        HandshakeSuite.ClientSession client = NoiseNxSuite.aesGcm().newClient(PROLOGUE);
        byte[] reply = server.respond(first);

        assertThrows(HandshakeException.class, () -> client.receive(reply));
    }

    @Test
    void serverAcceptsEmptyFirstMessage() throws HandshakeException {
        byte[] first = NoiseNx.initiator(PROLOGUE).writeMessage(new byte[0]);
        HandshakeSuite.ServerSession server = suite.newServer(PROLOGUE, IdentityKeys.generate(IdentityAlgorithm.DEFAULT));

        assertNotNull(server.respond(first));
    }

    @Test
    void everyKindOfIdentityCompletesAHandshakeInEverySuite() throws HandshakeException {
        for (NoiseNxSuite each : new NoiseNxSuite[] {new NoiseNxSuite(), NoiseNxSuite.aesGcm(), NoiseNxSuite.hybrid(),
                NoiseNxSuite.hybrid1024AesGcm()}) {
            for (String algorithms : new String[] {"ml-dsa-65", "ed25519", "ml-dsa-65+ed25519"}) {
                StaticKey identity = IdentityKeys.generate(IdentityAlgorithm.parse(algorithms));
                HandshakeSuite.ClientSession client = each.newClient(PROLOGUE);
                HandshakeSuite.ServerSession server = each.newServer(PROLOGUE, identity);

                client.receive(server.respond(client.firstMessage()));

                assertArrayEquals(identity.publicKey(), client.serverPublicKey(), each.id() + " " + algorithms);
                assertArrayEquals(new byte[] {7}, server.transport().open(client.transport().seal(new byte[] {7})));
            }
        }
    }

    @Test
    void aMessageChangedOnTheWayIsRejected() throws HandshakeException {
        HandshakeSuite.ClientSession client = suite.newClient(PROLOGUE);
        HandshakeSuite.ServerSession server = suite.newServer(PROLOGUE, IdentityKeys.generate(IdentityAlgorithm.DEFAULT));
        byte[] reply = server.respond(client.firstMessage());
        reply[reply.length / 2] ^= 1;

        assertThrows(HandshakeException.class, () -> client.receive(reply));
    }

    @Test
    void aSignatureFromAnotherHandshakeDoesNotPassForThisOne() {
        // A server that really holds the identity signed some other handshake; an attacker repeats that signature
        // and the identity in a handshake of its own with this client.
        StaticKey victim = IdentityKeys.generate(IdentityAlgorithm.DEFAULT);
        byte[] oldSignatures = IdentityKeys.sign(victim.privateKey(), "another handshake".getBytes(StandardCharsets.US_ASCII));

        HandshakeException e = receiveFromServerSending(withIdentity(victim.publicKey(), oldSignatures));

        assertEquals(Reason.BAD_MESSAGE, e.reason());
        assertTrue(e.getMessage().contains("signature") && e.getMessage().contains("not valid"), e.getMessage());
    }

    @Test
    void anIdentityWithAnAlgorithmTheClientDoesNotKnowIsRejectedWithTheReason() {
        // One key of algorithm id 99, no signatures: what a newer server could send.
        byte[] identity = {1, 99, 0, 0};
        HandshakeException e = receiveFromServerSending(withIdentity(identity, new byte[0]));

        assertEquals(Reason.BAD_MESSAGE, e.reason());
        assertTrue(e.getMessage().contains("unknown identity algorithm (99)"), e.getMessage());
    }

    @Test
    void aTruncatedOrMissingIdentityIsRejectedWithTheReason() {
        assertTrue(receiveFromServerSending(new byte[0]).getMessage().contains("identity missing"));
        // Says it holds 2000 bytes of identity and then stops.
        assertTrue(receiveFromServerSending(new byte[] {0x07, (byte) 0xD0, 1}).getMessage().contains("truncated"));
    }

    private static byte[] withIdentity(byte[] identity, byte[] signatures) {
        byte[] payload = new byte[2 + identity.length + signatures.length];
        payload[0] = (byte) (identity.length >>> 8);
        payload[1] = (byte) identity.length;
        System.arraycopy(identity, 0, payload, 2, identity.length);
        System.arraycopy(signatures, 0, payload, 2 + identity.length, signatures.length);
        return payload;
    }

    /** A client receives a second message that carries {@code payload}, from a peer that is not a real server. */
    private HandshakeException receiveFromServerSending(byte[] payload) {
        try {
            HandshakeSuite.ClientSession client = suite.newClient(PROLOGUE);
            NoiseNx attacker = NoiseNx.responder(PROLOGUE, io.github.siiart.cryptpacket.core.crypto.X25519.generate());
            attacker.readMessage(client.firstMessage());
            byte[] reply = attacker.writeMessage(payload);
            return assertThrows(HandshakeException.class, () -> client.receive(reply));
        } catch (HandshakeException e) {
            throw new AssertionError(e);
        }
    }

    @Test
    void theHandshakeHashBeforeThePayloadIsTheSameOnBothSides() {
        NoiseNx initiator = NoiseNx.initiator(PROLOGUE);
        NoiseNx responder = NoiseNx.responder(PROLOGUE, io.github.siiart.cryptpacket.core.crypto.X25519.generate());
        responder.readMessage(initiator.writeMessage(new byte[0]));
        byte[][] seen = new byte[1][];
        byte[] reply = responder.writeMessage(hash -> {
            seen[0] = hash;
            return new byte[] {1, 2, 3};
        });

        assertArrayEquals(new byte[] {1, 2, 3}, initiator.readMessage(reply));
        assertArrayEquals(seen[0], initiator.hashBeforePayload());
    }
}
