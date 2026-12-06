package io.github.siiart.cryptpacket.server;

import io.github.siiart.cryptpacket.core.negotiation.ServerNegotiator;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.ByteBufUtil;
import io.netty.channel.Channel;
import io.netty.channel.ChannelFutureListener;
import io.netty.channel.ChannelHandler;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelInboundHandlerAdapter;
import io.netty.util.AttributeKey;
import io.netty.util.ReferenceCountUtil;
import io.netty.util.concurrent.ScheduledFuture;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * Negotiates CryptPacket on servers that expose no login-phase API (Paper, Spigot, BungeeCord).
 *
 * <p>It sits first in a freshly accepted connection, reads the raw frames itself and holds the Handshake and Login
 * Start packets back. Between them and the real server it sends the {@code cryptpacket:*} login queries as
 * Login Plugin Requests and consumes the Login Plugin Responses, so the server never sees any of it. Once the
 * negotiation ends, the held packets are released unchanged and this handler removes itself.
 *
 * <p>Connections that are not logins (status pings, legacy pings) are passed through untouched; for a status ping a
 * {@link StatusMarker} is left behind that marks the response. Bytes this handler
 * cannot recognise are passed through too, unless encryption is required: then they are refused, because the
 * real server may accept something this parser does not.
 *
 * <p>Behind a load balancer the connection starts with a PROXY protocol header. Paper decodes it in a handler behind
 * this one, so the header is handed on as soon as it is complete and the login is read after it. A server that does
 * not expect the header drops the connection when it sees it, as it would without this handler.
 *
 * <p>The channel's remote address is then the load balancer's. The log names the sender instead, taken from the
 * header as the server's own decoder reads it, so a header sent to a server that expects none is not believed.
 */
public final class LoginInterceptor extends ChannelInboundHandlerAdapter implements LoginTransport {

    public static final String NAME = "cryptpacket-login";

    /** Login Plugin Requests exist since Minecraft 1.13 (protocol 393). */
    static final int MIN_PROTOCOL = 393;
    /** Nothing before the login completes is larger than this; a bigger frame is not a login we understand. */
    static final int MAX_FRAME = 64 * 1024;
    static final long TIMEOUT_SECONDS = 30;

    private static final int HANDSHAKE_ID = 0x00;
    private static final int LOGIN_START_ID = 0x00;
    private static final int LOGIN_PLUGIN_RESPONSE_ID = 0x02;
    private static final int LOGIN_PLUGIN_REQUEST_ID = 0x04;
    private static final int NEXT_STATE_STATUS = 1;
    private static final int NEXT_STATE_LOGIN = 2;
    private static final int NEXT_STATE_TRANSFER = 3;
    private static final int LEGACY_PING = 0xFE;
    private static final int LEGACY_PING_PLUGIN_MESSAGE = 0xFA;
    private static final long INCOMPLETE = -1;
    private static final long INVALID = -2;
    private static final byte[] PROXY_V1_SIGNATURE = "PROXY ".getBytes(StandardCharsets.US_ASCII);
    private static final byte[] PROXY_V2_SIGNATURE =
            "\r\n\r\n\0\r\nQUIT\n".getBytes(StandardCharsets.US_ASCII);
    /** The longest version 1 line, CR LF included, and the fixed part of a version 2 header. */
    private static final int PROXY_V1_MAX = 107;
    private static final int PROXY_V2_FIXED = 16;
    /** Netty's classes, by name: not every server ships them. */
    private static final String PROXY_DECODER = "io.netty.handler.codec.haproxy.HAProxyMessageDecoder";
    private static final String PROXY_MESSAGE = "io.netty.handler.codec.haproxy.HAProxyMessage";
    private static final String SENDER_NAME = "cryptpacket-proxy-sender";
    private static final AttributeKey<String> SENDER = AttributeKey.valueOf(SENDER_NAME);

