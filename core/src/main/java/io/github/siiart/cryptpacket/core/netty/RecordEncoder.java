package io.github.siiart.cryptpacket.core.netty;

import io.github.siiart.cryptpacket.core.record.RecordCipher;
import io.netty.buffer.ByteBuf;
import io.netty.channel.ChannelHandlerContext;
import io.netty.handler.codec.MessageToByteEncoder;
import io.netty.handler.codec.UnsupportedMessageTypeException;

/** Seals outbound bytes into {@code u16 length || sealed record} frames. */
public final class RecordEncoder extends MessageToByteEncoder<Object> {

    private static final int MAX_FRAME = Scratch.SIZE;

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
        Scratch scratch = Scratch.current();
        while (buf.isReadable()) {
            int length = Math.min(maxPlaintext, buf.readableBytes());
            buf.readBytes(scratch.plaintext, 0, length);
            int sealed = cipher.seal(scratch.plaintext, length, scratch.record);
            out.writeShort(sealed);
            out.writeBytes(scratch.record, 0, sealed);
        }
    }
}
