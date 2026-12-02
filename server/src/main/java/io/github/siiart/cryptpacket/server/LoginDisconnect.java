package io.github.siiart.cryptpacket.server;

import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import java.nio.charset.StandardCharsets;

/**
 * Encodes a Login Disconnect packet (state LOGIN, id 0x00, a JSON text component). The packet is stable across all
 * protocol versions and is written before compression or encryption is enabled, so it can be built without
 * Velocity internals.
 */
public final class LoginDisconnect {

    private static final int PACKET_ID = 0x00;

    private LoginDisconnect() {
    }

    /** Returns the unframed packet: packet id followed by the JSON string. The frame encoder adds the length. */
    public static ByteBuf encode(String reason) {
        byte[] json = ("{\"text\":\"" + escape(reason) + "\"}").getBytes(StandardCharsets.UTF_8);
        ByteBuf buffer = Unpooled.buffer(json.length + 6);
        writeVarInt(buffer, PACKET_ID);
        writeVarInt(buffer, json.length);
        buffer.writeBytes(json);
        return buffer;
    }

    private static String escape(String text) {
        StringBuilder out = new StringBuilder(text.length());
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            switch (c) {
                case '"' -> out.append("\\\"");
                case '\\' -> out.append("\\\\");
                default -> {
                    if (c < 0x20) {
                        out.append(String.format("\\u%04x", (int) c));
                    } else {
                        out.append(c);
                    }
                }
            }
        }
        return out.toString();
    }

    private static void writeVarInt(ByteBuf buffer, int value) {
        while ((value & ~0x7f) != 0) {
            buffer.writeByte((value & 0x7f) | 0x80);
            value >>>= 7;
        }
        buffer.writeByte(value);
    }
}