    /**
     * LEGACY_PING: the server has what may be a short legacy ping, and nothing more may reach it.
     * REJECTED: the connection is closing, and what still arrives is dropped. DONE: the server gets everything.
     */
    private enum State { HANDSHAKE, LOGIN_START, NEGOTIATING, LEGACY_PING, REJECTED, DONE }

    private final Supplier<ServerNegotiator> negotiators;
    private final boolean requireEncryption;
    private final LoginNegotiation.Listener listener;
    private final List<String> statusKeys;

    private ChannelHandlerContext context;
    private State state = State.HANDSHAKE;
    private ByteBuf cumulation;
    private ByteBuf held;
    /** True until the first bytes have shown whether a PROXY protocol header precedes the handshake. */
    private boolean proxyHeaderPossible = true;
    private int pendingMessageId = -1;
    private Consumer<byte[]> pendingResponse;
    private int nextMessageId;
    private ScheduledFuture<?> timeout;

    public LoginInterceptor(Supplier<ServerNegotiator> negotiators, boolean requireEncryption,
            LoginNegotiation.Listener listener) {
        this(negotiators, requireEncryption, listener, List.of());
    }

    /** {@code statusKeys} are shown to clients that ping the server; with none, pings are left alone. */
    public LoginInterceptor(Supplier<ServerNegotiator> negotiators, boolean requireEncryption,
            LoginNegotiation.Listener listener, List<String> statusKeys) {
        this.negotiators = negotiators;
        this.requireEncryption = requireEncryption;
        this.listener = listener;
        this.statusKeys = List.copyOf(statusKeys);
    }

    /** Who is at the other end of {@code channel}, for the log. */
    public static String peer(Channel channel) {
        String sender = channel.attr(SENDER).get();
        return sender != null ? sender : String.valueOf(channel.remoteAddress());
    }

    @Override
    public void handlerAdded(ChannelHandlerContext ctx) {
        context = ctx;
        cumulation = ctx.alloc().buffer();
    }

    @Override
    public void handlerRemoved(ChannelHandlerContext ctx) {
        state = State.DONE;
        cancelTimeout();
        release(cumulation);
        release(held);
        cumulation = null;
        held = null;
        pendingResponse = null;
    }

    @Override
    public void channelRead(ChannelHandlerContext ctx, Object msg) {
        if (state == State.REJECTED) {
            ReferenceCountUtil.release(msg);
            return;
        }
        if (state == State.DONE || !(msg instanceof ByteBuf buffer)) {
            rememberSender(ctx.channel(), msg); // BungeeCord decodes the PROXY header in front of this handler
            ctx.fireChannelRead(msg);
            return;
        }
        if (state == State.LEGACY_PING) {
            buffer.release();
            refuseSilently(ctx, "data after a legacy ping");
            return;
        }
        try {
            cumulation.writeBytes(buffer);
        } finally {
            buffer.release();
        }
        try {
            process(ctx);
        } catch (RuntimeException e) {
            abort("internal error: " + e);
        }
    }

    private void process(ChannelHandlerContext ctx) {
        while (!ended() && cumulation.isReadable()) {
            boolean progressed = switch (state) {
                case HANDSHAKE -> readHandshake(ctx);
                case LOGIN_START -> readLoginStart(ctx);
                case NEGOTIATING -> readResponse();
                case LEGACY_PING, REJECTED, DONE -> false;
            };
            if (!progressed) {
                return;
            }
        }
    }

    // --- Handshake -------------------------------------------------------------------------------------------

