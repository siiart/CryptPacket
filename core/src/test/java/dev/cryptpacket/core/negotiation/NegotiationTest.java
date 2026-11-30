package dev.cryptpacket.core.negotiation;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.cryptpacket.core.HandshakeException;
import dev.cryptpacket.core.HandshakeException.Reason;
import dev.cryptpacket.core.record.RecordCipher;
import dev.cryptpacket.core.suite.HandshakeSuite;
import dev.cryptpacket.core.suite.NoiseNxSuite;
import dev.cryptpacket.core.suite.StaticKey;
import dev.cryptpacket.core.suite.SuiteRegistry;
import dev.cryptpacket.core.trust.InMemoryTrustStore;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.function.UnaryOperator;
import org.junit.jupiter.api.Test;

class NegotiationTest {

    private static final String SUITE_A = NoiseNxSuite.DEFAULT_ID;
    private static final String SUITE_B = "noise-nx-test-b";
    private static final String SERVER_ID = "play.example.com:25565";

    private final SuiteRegistry registry = SuiteRegistry.of(new NoiseNxSuite(SUITE_A), new NoiseNxSuite(SUITE_B));
    private final StaticKey identity = new NoiseNxSuite().generateIdentity();

    private ServerNegotiator server(List<String> offered, StaticKey key) {
        return new ServerNegotiator(registry, offered, (HandshakeSuite suite) -> key);
    }

    private ClientNegotiator client(List<String> accepted, boolean tofu, InMemoryTrustStore trust) {
        return new ClientNegotiator(registry, new ClientPolicy(accepted, tofu), trust, SERVER_ID);
    }

    /** Runs the full exchange; {@code helloFilter} models a man in the middle rewriting the hello. */
    private RecordCipher[] run(ServerNegotiator server, ClientNegotiator client, UnaryOperator<byte[]> helloFilter)
            throws HandshakeException {
        byte[] response1 = client.onHello(helloFilter.apply(server.hello()));
        byte[] query2 = server.onSelection(response1);
        byte[] response2 = client.onServerHandshake(query2);
        RecordCipher serverCipher = server.onConfirmation(response2);
        return new RecordCipher[] {client.transport(), serverCipher};
    }

    @Test
    void upgradesAndPinsOnFirstUse() throws HandshakeException {
        InMemoryTrustStore trust = new InMemoryTrustStore();
        RecordCipher[] ciphers = run(server(List.of(SUITE_A), identity), client(List.of(SUITE_A), true, trust), h -> h);

        byte[] message = "hello".getBytes(StandardCharsets.US_ASCII);
        assertArrayEquals(message, ciphers[1].open(ciphers[0].seal(message)));
        assertArrayEquals(message, ciphers[0].open(ciphers[1].seal(message)));
        assertTrue(trust.expectsSecure(SERVER_ID));
    }

    @Test
    void secondConnectionWithSameKeyIsTrusted() throws HandshakeException {
        InMemoryTrustStore trust = new InMemoryTrustStore();
        run(server(List.of(SUITE_A), identity), client(List.of(SUITE_A), true, trust), h -> h);
        run(server(List.of(SUITE_A), identity), client(List.of(SUITE_A), false, trust), h -> h);
    }

    @Test
    void refusesChangedServerKey() throws HandshakeException {
        InMemoryTrustStore trust = new InMemoryTrustStore();
        run(server(List.of(SUITE_A), identity), client(List.of(SUITE_A), true, trust), h -> h);

        StaticKey other = new NoiseNxSuite().generateIdentity();
        HandshakeException e = assertThrows(HandshakeException.class,
                () -> run(server(List.of(SUITE_A), other), client(List.of(SUITE_A), true, trust), h -> h));
        assertEquals(Reason.KEY_CHANGED, e.reason());
    }

    @Test
    void refusesUnknownKeyWhenTofuDisabled() {
        InMemoryTrustStore trust = new InMemoryTrustStore();
        HandshakeException e = assertThrows(HandshakeException.class,
                () -> run(server(List.of(SUITE_A), identity), client(List.of(SUITE_A), false, trust), h -> h));
        assertEquals(Reason.UNTRUSTED_KEY, e.reason());
        assertFalse(trust.expectsSecure(SERVER_ID));
    }

    @Test
    void failsWithoutCommonSuite() {
        HandshakeException e = assertThrows(HandshakeException.class,
                () -> run(server(List.of(SUITE_A), identity), client(List.of(SUITE_B), true, new InMemoryTrustStore()),
                        h -> h));
        assertEquals(Reason.NO_COMMON_SUITE, e.reason());
    }

    @Test
    void failsOnUnsupportedProtocolVersion() {
        HandshakeException e = assertThrows(HandshakeException.class,
                () -> run(server(List.of(SUITE_A), identity), client(List.of(SUITE_A), true, new InMemoryTrustStore()),
                        hello -> {
                            byte[] changed = hello.clone();
                            changed[0] = 2;
                            return changed;
                        }));
        assertEquals(Reason.UNSUPPORTED_VERSION, e.reason());
    }

    @Test
    void detectsRewrittenSuiteList() {
        InMemoryTrustStore trust = new InMemoryTrustStore();
        HandshakeException e = assertThrows(HandshakeException.class,
                () -> run(server(List.of(SUITE_A, SUITE_B), identity),
                        client(List.of(SUITE_A, SUITE_B), true, trust),
                        hello -> Messages.encodeHello(List.of(SUITE_B))));
        assertEquals(Reason.BAD_MESSAGE, e.reason());
        assertFalse(trust.expectsSecure(SERVER_ID));
    }

    @Test
    void rejectsSelectionOfSuiteThatWasNotOffered() throws HandshakeException {
        ServerNegotiator server = server(List.of(SUITE_A), identity);
        server.hello();
        byte[] forged = Messages.encodeSelection(SUITE_B, new byte[32]);
        HandshakeException e = assertThrows(HandshakeException.class, () -> server.onSelection(forged));
        assertEquals(Reason.NO_COMMON_SUITE, e.reason());
    }

    @Test
    void enforcesCallOrder() throws HandshakeException {
        ServerNegotiator server = server(List.of(SUITE_A), identity);
        HandshakeException early = assertThrows(HandshakeException.class, () -> server.onSelection(new byte[0]));
        assertEquals(Reason.PROTOCOL_VIOLATION, early.reason());

        ClientNegotiator client = client(List.of(SUITE_A), true, new InMemoryTrustStore());
        HandshakeException skipped = assertThrows(HandshakeException.class,
                () -> client.onServerHandshake(new byte[100]));
        assertEquals(Reason.PROTOCOL_VIOLATION, skipped.reason());
    }

    @Test
    void rejectsNonEmptyConfirmation() throws HandshakeException {
        ServerNegotiator server = server(List.of(SUITE_A), identity);
        ClientNegotiator client = client(List.of(SUITE_A), true, new InMemoryTrustStore());
        server.onSelection(client.onHello(server.hello()));
        HandshakeException e = assertThrows(HandshakeException.class, () -> server.onConfirmation(new byte[1]));
        assertEquals(Reason.PROTOCOL_VIOLATION, e.reason());
    }

    @Test
    void serverRejectsUnknownSuiteInConfiguration() {
        assertThrows(IllegalArgumentException.class,
                () -> new ServerNegotiator(registry, List.of("does-not-exist"), s -> identity));
    }
}
