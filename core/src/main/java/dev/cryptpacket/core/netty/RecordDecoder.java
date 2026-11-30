package dev.cryptpacket.core.netty;

import dev.cryptpacket.core.record.RecordCipher;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import io.netty.channel.ChannelHandlerContext;
import io.netty.handler.codec.ByteToMessageDecoder;
import io.netty.handler.codec.CorruptedFrameException;
import java.util.List;

/** Reads {@code u16 length || sealed record} frames and emits the opened plaintext. */
public final class RecordDecoder extends ByteToMessageDecoder {

    private final RecordCipher cipher;

    public RecordDecoder(RecordCipher cipher) {
        this.cipher = cipher;
    }

    @Override
    protected void decode(ChannelHandlerContext ctx, ByteBuf in, List<Object> out) {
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
        byte[] record = new byte[length];
        in.readBytes(record);
        out.add(Unpooled.wrappedBuffer(cipher.open(record)));
    }

    @Override
    public void exceptionCaught(ChannelHandlerContext ctx, Throwable cause) {
        ctx.fireExceptionCaught(cause);
        ctx.close();
    }
}