    private boolean readHandshake(ChannelHandlerContext ctx) {
        if (proxyHeaderPossible) {
            int header = proxyHeaderLength();
            if (header == INCOMPLETE) {
                return false;
            }
            proxyHeaderPossible = false;
            if (header > 0) {
                watchProxyDecoder(ctx);
                ctx.fireChannelRead(cumulation.readBytes(header));
                return true;
            }
        }
        int start = cumulation.readerIndex();
        if (cumulation.getUnsignedByte(start) == LEGACY_PING && handleLegacyPing(ctx)) {
            return false;
        }
        Frame frame = peekFrame();
        if (frame == null) {
            return false;
        }
        if (frame == Frame.UNRECOGNISED) {
            unrecognised(ctx, "unrecognised first packet");
            return false;
        }
        int[] fields = parseHandshake(frame);
        if (fields == null) {
            unrecognised(ctx, "unrecognised handshake");
            return false;
        }
        int protocol = fields[0];
        int nextState = fields[1];
        if (nextState == NEXT_STATE_STATUS) {
            if (!statusKeys.isEmpty()) {
                // Head side of this handler, so that it stays first and sees the response as it leaves.
                ctx.pipeline().addBefore(ctx.name(), StatusMarker.NAME, new StatusMarker(statusKeys));
            }
            passThrough(ctx);
            return false;
        }
        if (nextState != NEXT_STATE_LOGIN && nextState != NEXT_STATE_TRANSFER) {
            unrecognised(ctx, "unknown next state " + nextState);
            return false;
        }
        if (protocol < MIN_PROTOCOL) {
            if (requireEncryption) {
                reject(LoginNegotiation.REQUIRED_MESSAGE, "client version " + protocol + " cannot encrypt");
            } else {
                passThrough(ctx);
            }
            return false;
        }
        held = ctx.alloc().buffer();
        held.writeBytes(cumulation, start, frame.total);
        cumulation.skipBytes(frame.total);
        state = State.LOGIN_START;
        return true;
    }

    /**
     * Deals with a first byte of FE; false if the bytes are not a legacy server list ping but the length of a frame,
     * as FE 01 is for a Handshake of 254 bytes.
     *
     * <p>A ping of 1.6 is FE 01 FA, which no Handshake starts with. Older pings are FE or FE 01 and nothing else, which
     * cannot be told from the start of such a frame. The server answers those as pings; when encryption is required,
     * this handler stays and closes the connection if anything more arrives, so that nothing can complete a login.
     */
    private boolean handleLegacyPing(ChannelHandlerContext ctx) {
        int start = cumulation.readerIndex();
        int available = cumulation.readableBytes();
        if (available >= 2 && cumulation.getUnsignedByte(start + 1) != 0x01) {
            return false;
        }
        if (available >= 3) {
            if (cumulation.getUnsignedByte(start + 2) != LEGACY_PING_PLUGIN_MESSAGE) {
                return false;
            }
            passThrough(ctx);
        } else if (requireEncryption) {
            state = State.LEGACY_PING;
            ctx.fireChannelRead(cumulation.readBytes(available));
        } else {
            passThrough(ctx);
        }
        return true;
    }

    /**
     * The length of the PROXY protocol header at the start of the connection, 0 if there is none, or INCOMPLETE while
     * more bytes are needed to tell. No handshake begins like either signature: its second byte is the packet id 0.
     */
    private int proxyHeaderLength() {
        int start = cumulation.readerIndex();
        int available = cumulation.readableBytes();
        if (startsLike(PROXY_V2_SIGNATURE)) {
            if (available < PROXY_V2_FIXED) {
                return (int) INCOMPLETE;
            }
            int length = PROXY_V2_FIXED + cumulation.getUnsignedShort(start + PROXY_V2_FIXED - 2);
            return available < length ? (int) INCOMPLETE : length;
        }
        if (startsLike(PROXY_V1_SIGNATURE)) {
            for (int i = PROXY_V1_SIGNATURE.length; i + 1 < Math.min(available, PROXY_V1_MAX); i++) {
                if (cumulation.getByte(start + i) == '\r' && cumulation.getByte(start + i + 1) == '\n') {
                    return i + 2;
                }
            }
            return available < PROXY_V1_MAX ? (int) INCOMPLETE : 0;
        }
        return 0;
    }

    /** True when the bytes received so far agree with the signature, as far as both reach. */
    private boolean startsLike(byte[] signature) {
        for (int i = 0; i < Math.min(signature.length, cumulation.readableBytes()); i++) {
            if (cumulation.getByte(cumulation.readerIndex() + i) != signature[i]) {
                return false;
            }
        }
        return true;
    }

