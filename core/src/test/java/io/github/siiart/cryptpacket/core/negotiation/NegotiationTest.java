package io.github.siiart.cryptpacket.core.negotiation;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.siiart.cryptpacket.core.identity.IdentityKeys;
import io.github.siiart.cryptpacket.core.identity.IdentityAlgorithm;
import io.github.siiart.cryptpacket.core.HandshakeException;
import io.github.siiart.cryptpacket.core.HandshakeException.Reason;
import io.github.siiart.cryptpacket.core.record.RecordCipher;
import io.github.siiart.cryptpacket.core.suite.HandshakeSuite;
import io.github.siiart.cryptpacket.core.suite.NoiseNxSuite;
import io.github.siiart.cryptpacket.core.suite.StaticKey;
import io.github.siiart.cryptpacket.core.suite.SuiteRegistry;
import io.github.siiart.cryptpacket.core.trust.InMemoryTrustStore;
import io.github.siiart.cryptpacket.core.trust.Fingerprint;
import io.github.siiart.cryptpacket.core.trust.TrustStore;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.function.UnaryOperator;
import org.junit.jupiter.api.Test;

class NegotiationTest {

    private static final String SUITE_A = NoiseNxSuite.DEFAULT_ID;
    private static final String SUITE_B = "noise-nx-test-b";
    private static final String SERVER_ID = "play.example.com:25565";

    private final SuiteRegistry registry = SuiteRegistry.of(new NoiseNxSuite(SUITE_A), new NoiseNxSuite(SUITE_B));
    private final StaticKey identity = IdentityKeys.generate(IdentityAlgorithm.DEFAULT);

    private ServerNegotiator server(List<String> offered, StaticKey key) {
        return new ServerNegotiator(registry, offered, (HandshakeSuite suite) -> key);
    }

    @Test
    void theFactoryChecksTheSuitesOnceAndHandsOutIndependentNegotiators() throws HandshakeException {
        assertThrows(IllegalArgumentException.class,
                () -> ServerNegotiator.factory(registry, List.of("noise-nx-unknown"), s -> identity));
        assertThrows(IllegalArgumentException.class, () -> ServerNegotiator.factory(registry, List.of(), s -> identity));

        var factory = ServerNegotiator.factory(registry, List.of(SUITE_A), s -> identity);
        ServerNegotiator first = factory.get();
        ServerNegotiator second = factory.get();
        assertTrue(first != second);
        first.hello();
        // Each has its own state: a second hello on the first would fail, on the second it is the first one.
        assertThrows(HandshakeException.class, first::hello);
        second.hello();
    }

