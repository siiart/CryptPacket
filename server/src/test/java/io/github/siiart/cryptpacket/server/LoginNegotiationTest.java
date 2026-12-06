package io.github.siiart.cryptpacket.server;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.siiart.cryptpacket.core.identity.IdentityKeys;
import io.github.siiart.cryptpacket.core.identity.IdentityAlgorithm;
import io.github.siiart.cryptpacket.core.negotiation.ClientNegotiator;
import io.github.siiart.cryptpacket.core.negotiation.ClientPolicy;
import io.github.siiart.cryptpacket.core.negotiation.ServerNegotiator;
import io.github.siiart.cryptpacket.core.netty.RecordLayer;
import io.github.siiart.cryptpacket.core.suite.NoiseNxSuite;
import io.github.siiart.cryptpacket.core.suite.StaticKey;
import io.github.siiart.cryptpacket.core.suite.SuiteRegistry;
import io.github.siiart.cryptpacket.core.trust.InMemoryTrustStore;
import io.github.siiart.cryptpacket.server.LoginNegotiation.Outcome;
import io.netty.buffer.Unpooled;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.embedded.EmbeddedChannel;
import io.netty.handler.codec.ByteToMessageDecoder;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class LoginNegotiationTest {

    private static final class Holder extends ByteToMessageDecoder {
        @Override
        protected void decode(ChannelHandlerContext ctx, io.netty.buffer.ByteBuf in, List<Object> out) {
        }
    }

    private final List<Outcome> outcomes = new ArrayList<>();
    private EmbeddedChannel channel;
    private ScriptedTransport transport;
    private ClientNegotiator client;
    private ServerNegotiator server;

    @BeforeEach
    void setUp() {
        SuiteRegistry registry = SuiteRegistry.defaults();
        StaticKey identity = IdentityKeys.generate(IdentityAlgorithm.DEFAULT);
        server = new ServerNegotiator(registry, List.of(NoiseNxSuite.DEFAULT_ID), suite -> identity);
        client = new ClientNegotiator(registry, ClientPolicy.defaults(), new InMemoryTrustStore(), "server");
        channel = new EmbeddedChannel(new Holder());
        transport = new ScriptedTransport(channel);
    }

    private void clientSupportsEncryption() {
        transport.responders.put(LoginTransport.HELLO, client::onHello);
        transport.responders.put(LoginTransport.HANDSHAKE, client::onServerHandshake);
    }

    private void run(boolean require) {
        new LoginNegotiation(server, transport, require, (outcome, detail) -> outcomes.add(outcome)).start();
    }

    private boolean layerInstalled() {
        return channel.pipeline().get(RecordLayer.DECODER_NAME) != null
                && channel.pipeline().get(RecordLayer.ENCODER_NAME) != null;
    }

    @Test
    void upgradesWhenTheClientSupportsEncryption() {
        clientSupportsEncryption();
        run(false);
        assertEquals(List.of(Outcome.UPGRADED), outcomes);
        assertTrue(layerInstalled());
        assertFalse(transport.closed);
    }

    @Test
    void continuesAsVanillaWhenTheClientDoesNotUnderstand() {
        run(false);
        assertEquals(List.of(Outcome.VANILLA), outcomes);
        assertFalse(layerInstalled());
        assertFalse(transport.closed);
    }

    @Test
    void closesVanillaClientsWhenEncryptionIsRequired() {
        run(true);
        assertEquals(List.of(Outcome.REJECTED), outcomes);
        assertTrue(transport.closed);
        assertEquals(LoginNegotiation.REQUIRED_MESSAGE, transport.disconnectReason);
    }

    @Test
    void closesWhenTheClientRejectsTheHandshake() {
        transport.responders.put(LoginTransport.HELLO, client::onHello);
        run(false);
        assertEquals(List.of(Outcome.REJECTED), outcomes);
        assertTrue(transport.closed);
        assertEquals(LoginNegotiation.FAILED_MESSAGE, transport.disconnectReason);
        assertFalse(layerInstalled());
    }

    @Test
    void closesOnAMalformedSelection() {
        transport.responders.put(LoginTransport.HELLO, payload -> new byte[] {1, 2, 3});
        run(false);
        assertEquals(List.of(Outcome.REJECTED), outcomes);
        assertTrue(transport.closed);
    }

    @Test
    void refusesToUpgradeWhenPlaintextFollowsTheConfirmation() {
        clientSupportsEncryption();
        channel.writeInbound(Unpooled.wrappedBuffer(new byte[] {1, 2, 3}));
        run(false);
        assertEquals(List.of(Outcome.REJECTED), outcomes);
        assertTrue(transport.closed);
        assertNull(channel.pipeline().get(RecordLayer.DECODER_NAME));
    }

    @Test
    void continuesAsVanillaWhenTheChannelIsUnavailableAndEncryptionIsOptional() {
        transport.channelAvailable = false;
        clientSupportsEncryption();
        run(false);
        assertEquals(List.of(Outcome.VANILLA), outcomes);
        assertFalse(transport.closed);
    }

    @Test
    void closesWhenTheChannelIsUnavailableAndEncryptionIsRequired() {
        transport.channelAvailable = false;
        run(true);
        assertEquals(List.of(Outcome.REJECTED), outcomes);
        assertTrue(transport.closed);
    }

    @Test
    void reportsExactlyOneOutcome() {
        clientSupportsEncryption();
        run(false);
        assertEquals(1, outcomes.size());
        assertNotNull(outcomes.get(0));
    }
}