    /** Reads the sender from the PROXY header decoder behind this handler, as Paper installs it. */
    private static void watchProxyDecoder(ChannelHandlerContext ctx) {
        for (Map.Entry<String, ChannelHandler> entry : ctx.pipeline()) {
            if (entry.getValue().getClass().getName().equals(PROXY_DECODER)) {
                ctx.pipeline().addAfter(entry.getKey(), SENDER_NAME, new ChannelInboundHandlerAdapter() {
                    @Override
                    public void channelRead(ChannelHandlerContext probe, Object msg) {
                        rememberSender(probe.channel(), msg);
                        probe.pipeline().remove(this);
                        probe.fireChannelRead(msg);
                    }
                });
                return;
            }
        }
    }

    private static void rememberSender(Channel channel, Object msg) {
        if (!msg.getClass().getName().equals(PROXY_MESSAGE)) {
            return;
        }
        try {
            Object address = msg.getClass().getMethod("sourceAddress").invoke(msg);
            Object port = msg.getClass().getMethod("sourcePort").invoke(msg);
            if (address != null) { // null for the load balancer's own health checks
                channel.attr(SENDER).set("/" + address + ":" + port);
            }
        } catch (ReflectiveOperationException e) {
            // the log then names the load balancer
        }
    }

    /** Returns {protocol, nextState}, or null when the frame is not a well-formed Handshake. */
    private int[] parseHandshake(Frame frame) {
        int index = frame.bodyStart;
        long id = peekVarInt(cumulation, index, frame.end);
        if (id < 0 || value(id) != HANDSHAKE_ID) {
            return null;
        }
        index += length(id);
        long protocol = peekSignedVarInt(cumulation, index, frame.end);
        if (protocol < 0) {
            return null;
        }
        index += length(protocol);
        long addressLength = peekVarInt(cumulation, index, frame.end);
        if (addressLength < 0) {
            return null;
        }
        index += length(addressLength);
        long afterAddress = (long) index + value(addressLength) + 2;
        if (afterAddress > frame.end) {
            return null;
        }
        index = (int) afterAddress;
        long nextState = peekVarInt(cumulation, index, frame.end);
        if (nextState < 0 || index + length(nextState) != frame.end) {
            return null;
        }
        return new int[] {value(protocol), value(nextState)};
    }

    // --- Login Start -----------------------------------------------------------------------------------------

    private boolean readLoginStart(ChannelHandlerContext ctx) {
        int start = cumulation.readerIndex();
        Frame frame = peekFrame();
        if (frame == null) {
            return false;
        }
        long id = frame == Frame.UNRECOGNISED ? INVALID : peekVarInt(cumulation, frame.bodyStart, frame.end);
        if (id < 0 || value(id) != LOGIN_START_ID) {
            unrecognised(ctx, "expected Login Start");
            return false;
        }
        if (cumulation.readerIndex() + frame.total != cumulation.writerIndex()) {
            unrecognised(ctx, "data after Login Start");
            return false;
        }
        held.writeBytes(cumulation, start, frame.total);
        cumulation.skipBytes(frame.total);
        state = State.NEGOTIATING;
        timeout = ctx.executor().schedule(() -> abort("timed out"), TIMEOUT_SECONDS, TimeUnit.SECONDS);
        ServerNegotiator negotiator;
        try {
            negotiator = negotiators.get();
        } catch (RuntimeException e) {
            finish(requireEncryption ? LoginNegotiation.Outcome.REJECTED : LoginNegotiation.Outcome.VANILLA,
                    "no negotiator: " + e, LoginNegotiation.FAILED_MESSAGE);
            return false;
        }
        new LoginNegotiation(negotiator, this, requireEncryption, this::onOutcome).start();
        return false;
    }

    // --- Login Plugin Response -------------------------------------------------------------------------------

