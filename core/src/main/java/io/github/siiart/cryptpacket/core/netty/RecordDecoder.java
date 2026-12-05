package io.github.siiart.cryptpacket.core.netty;

import io.github.siiart.cryptpacket.core.record.RecordCipher;
import io.netty.buffer.ByteBuf;
import io.netty.channel.ChannelHandlerContext;
import io.netty.handler.codec.ByteToMessageDecoder;
import io.netty.handler.codec.CorruptedFrameException;
import java.util.List;

/** Reads {@code u16 length || sealed record} frames and emits the opened plaintext. */
public final class RecordDecoder extends ByteToMessageDecoder {

    private final RecordCipher cipher;
    private boolean failed;

    public RecordDecoder(RecordCipher cipher) {
        this.cipher = cipher;
    }

    @Override
    protected void decode(ChannelHandlerContext ctx, ByteBuf in, List<Object> out) {
        if (failed) {
            in.skipBytes(in.readableBytes());
            return;
        }
        try {
            decodeRecord(ctx, in, out);
        } catch (RuntimeException e) {
            failed = true;
            in.skipBytes(in.readableBytes());
            ctx.close();
            throw e;
        }
    }

    private void decodeRecord(ChannelHandlerContext ctx, ByteBuf in, List<Object> out) {
        if (in.readableBytes() < 2) {
            return;
        }
        int length = in.getUnsignedShort(in.readerIndex());
        if (length <= cipher.overhead()) {
            throw new CorruptedFrameException("record too short: " + length);
        }
        if (in.readableBytes() < 2 + length) {
            return;
        }
        in.skipBytes(2);
        Scratch scratch = Scratch.current();
        in.readBytes(scratch.record, 0, length);
        int opened = cipher.open(scratch.record, length, scratch.plaintext);
        // Direct, because the handlers behind this one would otherwise copy it into a direct buffer themselves.
        out.add(ctx.alloc().directBuffer(opened).writeBytes(scratch.plaintext, 0, opened));
    }

    @Override
    public void exceptionCaught(ChannelHandlerContext ctx, Throwable cause) {
        ctx.fireExceptionCaught(cause);
        ctx.close();
    }
}
