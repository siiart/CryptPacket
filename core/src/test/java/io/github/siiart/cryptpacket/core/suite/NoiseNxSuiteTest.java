package io.github.siiart.cryptpacket.core.suite;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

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
        HandshakeSuite.ServerSession server = suite.newServer(PROLOGUE, suite.generateIdentity());
        byte[] reply = server.respond(client.firstMessage());
        reply[reply.length / 2] ^= 1;

        assertThrows(HandshakeException.class, () -> client.receive(reply));
    }

    @Test
    void aSignatureFromAnotherHandshakeDoesNotPassForThisOne() throws HandshakeException {
        // A server that really holds the identity signed some other handshake; an attacker repeats that signature
        // and the identity in a handshake of its own with this client.
        StaticKey victim = suite.generateIdentity();
        byte[] oldSignatures = IdentityKeys.sign(victim.privateKey(), "another handshake".getBytes(StandardCharsets.US_ASCII));
        byte[] publicPart = victim.publicKey();
        byte[] payload = new byte[2 + publicPart.length + oldSignatures.length];
        payload[0] = (byte) (publicPart.length >>> 8);
        payload[1] = (byte) publicPart.length;
        System.arraycopy(publicPart, 0, payload, 2, publicPart.length);
        System.arraycopy(oldSignatures, 0, payload, 2 + publicPart.length, oldSignatures.length);

        HandshakeSuite.ClientSession client = suite.newClient(PROLOGUE);
        NoiseNx attacker = NoiseNx.responder(PROLOGUE, io.github.siiart.cryptpacket.core.crypto.X25519.generate());
        attacker.readMessage(client.firstMessage());
        byte[] reply = attacker.writeMessage(payload);

        assertThrows(HandshakeException.class, () -> client.receive(reply));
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
