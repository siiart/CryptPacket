package io.github.siiart.cryptpacket.server;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.siiart.cryptpacket.core.identity.IdentityKeys;
import io.github.siiart.cryptpacket.core.identity.IdentityAlgorithm;
import io.github.siiart.cryptpacket.core.HandshakeException;
import io.github.siiart.cryptpacket.core.negotiation.ClientNegotiator;
import io.github.siiart.cryptpacket.core.negotiation.ClientPolicy;
import io.github.siiart.cryptpacket.core.negotiation.ServerNegotiator;
import io.github.siiart.cryptpacket.core.netty.RecordLayer;
import io.github.siiart.cryptpacket.core.suite.NoiseNxSuite;
import io.github.siiart.cryptpacket.core.suite.StaticKey;
import io.github.siiart.cryptpacket.core.suite.SuiteRegistry;
import io.github.siiart.cryptpacket.core.trust.InMemoryTrustStore;
import io.github.siiart.cryptpacket.server.LoginNegotiation.Outcome;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.ByteBufUtil;
import io.netty.buffer.Unpooled;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelInboundHandlerAdapter;
import io.netty.channel.ChannelOutboundHandlerAdapter;
import io.netty.channel.ChannelPromise;
import io.netty.channel.embedded.EmbeddedChannel;
import io.netty.handler.codec.haproxy.HAProxyMessageDecoder;
import io.netty.util.ReferenceCountUtil;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class LoginInterceptorTest {

    private static final int CURRENT_PROTOCOL = 767;

    /** Stands for the real server: collects what the interceptor lets through. */
    private static final class Sink extends ChannelInboundHandlerAdapter {
        final ByteArrayOutputStream bytes = new ByteArrayOutputStream();

        @Override
        public void channelRead(ChannelHandlerContext ctx, Object msg) {
            if (!(msg instanceof ByteBuf buffer)) {
                ReferenceCountUtil.release(msg); // a decoded PROXY header
                return;
            }
            byte[] copy = ByteBufUtil.getBytes(buffer);
            bytes.write(copy, 0, copy.length);
            buffer.release();
        }
    }

    private record Request(int messageId, String identifier, byte[] payload) {
    }

    private final List<Outcome> outcomes = new ArrayList<>();
    private final List<String> details = new ArrayList<>();
    private Sink sink;
    private EmbeddedChannel channel;
    private ClientNegotiator client;
    private ServerNegotiator server;

    @BeforeEach
    void setUp() {
        SuiteRegistry registry = SuiteRegistry.defaults();
        StaticKey identity = IdentityKeys.generate(IdentityAlgorithm.DEFAULT);
        server = new ServerNegotiator(registry, List.of(NoiseNxSuite.DEFAULT_ID), suite -> identity);
        client = new ClientNegotiator(registry, ClientPolicy.defaults(), new InMemoryTrustStore(), "server");
    }

    @AfterEach
    void tearDown() {
        if (channel != null) {
            channel.finishAndReleaseAll();
        }
    }

    private void open(boolean require) {
        sink = new Sink();
        channel = new EmbeddedChannel(
                new LoginInterceptor(() -> server, require, (outcome, detail) -> {
                    outcomes.add(outcome);
                    details.add(detail);
                }),
                sink);
        // the interceptor must be first, as the injector installs it
        assertEquals(LoginInterceptor.class, channel.pipeline().first().getClass());
    }

    // --- raw packet helpers ------------------------------------------------------------------------------------

    private static void varInt(ByteArrayOutputStream out, int value) {
        while ((value & ~0x7f) != 0) {
            out.write((value & 0x7f) | 0x80);
            value >>>= 7;
        }
        out.write(value);
    }

    private static byte[] frame(byte[] body) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        varInt(out, body.length);
        out.writeBytes(body);
        return out.toByteArray();
    }

    private static byte[] handshake(int protocol, String host, int nextState) {
        ByteArrayOutputStream body = new ByteArrayOutputStream();
        varInt(body, 0);
        varInt(body, protocol);
        byte[] address = host.getBytes(StandardCharsets.UTF_8);
        varInt(body, address.length);
        body.writeBytes(address);
        body.write(0x63);
        body.write(0xdd);
        varInt(body, nextState);
        return frame(body.toByteArray());
    }

    private static byte[] loginStart() {
        ByteArrayOutputStream body = new ByteArrayOutputStream();
        varInt(body, 0);
        byte[] name = "Steve".getBytes(StandardCharsets.UTF_8);
        varInt(body, name.length);
        body.writeBytes(name);
        body.writeBytes(new byte[16]);
        return frame(body.toByteArray());
    }

    private static byte[] response(int messageId, byte[] payload) {
        ByteArrayOutputStream body = new ByteArrayOutputStream();
        varInt(body, 2);
        varInt(body, messageId);
        body.write(payload == null ? 0 : 1);
        if (payload != null) {
            body.writeBytes(payload);
        }
        return frame(body.toByteArray());
    }

    private static byte[] concat(byte[]... parts) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        for (byte[] part : parts) {
            out.writeBytes(part);
        }
        return out.toByteArray();
    }

    private void send(byte[] bytes) {
        channel.writeInbound(Unpooled.wrappedBuffer(bytes));
    }

    private static int readVarInt(ByteBuf buffer) {
        int value = 0;
        for (int i = 0; i < 5; i++) {
            byte current = buffer.readByte();
            value |= (current & 0x7f) << (7 * i);
            if ((current & 0x80) == 0) {
                return value;
            }
        }
        throw new IllegalStateException("varint too long");
    }

    /** Parses one Login Plugin Request the interceptor wrote. */
    private Request readRequest() {
        ByteBuf frame = channel.readOutbound();
        assertNotNull(frame, "expected a request");
        try {
            int length = readVarInt(frame);
            assertEquals(length, frame.readableBytes());
            assertEquals(0x04, readVarInt(frame));
            int messageId = readVarInt(frame);
            byte[] name = new byte[readVarInt(frame)];
            frame.readBytes(name);
            byte[] payload = new byte[frame.readableBytes()];
            frame.readBytes(payload);
            return new Request(messageId, new String(name, StandardCharsets.UTF_8), payload);
        } finally {
            frame.release();
        }
    }

    /** Parses the Login Disconnect packet the interceptor wrote and returns its JSON. */
    private String readDisconnect() {
        ByteBuf frame = channel.readOutbound();
        assertNotNull(frame, "expected a disconnect");
        try {
            assertEquals(frame.readableBytes() - 1, readVarInt(frame));
            assertEquals(0x00, readVarInt(frame));
            byte[] json = new byte[readVarInt(frame)];
            frame.readBytes(json);
            return new String(json, StandardCharsets.UTF_8);
        } finally {
            frame.release();
        }
    }

    private boolean layerInstalled() {
        return channel.pipeline().get(RecordLayer.DECODER_NAME) != null
                && channel.pipeline().get(RecordLayer.ENCODER_NAME) != null;
    }

    private boolean interceptorPresent() {
        return channel.pipeline().get(LoginInterceptor.class) != null;
    }

    private byte[] answer(Request request) throws HandshakeException {
        return switch (request.identifier()) {
            case LoginTransport.HELLO -> client.onHello(request.payload());
            case LoginTransport.HANDSHAKE -> client.onServerHandshake(request.payload());
            default -> throw new AssertionError(request.identifier());
        };
    }

    // --- connections that are not logins ----------------------------------------------------------------------

    @Test
    void passesStatusConnectionsThroughUntouched() {
        open(true);
        byte[] bytes = concat(handshake(CURRENT_PROTOCOL, "example.org", 1), frame(new byte[] {0}));
        send(bytes);
        assertArrayEquals(bytes, sink.bytes.toByteArray());
        assertFalse(interceptorPresent());
        assertNull(channel.readOutbound());
        assertTrue(channel.isOpen());
    }

    /** The response of a status connection is marked; other connections get no marker at all. */
    @Test
    void marksTheStatusResponseWhenThereAreKeysToShow() {
        sink = new Sink();
        channel = new EmbeddedChannel(new LoginInterceptor(() -> server, true,
                (outcome, detail) -> outcomes.add(outcome), List.of("SHA256:abc")), sink);
        send(concat(handshake(CURRENT_PROTOCOL, "example.org", 1), frame(new byte[] {0})));
        assertFalse(interceptorPresent());

        byte[] json = "{\"description\":\"hi\"}".getBytes(StandardCharsets.UTF_8);
        channel.writeOutbound(Unpooled.wrappedBuffer(frame(concat(new byte[] {0, (byte) json.length}, json))));

        ByteBuf out = channel.readOutbound();
        assertTrue(out.toString(StandardCharsets.UTF_8)
                .contains("{\"cryptpacket\":{\"keys\":[\"SHA256:abc\"]},\"description\":\"hi\"}"));
        out.release();
    }

    @Test
    void addsNoMarkerWithoutKeysOrForALogin() {
        open(false);
        send(concat(handshake(CURRENT_PROTOCOL, "example.org", 1), frame(new byte[] {0})));
        assertNull(channel.pipeline().get(StatusMarker.class));
        channel.finishAndReleaseAll();

        sink = new Sink();
        channel = new EmbeddedChannel(new LoginInterceptor(() -> server, false,
                (outcome, detail) -> outcomes.add(outcome), List.of("SHA256:abc")), sink);
        send(concat(handshake(CURRENT_PROTOCOL, "example.org", 2), loginStart()));
        assertNull(channel.pipeline().get(StatusMarker.class));
    }

    /** Server list pingers (mc-monitor, mcstatus and others) send protocol -1; a required server must still answer. */
    @Test
    void passesStatusConnectionsWithANegativeProtocolThrough() {
        open(true);
        byte[] bytes = concat(handshake(-1, "example.org", 1), frame(new byte[] {0}));
        send(bytes);
        assertArrayEquals(bytes, sink.bytes.toByteArray());
        assertFalse(interceptorPresent());
        assertTrue(channel.isOpen());
    }

    @Test
    void passesLoginsWithANegativeProtocolThroughWhenOptional() {
        open(false);
        byte[] bytes = concat(handshake(-1, "example.org", 2), loginStart());
        send(bytes);
        assertArrayEquals(bytes, sink.bytes.toByteArray());
        assertFalse(interceptorPresent());
    }

    @Test
    void passesLegacyPingsThrough() {
        open(true);
        byte[] bytes = {(byte) 0xFE, 0x01, (byte) 0xFA};
        send(bytes);
        assertArrayEquals(bytes, sink.bytes.toByteArray());
        assertFalse(interceptorPresent());
    }

    /** The oldest pings are FE (before 1.4) and FE 01 (1.4 and 1.5); the server answers them and closes. */
    @Test
    void passesTheShortLegacyPingsThrough() {
        for (byte[] ping : new byte[][] {{(byte) 0xFE}, {(byte) 0xFE, 0x01}}) {
            open(true);
            send(ping);
            assertArrayEquals(ping, sink.bytes.toByteArray());
            assertTrue(channel.isOpen());
            assertEquals(List.of(), outcomes);
            channel.finishAndReleaseAll();
        }
    }

    /** A Handshake frame of 254 bytes starts with FE 01, which must not make it a legacy ping. */
    @Test
    void negotiatesALoginWhoseHandshakeStartsLikeALegacyPing() throws Exception {
        byte[] handshake = handshake(CURRENT_PROTOCOL, "a".repeat(246), 2);
        assertEquals((byte) 0xFE, handshake[0]);
        assertEquals((byte) 0x01, handshake[1]);
        open(true);
        byte[] login = concat(handshake, loginStart());
        send(login);
        assertEquals(0, sink.bytes.size());

        negotiate();

        assertEquals(List.of(Outcome.UPGRADED), outcomes);
        assertArrayEquals(login, sink.bytes.toByteArray());
    }

    /** A legacy ping is all its client sends. Anything after it could complete a login, so it never arrives. */
    @Test
    void closesWhenMoreFollowsWhatLookedLikeAShortLegacyPing() {
        byte[] login = concat(handshake(CURRENT_PROTOCOL, "a".repeat(246), 2), loginStart());
        for (int split = 1; split <= 2; split++) {
            outcomes.clear();
            open(true);
            send(Arrays.copyOfRange(login, 0, split));
            send(Arrays.copyOfRange(login, split, login.length));

            assertArrayEquals(Arrays.copyOfRange(login, 0, split), sink.bytes.toByteArray());
            assertFalse(channel.isOpen());
            assertEquals(List.of(Outcome.REJECTED), outcomes);
            channel.finishAndReleaseAll();
        }
    }

    @Test
    void passesLoginsOfClientsTooOldToEncryptThrough() {
        open(false);
        byte[] bytes = concat(handshake(340, "example.org", 2), loginStart());
        send(bytes);
        assertArrayEquals(bytes, sink.bytes.toByteArray());
        assertFalse(interceptorPresent());
        assertNull(channel.readOutbound());
    }

    @Test
    void refusesLoginsOfClientsTooOldToEncryptWhenRequired() {
        open(true);
        send(handshake(340, "example.org", 2));
        assertTrue(readDisconnect().contains(LoginNegotiation.REQUIRED_MESSAGE));
        assertEquals(List.of(Outcome.REJECTED), outcomes);
        assertEquals(0, sink.bytes.size());
        assertFalse(channel.isOpen());
    }

    // --- behind a load balancer ---------------------------------------------------------------------------------

    private static final byte[] PROXY_V1 =
            "PROXY TCP4 192.0.2.1 192.0.2.2 50000 25565\r\n".getBytes(StandardCharsets.US_ASCII);

    /** Signature, version 2 PROXY, TCP over IPv4, 12 address bytes. */
    private static final byte[] PROXY_V2 = {0x0D, 0x0A, 0x0D, 0x0A, 0x00, 0x0D, 0x0A, 0x51, 0x55, 0x49, 0x54, 0x0A,
        0x21, 0x11, 0x00, 0x0C, (byte) 192, 0, 2, 1, (byte) 192, 0, 2, 2, (byte) 0xC3, 0x50, 0x63, (byte) 0xDD};

    /** Paper decodes the PROXY header behind the interceptor, so it gets the header at once and the rest later. */
    @Test
    void handsAProxyHeaderToTheServerAndThenNegotiates() throws Exception {
        for (byte[] header : new byte[][] {PROXY_V1, PROXY_V2}) {
            setUp();
            outcomes.clear();
            open(true);
            byte[] login = concat(handshake(CURRENT_PROTOCOL, "example.org", 2), loginStart());
            send(concat(header, login));
            assertArrayEquals(header, sink.bytes.toByteArray(), "only the header before the negotiation ends");

            negotiate();

            assertEquals(List.of(Outcome.UPGRADED), outcomes);
            assertArrayEquals(concat(header, login), sink.bytes.toByteArray());
            channel.finishAndReleaseAll();
        }
    }

    @Test
    void waitsForAProxyHeaderThatArrivesOneByteAtATime() throws Exception {
        for (byte[] header : new byte[][] {PROXY_V1, PROXY_V2}) {
            setUp();
            outcomes.clear();
            open(true);
            byte[] login = concat(handshake(CURRENT_PROTOCOL, "example.org", 2), loginStart());
            for (byte b : concat(header, login)) {
                send(new byte[] {b});
            }
            assertArrayEquals(header, sink.bytes.toByteArray());

            negotiate();

            assertEquals(List.of(Outcome.UPGRADED), outcomes);
            channel.finishAndReleaseAll();
        }
    }

    /** A handshake can start with the same byte as a version 2 header (a frame of 13) or version 1 (80, 'P'). */
    @Test
    void aHandshakeThatStartsLikeAProxyHeaderIsStillAHandshake() throws Exception {
        for (String host : new String[] {"a.test", "a".repeat(73)}) {
            setUp();
            outcomes.clear();
            open(true);
            byte[] handshake = handshake(CURRENT_PROTOCOL, host, 2);
            assertTrue(handshake[0] == 0x0D || handshake[0] == 'P', "first byte " + handshake[0]);
            for (byte b : concat(handshake, loginStart())) {
                send(new byte[] {b});
            }
            assertEquals(0, sink.bytes.size());

            negotiate();

            assertEquals(List.of(Outcome.UPGRADED), outcomes);
            channel.finishAndReleaseAll();
        }
    }

    @Test
    void stillRefusesWhatFollowsAProxyHeaderWhenItIsNotALogin() {
        open(true);
        send(concat(PROXY_V2, PROXY_V2));
        assertFalse(channel.isOpen());
        assertEquals(List.of(Outcome.REJECTED), outcomes);
        assertArrayEquals(PROXY_V2, sink.bytes.toByteArray());
    }

    /** Paper decodes the header behind the interceptor, BungeeCord in front of it. */
    @Test
    void namesTheSenderGivenByAProxyHeaderTheServerDecodes() {
        for (byte[] header : new byte[][] {PROXY_V1, PROXY_V2}) {
            for (boolean decoderInFront : new boolean[] {false, true}) {
                open(true);
                String interceptor = channel.pipeline().context(LoginInterceptor.class).name();
                if (decoderInFront) {
                    channel.pipeline().addBefore(interceptor, "haproxy-decoder", new HAProxyMessageDecoder());
                } else {
                    channel.pipeline().addAfter(interceptor, "haproxy-decoder", new HAProxyMessageDecoder());
                }

                send(concat(header, handshake(340, "example.org", 2)));

                assertEquals("/192.0.2.1:50000", LoginInterceptor.peer(channel), "decoder in front: " + decoderInFront);
                channel.finishAndReleaseAll();
            }
        }
    }

    /** Without a decoder the server does not expect the header, so anyone could have written that address. */
    @Test
    void doesNotBelieveAProxyHeaderTheServerDoesNotDecode() {
        open(true);
        send(concat(PROXY_V1, handshake(340, "example.org", 2)));
        assertEquals(String.valueOf(channel.remoteAddress()), LoginInterceptor.peer(channel));
    }

    private void negotiate() throws HandshakeException {
        Request hello = readRequest();
        send(response(hello.messageId(), answer(hello)));
        Request handshakeQuery = readRequest();
        send(response(handshakeQuery.messageId(), answer(handshakeQuery)));
    }

    // --- the negotiation ---------------------------------------------------------------------------------------

    @Test
    void upgradesAClientThatSupportsEncryptionAndReleasesTheHeldPackets() throws Exception {
        open(false);
        byte[] handshake = handshake(CURRENT_PROTOCOL, "example.org", 2);
        byte[] login = loginStart();
        send(handshake);
        assertEquals(0, sink.bytes.size(), "the server must not see the handshake while negotiating");
        send(login);
        assertEquals(0, sink.bytes.size());

        Request hello = readRequest();
        assertEquals(LoginTransport.HELLO, hello.identifier());
        send(response(hello.messageId(), answer(hello)));
        Request handshakeQuery = readRequest();
        assertEquals(LoginTransport.HANDSHAKE, handshakeQuery.identifier());
        assertTrue(handshakeQuery.messageId() != hello.messageId());
        send(response(handshakeQuery.messageId(), answer(handshakeQuery)));

        assertEquals(List.of(Outcome.UPGRADED), outcomes);
        assertTrue(layerInstalled());
        assertFalse(interceptorPresent());
        assertArrayEquals(concat(handshake, login), sink.bytes.toByteArray());
        assertTrue(channel.isOpen());
    }

    @Test
    void acceptsTransferLogins() throws Exception {
        open(false);
        send(concat(handshake(CURRENT_PROTOCOL, "example.org", 3), loginStart()));
        assertEquals(LoginTransport.HELLO, readRequest().identifier());
    }

    @Test
    void worksWhenTheClientSendsOneByteAtATime() throws Exception {
        open(false);
        for (byte b : concat(handshake(CURRENT_PROTOCOL, "example.org", 2), loginStart())) {
            send(new byte[] {b});
        }
        Request hello = readRequest();
        byte[] reply = response(hello.messageId(), answer(hello));
        for (byte b : reply) {
            send(new byte[] {b});
        }
        Request handshakeQuery = readRequest();
        send(response(handshakeQuery.messageId(), answer(handshakeQuery)));
        assertEquals(List.of(Outcome.UPGRADED), outcomes);
    }

    @Test
    void continuesAsVanillaWhenTheClientDoesNotUnderstand() {
        open(false);
        byte[] bytes = concat(handshake(CURRENT_PROTOCOL, "example.org", 2), loginStart());
        send(bytes);
        Request hello = readRequest();
        send(response(hello.messageId(), null));
        assertEquals(List.of(Outcome.VANILLA), outcomes);
        assertArrayEquals(bytes, sink.bytes.toByteArray());
        assertFalse(layerInstalled());
        assertFalse(interceptorPresent());
        assertTrue(channel.isOpen());
    }

    @Test
    void refusesClientsWithoutSupportWhenRequired() {
        open(true);
        send(concat(handshake(CURRENT_PROTOCOL, "example.org", 2), loginStart()));
        Request hello = readRequest();
        send(response(hello.messageId(), null));
        assertEquals(List.of(Outcome.REJECTED), outcomes);
        assertTrue(readDisconnect().contains(LoginNegotiation.REQUIRED_MESSAGE));
        assertEquals(0, sink.bytes.size(), "a refused client must never reach the server");
        assertFalse(channel.isOpen());
    }

    @Test
    void refusesAResponseFollowedByMoreData() throws Exception {
        open(false);
        send(concat(handshake(CURRENT_PROTOCOL, "example.org", 2), loginStart()));
        Request hello = readRequest();
        send(concat(response(hello.messageId(), answer(hello)), new byte[] {0x01, 0x02}));
        assertEquals(List.of(Outcome.REJECTED), outcomes);
        assertEquals(0, sink.bytes.size());
        assertFalse(channel.isOpen());
    }

    @Test
    void refusesPlaintextSmuggledBehindTheFinalResponse() throws Exception {
        open(false);
        send(concat(handshake(CURRENT_PROTOCOL, "example.org", 2), loginStart()));
        Request hello = readRequest();
        send(response(hello.messageId(), answer(hello)));
        Request handshakeQuery = readRequest();
        send(concat(response(handshakeQuery.messageId(), answer(handshakeQuery)), loginStart()));
        assertEquals(List.of(Outcome.REJECTED), outcomes);
        assertFalse(layerInstalled());
        assertEquals(0, sink.bytes.size());
        assertFalse(channel.isOpen());
    }

    @Test
    void refusesAResponseWithTheWrongMessageId() throws Exception {
        open(false);
        send(concat(handshake(CURRENT_PROTOCOL, "example.org", 2), loginStart()));
        Request hello = readRequest();
        send(response(hello.messageId() + 7, answer(hello)));
        assertEquals(List.of(Outcome.REJECTED), outcomes);
        assertFalse(channel.isOpen());
    }

    @Test
    void refusesAnyOtherPacketDuringTheNegotiation() {
        open(false);
        send(concat(handshake(CURRENT_PROTOCOL, "example.org", 2), loginStart()));
        readRequest();
        send(frame(new byte[] {0x01, 0x00}));
        assertEquals(List.of(Outcome.REJECTED), outcomes);
        assertEquals(0, sink.bytes.size());
        assertFalse(channel.isOpen());
    }

    @Test
    void refusesAClientThatNeverAnswers() {
        open(false);
        send(concat(handshake(CURRENT_PROTOCOL, "example.org", 2), loginStart()));
        readRequest();
        channel.advanceTimeBy(LoginInterceptor.TIMEOUT_SECONDS + 1, TimeUnit.SECONDS);
        channel.runScheduledPendingTasks();
        assertEquals(List.of(Outcome.REJECTED), outcomes);
        assertEquals(0, sink.bytes.size());
        assertFalse(channel.isOpen());
    }

    @Test
    void refusesDataAfterLoginStart() {
        open(false);
        send(concat(handshake(CURRENT_PROTOCOL, "example.org", 2), loginStart(), new byte[] {0x01, 0x00}));
        // Not a login we understand: the server decides when encryption is not required.
        assertEquals(0, outcomes.stream().filter(o -> o == Outcome.UPGRADED).count());
        assertFalse(layerInstalled());
    }

    // --- bytes the parser does not understand ------------------------------------------------------------------

    @Test
    void passesUnrecognisedBytesToTheServerWhenEncryptionIsOptional() {
        open(false);
        byte[] garbage = {0x03, 0x7f, 0x7f, 0x7f};
        send(garbage);
        assertArrayEquals(garbage, sink.bytes.toByteArray());
        assertFalse(interceptorPresent());
        assertTrue(channel.isOpen());
    }

    @Test
    void dropsUnrecognisedBytesWhenEncryptionIsRequired() {
        open(true);
        send(new byte[] {0x03, 0x7f, 0x7f, 0x7f});
        assertEquals(0, sink.bytes.size());
        assertEquals(List.of(Outcome.REJECTED), outcomes);
        assertFalse(channel.isOpen());
    }

    @Test
    void treatsAnOversizedFirstFrameAsUnrecognised() {
        open(true);
        send(new byte[] {(byte) 0xff, (byte) 0xff, 0x7f});
        assertEquals(0, sink.bytes.size());
        assertFalse(channel.isOpen());
    }

    @Test
    void treatsAHandshakeWithTrailingBytesAsUnrecognised() {
        open(true);
        byte[] handshake = handshake(CURRENT_PROTOCOL, "example.org", 2);
        byte[] padded = Arrays.copyOf(handshake, handshake.length + 1);
        padded[0] = (byte) (padded[0] + 1);
        send(padded);
        assertEquals(0, sink.bytes.size());
        assertFalse(channel.isOpen());
    }

    @Test
    void refusesALoginWhoseSecondPacketIsNotLoginStart() {
        open(true);
        send(concat(handshake(CURRENT_PROTOCOL, "example.org", 2), frame(new byte[] {0x05, 0x00})));
        assertEquals(0, sink.bytes.size());
        assertFalse(channel.isOpen());
    }

    // --- after a refusal ----------------------------------------------------------------------------------------

    /** The connection of a refusal does not close at once; this one never does. */
    private void keepOpenAfterRefusals() {
        channel.pipeline().addFirst(new ChannelOutboundHandlerAdapter() {
            @Override
            public void close(ChannelHandlerContext ctx, ChannelPromise promise) {
            }
        });
    }

    @Test
    void dropsWhatArrivesAfterADisconnectedRefusal() {
        open(true);
        keepOpenAfterRefusals();
        send(handshake(340, "example.org", 2));
        ByteBuf late = Unpooled.wrappedBuffer(concat(handshake(CURRENT_PROTOCOL, "example.org", 2), loginStart()));
        channel.writeInbound(late);
        assertEquals(0, sink.bytes.size());
        assertEquals(0, late.refCnt());
        assertEquals(List.of(Outcome.REJECTED), outcomes);
    }

    @Test
    void dropsWhatArrivesAfterASilentRefusal() {
        open(true);
        keepOpenAfterRefusals();
        send(new byte[] {0x03, 0x7f, 0x7f, 0x7f});
        send(concat(handshake(CURRENT_PROTOCOL, "example.org", 2), loginStart()));
        assertEquals(0, sink.bytes.size());
        assertEquals(List.of(Outcome.REJECTED), outcomes);
    }

    // --- failures of the negotiation itself ---------------------------------------------------------------------

    @Test
    void refusesWhenTheNegotiatorCannotBeCreatedAndEncryptionIsRequired() {
        sink = new Sink();
        channel = new EmbeddedChannel(new LoginInterceptor(() -> {
            throw new IllegalStateException("no keys");
        }, true, (outcome, detail) -> outcomes.add(outcome)), sink);
        send(concat(handshake(CURRENT_PROTOCOL, "example.org", 2), loginStart()));
        assertEquals(List.of(Outcome.REJECTED), outcomes);
        assertEquals(0, sink.bytes.size());
        assertFalse(channel.isOpen());
    }

    @Test
    void letsVanillaThroughWhenTheNegotiatorCannotBeCreatedAndEncryptionIsOptional() {
        sink = new Sink();
        channel = new EmbeddedChannel(new LoginInterceptor(() -> {
            throw new IllegalStateException("no keys");
        }, false, (outcome, detail) -> outcomes.add(outcome)), sink);
        byte[] bytes = concat(handshake(CURRENT_PROTOCOL, "example.org", 2), loginStart());
        send(bytes);
        assertEquals(List.of(Outcome.VANILLA), outcomes);
        assertArrayEquals(bytes, sink.bytes.toByteArray());
    }

    @Test
    void releasesBuffersWhenTheChannelClosesMidNegotiation() {
        open(false);
        send(concat(handshake(CURRENT_PROTOCOL, "example.org", 2), loginStart()));
        channel.close();
        assertEquals(0, sink.bytes.size());
    }
}
