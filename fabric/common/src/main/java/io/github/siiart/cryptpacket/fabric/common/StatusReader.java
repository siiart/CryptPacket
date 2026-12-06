package io.github.siiart.cryptpacket.fabric.common;

import com.google.gson.JsonElement;
import com.google.gson.JsonParser;
import io.netty.buffer.ByteBuf;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelInboundHandlerAdapter;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/**
 * Reads the CryptPacket mark of a server list ping. It sits behind the frame splitter, looks at the first packet,
 * passes it on unchanged and removes itself.
 *
 * <p>The mark is {@code "cryptpacket":{"keys":[...]}} in the JSON of the status response. It comes from whoever
 * answered the ping and proves nothing.
 */
public final class StatusReader extends ChannelInboundHandlerAdapter {

    public static final String NAME = "cryptpacket-status";

    private static final int MAX_KEYS = 16;
    private static final int MAX_KEY_LENGTH = 64;

    private final Consumer<List<String>> found;

    /** {@code found} is given the key fingerprints of a marked response, and nothing for any other. */
    public StatusReader(Consumer<List<String>> found) {
        this.found = found;
    }

    @Override
    public void channelRead(ChannelHandlerContext ctx, Object msg) {
        ctx.pipeline().remove(this);
        if (msg instanceof ByteBuf buffer) {
            List<String> keys = null;
            try {
                keys = keys(buffer.duplicate());
            } catch (RuntimeException e) {
                // not a response this can read; the game decides what to make of it
            }
            if (keys != null) {
                found.accept(keys);
            }
        }
        ctx.fireChannelRead(msg);
    }

    /** The marked keys, or null when the packet is not a marked status response. */
    private static List<String> keys(ByteBuf packet) {
        if (packet.readByte() != 0) {
            return null;
        }
        int length = 0;
        for (int shift = 0; shift < 35; shift += 7) {
            byte current = packet.readByte();
            length |= (current & 0x7f) << shift;
            if (current >= 0) {
                break;
            }
        }
        if (length < 0 || length > packet.readableBytes()) {
            return null;
        }
        String json = packet.toString(packet.readerIndex(), length, StandardCharsets.UTF_8);
        JsonElement mark = JsonParser.parseString(json).getAsJsonObject().get("cryptpacket");
        if (mark == null) {
            return null;
        }
        List<String> keys = new ArrayList<>();
        for (JsonElement key : mark.getAsJsonObject().getAsJsonArray("keys")) {
            if (key.isJsonPrimitive() && key.getAsJsonPrimitive().isString() && keys.size() < MAX_KEYS) {
                String fingerprint = key.getAsString();
                if (fingerprint.startsWith("SHA256:") && fingerprint.length() <= MAX_KEY_LENGTH) {
                    keys.add(fingerprint);
                }
            }
        }
        return List.copyOf(keys);
    }
}
