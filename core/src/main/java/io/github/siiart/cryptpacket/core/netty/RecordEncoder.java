package io.github.siiart.cryptpacket.core.netty;

import io.github.siiart.cryptpacket.core.record.RecordCipher;
import io.netty.buffer.ByteBuf;
import io.netty.channel.ChannelHandlerContext;
import io.netty.handler.codec.MessageToByteEncoder;
import io.netty.handler.codec.UnsupportedMessageTypeException;

/** Seals outbound bytes into {@code u16 length || sealed record} frames. */
public final class RecordEncoder extends MessageToByteEncoder<Object> {

    private static final int MAX_FRAME = 0xffff;

    private final RecordCipher cipher;
    private final int maxPlaintext;

    public RecordEncoder(RecordCipher cipher) {
        this.cipher = cipher;
        this.maxPlaintext = MAX_FRAME - cipher.overhead();
    }

    @Override
    protected void encode(ChannelHandlerContext ctx, Object msg, ByteBuf out) {
        if (!(msg instanceof ByteBuf buf)) {
            throw new UnsupportedMessageTypeException(msg, ByteBuf.class);
        }
        while (buf.isReadable()) {
            byte[] plaintext = new byte[Math.min(maxPlaintext, buf.readableBytes())];
            buf.readBytes(plaintext);
            byte[] record = cipher.seal(plaintext);
            out.writeShort(record.length);
            out.writeBytes(record);
        }
    }
}
