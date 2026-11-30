package dev.cryptpacket.core.netty;

import dev.cryptpacket.core.record.RecordCipher;
import io.netty.channel.ChannelPipeline;

/** Installs the record layer at the head of a pipeline, outside any existing handlers. */
public final class RecordLayer {

    public static final String DECODER_NAME = "cryptpacket-decoder";
    public static final String ENCODER_NAME = "cryptpacket-encoder";

    private RecordLayer() {
    }

    public static void installDecoder(ChannelPipeline pipeline, RecordCipher cipher) {
        pipeline.addFirst(DECODER_NAME, new RecordDecoder(cipher));
    }

    public static void installEncoder(ChannelPipeline pipeline, RecordCipher cipher) {
        pipeline.addFirst(ENCODER_NAME, new RecordEncoder(cipher));
    }

    public static void install(ChannelPipeline pipeline, RecordCipher cipher) {
        installDecoder(pipeline, cipher);
        installEncoder(pipeline, cipher);
    }
}