    private ClientNegotiator client(List<String> accepted, boolean tofu, TrustStore trust) {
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

        StaticKey other = IdentityKeys.generate(IdentityAlgorithm.DEFAULT);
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
    void namesTheSuitesTheClientHasTurnedOff() {
        HandshakeException e = assertThrows(HandshakeException.class,
                () -> run(server(List.of(SUITE_A), identity), client(List.of(SUITE_B), true, new InMemoryTrustStore()),
                        h -> h));
        assertEquals(Reason.SUITE_DISABLED, e.reason());
        assertTrue(e.getMessage().contains(SUITE_A), e.getMessage());
    }

    @Test
    void failsWithoutCommonSuiteWhenTheClientKnowsNoneOfTheOffer() {
        ClientNegotiator client = new ClientNegotiator(SuiteRegistry.of(new NoiseNxSuite(SUITE_B)),
                new ClientPolicy(List.of(SUITE_B), true), new InMemoryTrustStore(), SERVER_ID);
        HandshakeException e = assertThrows(HandshakeException.class,
                () -> client.onHello(server(List.of(SUITE_A), identity).hello()));
        assertEquals(Reason.NO_COMMON_SUITE, e.reason());
    }

    @Test
    void failsOnUnsupportedProtocolVersion() {
        HandshakeException e = assertThrows(HandshakeException.class,
                () -> run(server(List.of(SUITE_A), identity), client(List.of(SUITE_A), true, new InMemoryTrustStore()),
                        hello -> {
                            byte[] changed = hello.clone();
                            changed[0] = Messages.PROTOCOL_VERSION + 1;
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

    @Test
    void serverRejectsInvalidOfferedLists() {
        List<String> many = java.util.stream.IntStream.range(0, 17).mapToObj(i -> "suite-" + i).toList();
        assertThrows(IllegalArgumentException.class, () -> new ServerNegotiator(registry, List.of(), s -> identity));
        assertThrows(IllegalArgumentException.class, () -> new ServerNegotiator(registry, many, s -> identity));
        assertThrows(IllegalArgumentException.class,
                () -> new ServerNegotiator(registry, List.of(SUITE_A, SUITE_A), s -> identity));
        assertThrows(IllegalArgumentException.class,
                () -> new ServerNegotiator(registry, List.of("../x"), s -> identity));
    }

    @Test
    void serverIsTerminalAfterFailedSelection() throws HandshakeException {
        ServerNegotiator server = server(List.of(SUITE_A), identity);
        ClientNegotiator client = client(List.of(SUITE_A), true, new InMemoryTrustStore());
        byte[] valid = client.onHello(server.hello());
        byte[] forged = Messages.encodeSelection(SUITE_B, new byte[32]);

        assertEquals(Reason.NO_COMMON_SUITE,
                assertThrows(HandshakeException.class, () -> server.onSelection(forged)).reason());
        assertEquals(Reason.PROTOCOL_VIOLATION,
                assertThrows(HandshakeException.class, () -> server.onSelection(valid)).reason());
    }

    @Test
    void serverIsTerminalAfterFailedConfirmation() throws HandshakeException {
        ServerNegotiator server = server(List.of(SUITE_A), identity);
        ClientNegotiator client = client(List.of(SUITE_A), true, new InMemoryTrustStore());
        server.onSelection(client.onHello(server.hello()));

        assertEquals(Reason.PROTOCOL_VIOLATION,
                assertThrows(HandshakeException.class, () -> server.onConfirmation(new byte[1])).reason());
        assertEquals(Reason.PROTOCOL_VIOLATION,
                assertThrows(HandshakeException.class, () -> server.onConfirmation(new byte[0])).reason());
    }

    @Test
    void clientIsTerminalAfterFailedServerHandshake() throws HandshakeException {
        InMemoryTrustStore trust = new InMemoryTrustStore();
        run(server(List.of(SUITE_A), identity), client(List.of(SUITE_A), true, trust), h -> h);

        ServerNegotiator server = server(List.of(SUITE_A), IdentityKeys.generate(IdentityAlgorithm.DEFAULT));
        ClientNegotiator client = client(List.of(SUITE_A), true, trust);
        byte[] query2 = server.onSelection(client.onHello(server.hello()));

        assertEquals(Reason.KEY_CHANGED,
                assertThrows(HandshakeException.class, () -> client.onServerHandshake(query2)).reason());
        assertEquals(Reason.PROTOCOL_VIOLATION,
                assertThrows(HandshakeException.class, () -> client.onServerHandshake(query2)).reason());
        assertEquals(Reason.PROTOCOL_VIOLATION,
                assertThrows(HandshakeException.class, () -> client.onHello(server.hello())).reason());
    }

    @Test
    void serverConvertsUnexpectedExceptionsToInternal() throws HandshakeException {
        IllegalStateException failure = new IllegalStateException("boom");
        ServerNegotiator server = new ServerNegotiator(registry, List.of(SUITE_A), s -> {
            throw failure;
        });
        ClientNegotiator client = client(List.of(SUITE_A), true, new InMemoryTrustStore());
        byte[] selection = client.onHello(server.hello());

        HandshakeException e = assertThrows(HandshakeException.class, () -> server.onSelection(selection));
        assertEquals(Reason.INTERNAL, e.reason());
        assertSame(failure, e.getCause());
        // Callers log the message only, so it has to say what failed.
        assertTrue(e.getMessage().contains("boom"), e.getMessage());
        assertEquals(Reason.PROTOCOL_VIOLATION,
                assertThrows(HandshakeException.class, () -> server.onSelection(selection)).reason());
    }

    @Test
    void clientConvertsUnexpectedExceptionsToInternal() throws HandshakeException {
        TrustStore failing = new TrustStore() {
            @Override
            public java.util.Optional<String> pinned(String serverId, String suiteId) {
                throw new java.io.UncheckedIOException(new java.io.IOException("disk"));
            }

            @Override
            public boolean pinIfAbsent(String serverId, String suiteId, String fingerprint) {
                return true;
            }

            @Override
            public boolean trustsKey(String serverId, String fingerprint) {
                return false;
            }

            @Override
            public void replace(String serverId, String suiteId, String fingerprint) {
            }

            @Override
            public boolean expectsSecure(String serverId) {
                return false;
            }
        };
        ServerNegotiator server = server(List.of(SUITE_A), identity);
        ClientNegotiator client = client(List.of(SUITE_A), true, failing);
        byte[] query2 = server.onSelection(client.onHello(server.hello()));

        HandshakeException e = assertThrows(HandshakeException.class, () -> client.onServerHandshake(query2));
        assertEquals(Reason.INTERNAL, e.reason());
        assertTrue(e.getMessage().contains("disk"), e.getMessage());
        assertEquals(Reason.PROTOCOL_VIOLATION,
                assertThrows(HandshakeException.class, () -> client.onServerHandshake(query2)).reason());
    }

    @Test
    void nullPayloadsAreProtocolViolations() throws HandshakeException {
        ServerNegotiator server = server(List.of(SUITE_A), identity);
        server.hello();
        assertEquals(Reason.PROTOCOL_VIOLATION,
                assertThrows(HandshakeException.class, () -> server.onSelection(null)).reason());

        ServerNegotiator server2 = server(List.of(SUITE_A), identity);
        assertEquals(Reason.PROTOCOL_VIOLATION,
                assertThrows(HandshakeException.class, () -> server2.onConfirmation(null)).reason());

        ClientNegotiator client = client(List.of(SUITE_A), true, new InMemoryTrustStore());
        assertEquals(Reason.PROTOCOL_VIOLATION,
                assertThrows(HandshakeException.class, () -> client.onHello(null)).reason());

        ClientNegotiator client2 = client(List.of(SUITE_A), true, new InMemoryTrustStore());
        assertEquals(Reason.PROTOCOL_VIOLATION,
                assertThrows(HandshakeException.class, () -> client2.onServerHandshake(null)).reason());
    }

    @Test
    void transportsCanBeTakenOnlyOnce() throws HandshakeException {
        ServerNegotiator server = server(List.of(SUITE_A), identity);
        ClientNegotiator client = client(List.of(SUITE_A), true, new InMemoryTrustStore());
        byte[] response2 = client.onServerHandshake(server.onSelection(client.onHello(server.hello())));
        server.onConfirmation(response2);
        client.transport();

        assertThrows(IllegalStateException.class, client::transport);
        assertEquals(Reason.PROTOCOL_VIOLATION,
                assertThrows(HandshakeException.class, () -> server.onConfirmation(response2)).reason());
    }

    @Test
    void doesNotPinAnotherSuiteForAServerWithAnExistingPin() throws HandshakeException {
        InMemoryTrustStore trust = new InMemoryTrustStore();
        run(server(List.of(SUITE_A), identity), client(List.of(SUITE_A, SUITE_B), true, trust), h -> h);
        StaticKey other = IdentityKeys.generate(IdentityAlgorithm.DEFAULT);

        HandshakeException e = assertThrows(HandshakeException.class,
                () -> run(server(List.of(SUITE_B), other), client(List.of(SUITE_A, SUITE_B), true, trust), h -> h));

        assertEquals(Reason.UNPINNED_SUITE, e.reason());
        assertTrue(trust.pinned(SERVER_ID, SUITE_B).isEmpty());
        assertEquals(SUITE_B, e.keyChange().suiteId());
        assertEquals(null, e.keyChange().pinnedFingerprint());
        assertEquals(Fingerprint.of(other.publicKey()), e.keyChange().presentedFingerprint());

        trust.replace(SERVER_ID, SUITE_B, e.keyChange().presentedFingerprint());
        run(server(List.of(SUITE_B), other), client(List.of(SUITE_A, SUITE_B), true, trust), h -> h);
    }

    @Test
    void acceptsANewSuiteThatPresentsTheKeyAlreadyTrusted() throws HandshakeException {
        InMemoryTrustStore trust = new InMemoryTrustStore();
        run(server(List.of(SUITE_A), identity), client(List.of(SUITE_A, SUITE_B), true, trust), h -> h);

        run(server(List.of(SUITE_B), identity), client(List.of(SUITE_A, SUITE_B), true, trust), h -> h);

        assertEquals(trust.pinned(SERVER_ID, SUITE_A), trust.pinned(SERVER_ID, SUITE_B));
    }

    @Test
    void aPreRegisteredFingerprintCoversOtherSuitesWithoutTrustOnFirstUse() throws HandshakeException {
        InMemoryTrustStore trust = new InMemoryTrustStore();
        trust.pinIfAbsent(SERVER_ID, SUITE_A, Fingerprint.of(identity.publicKey()));

        run(server(List.of(SUITE_B), identity), client(List.of(SUITE_B), false, trust), h -> h);
    }

    @Test
    void aKeyTrustedForOneServerIsNotTrustedForAnother() {
        InMemoryTrustStore trust = new InMemoryTrustStore();
        trust.pinIfAbsent("other.example.com:25565", SUITE_A, Fingerprint.of(identity.publicKey()));

        HandshakeException e = assertThrows(HandshakeException.class,
                () -> run(server(List.of(SUITE_A), identity), client(List.of(SUITE_A), false, trust), h -> h));
        assertEquals(Reason.UNTRUSTED_KEY, e.reason());
    }

    @Test
    void anApprovedKeyChangeRevokesTheOldKeyForEverySuite() throws HandshakeException {
        InMemoryTrustStore trust = new InMemoryTrustStore();
        run(server(List.of(SUITE_A), identity), client(List.of(SUITE_A, SUITE_B), true, trust), h -> h);
        run(server(List.of(SUITE_B), identity), client(List.of(SUITE_A, SUITE_B), true, trust), h -> h);
        StaticKey rotated = IdentityKeys.generate(IdentityAlgorithm.DEFAULT);

        trust.replace(SERVER_ID, SUITE_A, Fingerprint.of(rotated.publicKey()));

        HandshakeException e = assertThrows(HandshakeException.class,
                () -> run(server(List.of(SUITE_B), identity), client(List.of(SUITE_A, SUITE_B), true, trust), h -> h));
        assertEquals(Reason.UNPINNED_SUITE, e.reason());
    }

    @Test
    void negotiatesEveryDefaultSuiteUnderOnePinnedKey() throws HandshakeException {
        InMemoryTrustStore trust = new InMemoryTrustStore();
        SuiteRegistry all = SuiteRegistry.defaults();
        for (String suite : ClientPolicy.defaults().acceptedSuites()) {
            ServerNegotiator server = new ServerNegotiator(all, List.of(suite), s -> identity);
            ClientNegotiator client = new ClientNegotiator(all, ClientPolicy.defaults(), trust, SERVER_ID);
            RecordCipher[] ciphers = run(server, client, h -> h);

            byte[] message = suite.getBytes(StandardCharsets.US_ASCII);
            assertEquals(suite, client.suite());
            assertArrayEquals(message, ciphers[1].open(ciphers[0].seal(message)));
        }
    }

    @Test
    void keyChangeCarriesBothFingerprintsAndCanBeApproved() throws HandshakeException {
        InMemoryTrustStore trust = new InMemoryTrustStore();
        run(server(List.of(SUITE_A), identity), client(List.of(SUITE_A), true, trust), h -> h);
        StaticKey other = IdentityKeys.generate(IdentityAlgorithm.DEFAULT);

        HandshakeException e = assertThrows(HandshakeException.class,
                () -> run(server(List.of(SUITE_A), other), client(List.of(SUITE_A), true, trust), h -> h));

        assertEquals(Reason.KEY_CHANGED, e.reason());
        assertEquals(Fingerprint.of(identity.publicKey()), e.keyChange().pinnedFingerprint());
        assertEquals(Fingerprint.of(other.publicKey()), e.keyChange().presentedFingerprint());
        assertEquals(SERVER_ID, e.keyChange().serverId());
        assertEquals(SUITE_A, e.keyChange().suiteId());

        trust.replace(SERVER_ID, SUITE_A, e.keyChange().presentedFingerprint());
        run(server(List.of(SUITE_A), other), client(List.of(SUITE_A), true, trust), h -> h);
    }

    @Test
    void preRegisteredFingerprintIsEnforcedEvenWithoutTrustOnFirstUse() throws HandshakeException {
        InMemoryTrustStore trust = new InMemoryTrustStore();
        trust.pinIfAbsent(SERVER_ID, SUITE_A, Fingerprint.of(identity.publicKey()));
        run(server(List.of(SUITE_A), identity), client(List.of(SUITE_A), false, trust), h -> h);

        StaticKey other = IdentityKeys.generate(IdentityAlgorithm.DEFAULT);
        HandshakeException e = assertThrows(HandshakeException.class,
                () -> run(server(List.of(SUITE_A), other), client(List.of(SUITE_A), false, trust), h -> h));
        assertEquals(Reason.KEY_CHANGED, e.reason());
    }
}