    private boolean readResponse() {
        Frame frame = peekFrame();
        if (frame == null) {
            return false;
        }
        long id = frame == Frame.UNRECOGNISED ? INVALID : peekVarInt(cumulation, frame.bodyStart, frame.end);
        if (id < 0 || value(id) != LOGIN_PLUGIN_RESPONSE_ID) {
            abort("unexpected packet during negotiation");
            return false;
        }
        int index = frame.bodyStart + length(id);
        long messageId = peekVarInt(cumulation, index, frame.end);
        if (messageId < 0 || index + length(messageId) >= frame.end) {
            abort("malformed Login Plugin Response");
            return false;
        }
        index += length(messageId);
        int successful = cumulation.getUnsignedByte(index++);
        if (successful > 1) {
            abort("malformed Login Plugin Response");
            return false;
        }
        if (cumulation.readerIndex() + frame.total != cumulation.writerIndex()) {
            abort("data after the handshake response");
            return false;
        }
        if (pendingResponse == null || value(messageId) != pendingMessageId) {
            abort("unexpected Login Plugin Response");
            return false;
        }
        byte[] payload = successful == 1 ? ByteBufUtil.getBytes(cumulation, index, frame.end - index) : null;
        Consumer<byte[]> callback = pendingResponse;
        pendingResponse = null;
        cumulation.skipBytes(frame.total);
        callback.accept(payload);
        return true;
    }

    // --- LoginTransport --------------------------------------------------------------------------------------

    @Override
    public void query(String channel, byte[] payload, Consumer<byte[]> response) {
        int messageId = nextMessageId++;
        pendingMessageId = messageId;
        pendingResponse = response;
        byte[] name = channel.getBytes(StandardCharsets.UTF_8);
        ByteBuf body = context.alloc().buffer(payload.length + name.length + 12);
        writeVarInt(body, LOGIN_PLUGIN_REQUEST_ID);
        writeVarInt(body, messageId);
        writeVarInt(body, name.length);
        body.writeBytes(name);
        body.writeBytes(payload);
        context.writeAndFlush(framed(body));
    }

    @Override
    public Channel channel() {
        return context.channel();
    }

    @Override
    public void disconnect(String reason) {
        ByteBuf packet = LoginDisconnect.encode(reason);
        context.writeAndFlush(framed(packet)).addListener(ChannelFutureListener.CLOSE);
    }

    // --- Outcomes --------------------------------------------------------------------------------------------

    private void onOutcome(LoginNegotiation.Outcome outcome, String detail) {
        if (ended()) {
            return;
        }
        finish(outcome, detail, null);
    }

    /** Ends the interception. VANILLA and UPGRADED release the held packets; REJECTED drops them. */
    private void finish(LoginNegotiation.Outcome outcome, String detail, String disconnectMessage) {
        ChannelHandlerContext ctx = context;
        ByteBuf release = held;
        held = null;
        state = outcome == LoginNegotiation.Outcome.REJECTED ? State.REJECTED : State.DONE;
        cancelTimeout();
        pendingResponse = null;
        if (outcome == LoginNegotiation.Outcome.REJECTED) {
            release(release);
            if (disconnectMessage != null) {
                disconnect(disconnectMessage);
            }
        } else {
            if (release != null) {
                ctx.fireChannelRead(release);
            }
            removeSelf(ctx);
        }
        try {
            listener.onOutcome(outcome, detail);
        } catch (RuntimeException ignored) {
            // a faulty listener must not affect the connection
        }
    }

    /** A protocol violation or timeout while negotiating: the connection is refused. */
    private void abort(String detail) {
        if (ended()) {
            return;
        }
        finish(LoginNegotiation.Outcome.REJECTED, detail, LoginNegotiation.FAILED_MESSAGE);
    }

    private void reject(String playerMessage, String detail) {
        finish(LoginNegotiation.Outcome.REJECTED, detail, playerMessage);
    }

    /** Bytes the parser does not understand: the server decides, unless encryption is required. */
    private void unrecognised(ChannelHandlerContext ctx, String detail) {
        if (requireEncryption) {
            refuseSilently(ctx, detail);
            return;
        }
        passThrough(ctx);
    }

