package io.github.siiart.cryptpacket.fabric.common;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.siiart.cryptpacket.core.identity.IdentityKeys;
import io.github.siiart.cryptpacket.core.identity.IdentityAlgorithm;
import io.github.siiart.cryptpacket.core.HandshakeException;
import io.github.siiart.cryptpacket.core.HandshakeException.Reason;
import io.github.siiart.cryptpacket.core.negotiation.ClientPolicy;
import io.github.siiart.cryptpacket.core.negotiation.ServerNegotiator;
import io.github.siiart.cryptpacket.core.netty.RecordLayer;
import io.github.siiart.cryptpacket.core.suite.NoiseNxSuite;
import io.github.siiart.cryptpacket.core.suite.StaticKey;
import io.github.siiart.cryptpacket.core.suite.SuiteRegistry;
import io.github.siiart.cryptpacket.core.trust.InMemoryTrustStore;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.embedded.EmbeddedChannel;
import io.netty.handler.codec.ByteToMessageDecoder;
import java.util.List;
import org.junit.jupiter.api.Test;

class ClientLoginFlowTest {

    private static final String SERVER_ID = "example.com:25565";
    private static final String SUITE_A = NoiseNxSuite.DEFAULT_ID;
    private static final String SUITE_B = "noise-nx-test-b";

    private static final class Holder extends ByteToMessageDecoder {
        @Override
        protected void decode(ChannelHandlerContext ctx, ByteBuf in, List<Object> out) {
        }
    }

    private final SuiteRegistry registry = SuiteRegistry.of(new NoiseNxSuite(SUITE_A), new NoiseNxSuite(SUITE_B));
    private final StaticKey identity = IdentityKeys.generate(IdentityAlgorithm.DEFAULT);
    private final InMemoryTrustStore trust = new InMemoryTrustStore();
    private final PendingApproval approvals = new PendingApproval(System::nanoTime);

    private ServerNegotiator server(String... offered) {
        return new ServerNegotiator(registry, List.of(offered), suite -> identity);
    }

    // A server newer than this client: it offers only a suite the client's registry does not have.
    private ServerNegotiator newerServer() {
        String unknown = "noise-nx-test-future";
        return new ServerNegotiator(SuiteRegistry.of(new NoiseNxSuite(unknown)), List.of(unknown),
                suite -> identity);
    }

    private ClientLoginFlow flow(boolean tofu, String... accepted) {
        return new ClientLoginFlow(registry, new ClientPolicy(List.of(accepted), tofu), trust, SERVER_ID, approvals);
    }

    @Test
    void upgradesAndInstallsTheRecordLayer() throws HandshakeException {
        ServerNegotiator server = server(SUITE_A);
        ClientLoginFlow flow = flow(true, SUITE_A);
        EmbeddedChannel channel = new EmbeddedChannel(new Holder());

        byte[] selection = flow.onHello(server.hello());
        byte[] reply = flow.onHandshake(server.onSelection(selection), channel);

        assertArrayEquals(new byte[0], reply);
        assertTrue(flow.upgraded());
        assertNotNull(channel.pipeline().get(RecordLayer.DECODER_NAME));
        assertNotNull(channel.pipeline().get(RecordLayer.ENCODER_NAME));
        server.onConfirmation(reply);
        assertTrue(trust.expectsSecure(SERVER_ID));
    }

    @Test
    void fallsBackToVanillaWhenAnUnpinnedServerOffersOnlyUnknownSuites() throws HandshakeException {
        assertNull(flow(true, SUITE_A).onHello(newerServer().hello()));
    }

    @Test
    void refusesRatherThanConnectInPlaintextWhenTheOfferedSuitesAreTurnedOff() throws HandshakeException {
        ClientLoginFlow flow = flow(true, SUITE_A);
        byte[] hello = server(SUITE_B).hello();

        HandshakeException e = assertThrows(HandshakeException.class, () -> flow.onHello(hello));
        assertEquals(Reason.SUITE_DISABLED, e.reason());
    }

    @Test
    void refusesWhenNoSuiteMatchesAPinnedServer() throws HandshakeException {
        trust.pinIfAbsent(SERVER_ID, SUITE_A, "SHA256:pinned");
        ClientLoginFlow flow = flow(true, SUITE_A);
        byte[] hello = newerServer().hello();

        HandshakeException e = assertThrows(HandshakeException.class, () -> flow.onHello(hello));
        assertEquals(Reason.NO_COMMON_SUITE, e.reason());
    }

    @Test
    void neverFallsBackToVanillaWhenTrustDataIsUnreadable() throws HandshakeException {
        io.github.siiart.cryptpacket.core.trust.TrustStore unreadable = new io.github.siiart.cryptpacket.core.trust.TrustStore() {
            @Override
            public java.util.Optional<String> pinned(String serverId, String suiteId) {
                throw new IllegalStateException("unreadable");
            }

            @Override
            public boolean pinIfAbsent(String serverId, String suiteId, String fingerprint) {
                throw new IllegalStateException("unreadable");
            }

            @Override
            public boolean trustsKey(String serverId, String fingerprint) {
                throw new IllegalStateException("unreadable");
            }

            @Override
            public void replace(String serverId, String suiteId, String fingerprint) {
                throw new IllegalStateException("unreadable");
            }

            @Override
            public boolean expectsSecure(String serverId) {
                throw new IllegalStateException("unreadable");
            }
        };
        ClientLoginFlow flow = new ClientLoginFlow(registry, new ClientPolicy(List.of(SUITE_A), true), unreadable,
                SERVER_ID, approvals);
        byte[] hello = newerServer().hello();

        HandshakeException e = assertThrows(HandshakeException.class, () -> flow.onHello(hello));
        assertEquals(Reason.NO_COMMON_SUITE, e.reason());
    }

    @Test
    void refusesToUpgradeWhenPlaintextFollowsTheServerHandshake() throws HandshakeException {
        ServerNegotiator server = server(SUITE_A);
        ClientLoginFlow flow = flow(true, SUITE_A);
        EmbeddedChannel channel = new EmbeddedChannel(new Holder());
        channel.writeInbound(Unpooled.wrappedBuffer(new byte[] {1, 2, 3}));
        byte[] query2 = server.onSelection(flow.onHello(server.hello()));

        HandshakeException e = assertThrows(HandshakeException.class, () -> flow.onHandshake(query2, channel));

        assertEquals(Reason.PROTOCOL_VIOLATION, e.reason());
        assertFalse(flow.upgraded());
        assertNull(channel.pipeline().get(RecordLayer.DECODER_NAME));
    }

    @Test
    void aChangedKeyIsOfferedForApproval() throws HandshakeException {
        trust.pinIfAbsent(SERVER_ID, SUITE_A, "SHA256:somethingelse");
        ServerNegotiator server = server(SUITE_A);
        ClientLoginFlow flow = flow(true, SUITE_A);
        EmbeddedChannel channel = new EmbeddedChannel(new Holder());
        byte[] query2 = server.onSelection(flow.onHello(server.hello()));

        HandshakeException e = assertThrows(HandshakeException.class, () -> flow.onHandshake(query2, channel));

        assertEquals(Reason.KEY_CHANGED, e.reason());
        PendingApproval.Request request = approvals.take().orElseThrow();
        assertEquals(SERVER_ID, request.serverId());
        assertEquals("SHA256:somethingelse", request.pinnedFingerprint());
        assertNull(channel.pipeline().get(RecordLayer.DECODER_NAME));
    }
}
