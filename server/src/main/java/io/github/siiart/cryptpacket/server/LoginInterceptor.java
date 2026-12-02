package io.github.siiart.cryptpacket.server;

import io.github.siiart.cryptpacket.core.negotiation.ServerNegotiator;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.ByteBufUtil;
import io.netty.channel.Channel;
import io.netty.channel.ChannelFutureListener;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelInboundHandlerAdapter;
import io.netty.util.concurrent.ScheduledFuture;
import java.nio.charset.StandardCharsets;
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
 * <p>Connections that are not logins (status pings, legacy pings) are passed through untouched. Bytes this handler
 * cannot recognise are passed through too, unless encryption is required: then they are refused, because the
 * real server may accept something this parser does not.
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
    private static final long INCOMPLETE = -1;
    private static final long INVALID = -2;

    private enum State { HANDSHAKE, LOGIN_START, NEGOTIATING, DONE }

    private final Supplier<ServerNegotiator> negotiators;
    private final boolean requireEncryption;
    private final LoginNegotiation.Listener listener;

    private ChannelHandlerContext context;
    private State state = State.HANDSHAKE;
    private ByteBuf cumulation;
    private ByteBuf held;
    private int pendingMessageId = -1;
    private Consumer<byte[]> pendingResponse;
    private int nextMessageId;
    private ScheduledFuture<?> timeout;

    public LoginInterceptor(Supplier<ServerNegotiator> negotiators, boolean requireEncryption,
            LoginNegotiation.Listener listener) {
        this.negotiators = negotiators;
        this.requireEncryption = requireEncryption;
        this.listener = listener;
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
        if (state == State.DONE || !(msg instanceof ByteBuf buffer)) {
            ctx.fireChannelRead(msg);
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
        while (state != State.DONE && cumulation.isReadable()) {
            boolean progressed = switch (state) {
                case HANDSHAKE -> readHandshake(ctx);
                case LOGIN_START -> readLoginStart(ctx);
                case NEGOTIATING -> readResponse();
                case DONE -> false;
            };
            if (!progressed) {
                return;
            }
        }
    }

    // --- Handshake -------------------------------------------------------------------------------------------

    private boolean readHandshake(ChannelHandlerContext ctx) {
        int start = cumulation.readerIndex();
        if ((cumulation.getUnsignedByte(start)) == LEGACY_PING) {
            passThrough(ctx);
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
        if (state == State.DONE) {
            return;
        }
        finish(outcome, detail, null);
    }

    /** Ends the interception. VANILLA and UPGRADED release the held packets; REJECTED drops them. */
    private void finish(LoginNegotiation.Outcome outcome, String detail, String disconnectMessage) {
        ChannelHandlerContext ctx = context;
        ByteBuf release = held;
        held = null;
        state = State.DONE;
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
        if (state == State.DONE) {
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
            // The reason cannot be shown: the connection state is unknown to the client.
            ByteBuf discard = held;
            held = null;
            release(discard);
            state = State.DONE;
            cancelTimeout();
            ctx.close();
            try {
                listener.onOutcome(LoginNegotiation.Outcome.REJECTED, detail);
            } catch (RuntimeException ignored) {
                // see finish
            }
            return;
        }
        passThrough(ctx);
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
