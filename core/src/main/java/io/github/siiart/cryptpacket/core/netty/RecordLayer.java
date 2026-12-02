package io.github.siiart.cryptpacket.core.netty;

import io.github.siiart.cryptpacket.core.HandshakeException;
import io.github.siiart.cryptpacket.core.HandshakeException.Reason;
import io.github.siiart.cryptpacket.core.record.RecordCipher;
import io.netty.buffer.ByteBuf;
import io.netty.channel.ChannelHandler;
import io.netty.channel.ChannelPipeline;
import io.netty.util.AttributeKey;
import io.netty.handler.codec.ByteToMessageDecoder;
import java.lang.reflect.Method;
import java.util.Map;

/** Installs the record layer at the head of a pipeline, outside any existing handlers. */
public final class RecordLayer {

    public static final String DECODER_NAME = "cryptpacket-decoder";
    public static final String ENCODER_NAME = "cryptpacket-encoder";

    /** Set on a channel by the client once the layer is installed; the id of the negotiated suite. */
    public static final AttributeKey<String> SUITE = AttributeKey.valueOf("cryptpacket.suite");

    private RecordLayer() {
    }

    public static void installDecoder(ChannelPipeline pipeline, RecordCipher cipher) {
        pipeline.addFirst(DECODER_NAME, new RecordDecoder(cipher));
    }

    public static void installEncoder(ChannelPipeline pipeline, RecordCipher cipher) {
        pipeline.addFirst(ENCODER_NAME, new RecordEncoder(cipher));
    }

    /**
     * Installs an encoder that leaves the next outbound write in plaintext and seals everything after it.
     * Used by the client, whose final handshake response must be sent before the layer starts.
     */
    public static void installEncoderAfterNextWrite(ChannelPipeline pipeline, RecordCipher cipher) {
        pipeline.addFirst(ENCODER_NAME, new DeferredEncoder(cipher));
    }

    public static void install(ChannelPipeline pipeline, RecordCipher cipher) {
        installDecoder(pipeline, cipher);
        installEncoder(pipeline, cipher);
    }

    /**
     * Fails if any frame decoder in the pipeline still holds unconsumed bytes. Such bytes arrived before the
     * layer was installed, so they would bypass it and be processed as plaintext.
     */
    public static void requireNoPendingInput(ChannelPipeline pipeline) throws HandshakeException {
        try {
            for (Map.Entry<String, ChannelHandler> entry : pipeline) {
                if (entry.getValue() instanceof ByteToMessageDecoder decoder && pendingBytes(decoder) > 0) {
                    throw new HandshakeException(Reason.PROTOCOL_VIOLATION,
                            "plaintext followed the handshake in " + entry.getKey());
                }
            }
        } catch (ReflectiveOperationException | RuntimeException e) {
            throw new HandshakeException(Reason.INTERNAL, "cannot inspect pending input", e);
        }
    }

    private static int pendingBytes(ByteToMessageDecoder decoder) throws ReflectiveOperationException {
        Method internal = ByteToMessageDecoder.class.getDeclaredMethod("internalBuffer");
        internal.setAccessible(true);
        return ((ByteBuf) internal.invoke(decoder)).readableBytes();
    }
}
