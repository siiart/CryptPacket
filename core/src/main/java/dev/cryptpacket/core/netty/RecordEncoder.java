package dev.cryptpacket.core.netty;

import dev.cryptpacket.core.record.RecordCipher;
import io.netty.buffer.ByteBuf;
import io.netty.channel.ChannelHandlerContext;
import io.netty.handler.codec.MessageToByteEncoder;

/** Seals outbound bytes into {@code u16 length || sealed record} frames. */
public final class RecordEncoder extends MessageToByteEncoder<ByteBuf> {

    private static final int MAX_FRAME = 0xffff;

    private final RecordCipher cipher;
    private final int maxPlaintext;

    public RecordEncoder(RecordCipher cipher) {
        this.cipher = cipher;
        this.maxPlaintext = MAX_FRAME - cipher.overhead();
    }

    @Override
    protected void encode(ChannelHandlerContext ctx, ByteBuf msg, ByteBuf out) {
        while (msg.isReadable()) {
            byte[] plaintext = new byte[Math.min(maxPlaintext, msg.readableBytes())];
            msg.readBytes(plaintext);
            byte[] record = cipher.seal(plaintext);
            out.writeShort(record.length);
            out.writeBytes(record);
        }
    }
}
