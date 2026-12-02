package io.github.siiart.cryptpacket.server;

import static org.junit.jupiter.api.Assertions.assertEquals;

import io.netty.buffer.ByteBuf;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;

class LoginDisconnectTest {

    private static String decode(ByteBuf packet) {
        assertEquals(0x00, packet.readUnsignedByte());
        int length = packet.readUnsignedByte();
        assertEquals(length, packet.readableBytes());
        return packet.readCharSequence(length, StandardCharsets.UTF_8).toString();
    }

    @Test
    void encodesAPlainTextComponent() {
        assertEquals("{\"text\":\"Join denied\"}", decode(LoginDisconnect.encode("Join denied")));
    }

    @Test
    void escapesCharactersThatWouldBreakTheJson() {
        assertEquals("{\"text\":\"a\\\"b\\\\c\\u000ad\"}", decode(LoginDisconnect.encode("a\"b\\c\nd")));
    }

    @Test
    void keepsNonAsciiText() {
        String text = "暗号化";
        assertEquals("{\"text\":\"" + text + "\"}", decode(LoginDisconnect.encode(text)));
    }

    @Test
    void usesAMultiByteLengthForLongReasons() {
        ByteBuf packet = LoginDisconnect.encode("x".repeat(200));
        assertEquals(0x00, packet.readUnsignedByte());
        int first = packet.readUnsignedByte();
        int second = packet.readUnsignedByte();
        assertEquals(0x80, first & 0x80);
        assertEquals("{\"text\":\"\"}".length() + 200, (first & 0x7f) | (second << 7));
    }
}
