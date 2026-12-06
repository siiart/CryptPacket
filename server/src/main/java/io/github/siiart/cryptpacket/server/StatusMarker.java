package io.github.siiart.cryptpacket.server;

import io.netty.buffer.ByteBuf;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelOutboundHandlerAdapter;
import io.netty.channel.ChannelPromise;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.stream.Collectors;

/**
 * Tells CryptPacket clients that ping the server that it can encrypt: adds
 * {@code "cryptpacket":{"keys":[...]}} to the JSON of the status response. Other clients ignore members they do not
 * know. The keys are public key fingerprints; the claim proves nothing, and the key is checked when a player joins.
 *
 * <p>It sits first in the pipeline of a status connection and sees the frames as they go out, rewrites the first one
 * if that is a status response, and removes itself. A frame written in several pieces is held until it is complete.
 * Anything it does not recognise, such as the answer to a legacy ping, goes out unchanged.
 */
public final class StatusMarker extends ChannelOutboundHandlerAdapter {

    public static final String NAME = "cryptpacket-status";

    /** Clients read no more characters than this; see the status response packet. */
    private static final int MAX_JSON_CHARS = 32767;
    /** No status response is larger in bytes: UTF-8 needs at most three for each of those characters. */
    private static final int MAX_FRAME = 3 * MAX_JSON_CHARS + 8;
    private static final int INCOMPLETE = -1;
    private static final int INVALID = -2;

    private final String member;
    private final List<ChannelPromise> waiting = new ArrayList<>(2);
    private ByteBuf held;

    public StatusMarker(Collection<String> keys) {
        this.member = "\"cryptpacket\":{\"keys\":[" + new LinkedHashSet<>(keys).stream()
                .map(key -> "\"" + key + "\"")
                .collect(Collectors.joining(",")) + "]}";
    }

    @Override
    public void write(ChannelHandlerContext ctx, Object msg, ChannelPromise promise) {
        if (!(msg instanceof ByteBuf buffer)) {
            finish(ctx, false);
            ctx.write(msg, promise);
            return;
        }
        if (held == null) {
            held = ctx.alloc().buffer(buffer.readableBytes());
        }
        try {
            held.writeBytes(buffer);
        } finally {
            buffer.release();
        }
        waiting.add(promise.unvoid());
        int[] index = {held.readerIndex()};
        int length = readVarInt(held, index, held.writerIndex());
        if (length == INCOMPLETE) {
            return;
        }
        if (length < 2 || length > MAX_FRAME) {
            finish(ctx, false);
        } else if (index[0] >= held.writerIndex()) {
            return;
        } else if (held.getByte(index[0]) != 0) {
            finish(ctx, false); // not a status response
        } else if (held.writerIndex() - index[0] >= length) {
            finish(ctx, true);
        }
    }

    /** Sends what was held, marked if asked and possible, and steps aside. */
    private void finish(ChannelHandlerContext ctx, boolean mark) {
        ByteBuf out = held;
        held = null;
        if (out != null) {
            if (mark) {
                out = marked(ctx, out);
            }
            List<ChannelPromise> done = List.copyOf(waiting);
            waiting.clear();
            ChannelPromise sent = ctx.newPromise();
            sent.addListener(future -> done.forEach(promise -> {
                if (future.isSuccess()) {
                    promise.trySuccess();
                } else {
                    promise.tryFailure(future.cause());
                }
            }));
            ctx.write(out, sent);
        }
        if (!ctx.isRemoved()) {
            ctx.pipeline().remove(this);
        }
    }

    /** The frames with the first one marked, or {@code frames} as they were when it cannot be. */
    private ByteBuf marked(ChannelHandlerContext ctx, ByteBuf frames) {
        int[] index = {frames.readerIndex()};
        int length = readVarInt(frames, index, frames.writerIndex());
        int end = index[0] + length;
        index[0]++; // the packet id
        int textLength = readVarInt(frames, index, end);
        if (textLength < 0 || index[0] + textLength != end) {
            return frames;
        }
        String json = frames.toString(index[0], textLength, StandardCharsets.UTF_8);
        if (!json.startsWith("{") || json.length() <= 2
                || json.length() + member.length() + 1 > MAX_JSON_CHARS) {
            return frames;
        }
        byte[] text = ("{" + member + "," + json.substring(1)).getBytes(StandardCharsets.UTF_8);
        ByteBuf out = ctx.alloc().buffer(text.length + 16);
        writeVarInt(out, 1 + varIntSize(text.length) + text.length);
        out.writeByte(0);
        writeVarInt(out, text.length);
        out.writeBytes(text);
        out.writeBytes(frames, end, frames.writerIndex() - end);
        frames.release();
        return out;
    }

    @Override
    public void close(ChannelHandlerContext ctx, ChannelPromise promise) {
        if (held != null) {
            finish(ctx, false);
            ctx.flush(); // an unflushed write would be dropped by the close
        }
        ctx.close(promise);
    }

    @Override
    public void handlerRemoved(ChannelHandlerContext ctx) {
        if (held == null) {
            return;
        }
        held.release();
        held = null;
        IllegalStateException cause = new IllegalStateException("connection ended before the status response");
        waiting.forEach(promise -> promise.tryFailure(cause));
        waiting.clear();
    }

    /** Reads a VarInt at {@code index[0]} and advances it; INCOMPLETE or INVALID when there is none. */
    private static int readVarInt(ByteBuf buffer, int[] index, int limit) {
        int value = 0;
        for (int i = 0; i < 5; i++) {
            if (index[0] >= limit) {
                return INCOMPLETE;
            }
            byte current = buffer.getByte(index[0]++);
            value |= (current & 0x7f) << (7 * i);
            if (current >= 0) {
                return value < 0 ? INVALID : value;
            }
        }
        return INVALID;
    }

    private static int varIntSize(int value) {
        int size = 1;
        while ((value >>>= 7) != 0) {
            size++;
        }
        return size;
    }

    private static void writeVarInt(ByteBuf buffer, int value) {
        while ((value & ~0x7f) != 0) {
            buffer.writeByte((value & 0x7f) | 0x80);
            value >>>= 7;
        }
        buffer.writeByte(value);
    }
}