    /** Closes without a reason: the connection state is unknown to the client, so none could be shown. */
    private void refuseSilently(ChannelHandlerContext ctx, String detail) {
        ByteBuf discard = held;
        held = null;
        release(discard);
        state = State.REJECTED;
        cancelTimeout();
        ctx.close();
        try {
            listener.onOutcome(LoginNegotiation.Outcome.REJECTED, detail);
        } catch (RuntimeException ignored) {
            // see finish
        }
    }

    /** Hands everything to the real server and steps aside. */
    private void passThrough(ChannelHandlerContext ctx) {
        state = State.DONE;
        cancelTimeout();
        ByteBuf first = held;
        held = null;
        if (first != null) {
            ctx.fireChannelRead(first);
        }
        if (cumulation.isReadable()) {
            ctx.fireChannelRead(cumulation.readBytes(cumulation.readableBytes()));
        }
        removeSelf(ctx);
    }

    private boolean ended() {
        return state == State.REJECTED || state == State.DONE;
    }

    private void removeSelf(ChannelHandlerContext ctx) {
        if (!ctx.isRemoved()) {
            ctx.pipeline().remove(this);
        }
    }

    private void cancelTimeout() {
        if (timeout != null) {
            timeout.cancel(false);
            timeout = null;
        }
    }

    // --- Frames ----------------------------------------------------------------------------------------------

    /** The next frame in the cumulation, null if it is incomplete, or {@link Frame#UNRECOGNISED}. */
    private Frame peekFrame() {
        int start = cumulation.readerIndex();
        long prefix = peekVarInt(cumulation, start, cumulation.writerIndex());
        if (prefix == INCOMPLETE) {
            return null;
        }
        if (prefix == INVALID || value(prefix) <= 0 || value(prefix) > MAX_FRAME) {
            return Frame.UNRECOGNISED;
        }
        int bodyStart = start + length(prefix);
        int end = bodyStart + value(prefix);
        if (end > cumulation.writerIndex()) {
            return null;
        }
        return new Frame(bodyStart, end, end - start);
    }

    private record Frame(int bodyStart, int end, int total) {
        static final Frame UNRECOGNISED = new Frame(0, 0, 0);
    }

    private ByteBuf framed(ByteBuf body) {
        ByteBuf frame = context.alloc().buffer(body.readableBytes() + 5);
        writeVarInt(frame, body.readableBytes());
        frame.writeBytes(body);
        body.release();
        return frame;
    }

    private static void release(ByteBuf buffer) {
        if (buffer != null) {
            buffer.release();
        }
    }

    /** value in the low 32 bits, the number of bytes read in the high bits; INCOMPLETE or INVALID when it fails. */
    private static long peekVarInt(ByteBuf buffer, int index, int limit) {
        long packed = peekSignedVarInt(buffer, index, limit);
        return packed >= 0 && value(packed) < 0 ? INVALID : packed;
    }

    /**
     * Like {@link #peekVarInt} but accepts negative values. Only the protocol number of a Handshake may be
     * negative: server list pingers send -1 there.
     */
    private static long peekSignedVarInt(ByteBuf buffer, int index, int limit) {
        int value = 0;
        for (int i = 0; i < 5; i++) {
            if (index + i >= limit) {
                return INCOMPLETE;
            }
            byte current = buffer.getByte(index + i);
            value |= (current & 0x7f) << (7 * i);
            if ((current & 0x80) == 0) {
                return ((long) (i + 1) << 32) | (value & 0xFFFFFFFFL);
            }
        }
        return INVALID;
    }

    private static int value(long packed) {
        return (int) packed;
    }

    private static int length(long packed) {
        return (int) (packed >>> 32);
    }

    private static void writeVarInt(ByteBuf buffer, int value) {
        while ((value & ~0x7f) != 0) {
            buffer.writeByte((value & 0x7f) | 0x80);
            value >>>= 7;
        }
        buffer.writeByte(value);
    }
}
