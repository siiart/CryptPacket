package io.github.siiart.cryptpacket.core.netty;

import io.github.siiart.cryptpacket.core.record.RecordCipher;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelOutboundHandlerAdapter;
import io.netty.channel.ChannelPromise;

/** Passes the next outbound write through unchanged, then replaces itself with a {@link RecordEncoder}. */
final class DeferredEncoder extends ChannelOutboundHandlerAdapter {

    private final RecordCipher cipher;

    DeferredEncoder(RecordCipher cipher) {
        this.cipher = cipher;
    }

    @Override
    public void write(ChannelHandlerContext ctx, Object msg, ChannelPromise promise) throws Exception {
        ctx.write(msg, promise);
        ctx.pipeline().replace(this, RecordLayer.ENCODER_NAME, new RecordEncoder(cipher));
    }
}
