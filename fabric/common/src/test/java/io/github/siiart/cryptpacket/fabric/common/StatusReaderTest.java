package io.github.siiart.cryptpacket.fabric.common;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;

import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import io.netty.channel.embedded.EmbeddedChannel;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class StatusReaderTest {

    private static void varInt(ByteArrayOutputStream out, int value) {
        while ((value & ~0x7f) != 0) {
            out.write((value & 0x7f) | 0x80);
            value >>>= 7;
        }
        out.write(value);
    }

    /** A status response as it leaves the frame splitter: the packet id and a string. */
    private static ByteBuf response(String json) {
        byte[] text = json.getBytes(StandardCharsets.UTF_8);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        varInt(out, 0);
        varInt(out, text.length);
        out.writeBytes(text);
        return Unpooled.wrappedBuffer(out.toByteArray());
    }

    /** Reads one packet and returns what the reader reported; the packet must arrive unchanged. */
    private static List<List<String>> read(ByteBuf packet) {
        List<List<String>> found = new ArrayList<>();
        EmbeddedChannel channel = new EmbeddedChannel(new StatusReader(found::add));
        int readable = packet.readableBytes();
        channel.writeInbound(packet);
        ByteBuf passed = channel.readInbound();
        assertSame(packet, passed);
        assertEquals(readable, passed.readableBytes());
        assertNull(channel.pipeline().get(StatusReader.class), "only the first packet is read");
        passed.release();
        channel.finishAndReleaseAll();
        return found;
    }

    @Test
    void readsTheKeysOfAMarkedResponse() {
        String json = "{\"cryptpacket\":{\"keys\":[\"SHA256:abc\",\"SHA256:d+/=\"]},\"description\":\"x\"}";
        assertEquals(List.of(List.of("SHA256:abc", "SHA256:d+/=")), read(response(json)));
    }

    @Test
    void reportsNothingForAnUnmarkedResponse() {
        assertEquals(List.of(), read(response("{\"description\":\"x\"}")));
    }

    @Test
    void reportsNothingForWhatItCannotRead() {
        for (String json : new String[] {"", "x", "[]", "{\"cryptpacket\":true}", "{\"cryptpacket\":{}}",
            "{\"cryptpacket\":{\"keys\":\"SHA256:abc\"}}"}) {
            assertEquals(List.of(), read(response(json)), json);
        }
        assertEquals(List.of(), read(Unpooled.wrappedBuffer(new byte[] {1, 0, 0}))); // a pong
        assertEquals(List.of(), read(Unpooled.wrappedBuffer(new byte[] {0, 100, 1}))); // cut off
    }

    /** The response comes from anyone: only what looks like a fingerprint is kept, and not too much of it. */
    @Test
    void keepsOnlyPlausibleFingerprintsAndNotManyOfThem() {
        StringBuilder keys = new StringBuilder("1,null,{},\"abc\",\"SHA256:" + "a".repeat(200) + "\"");
        for (int i = 0; i < 40; i++) {
            keys.append(",\"SHA256:").append(i).append('"');
        }
        List<List<String>> found = read(response("{\"cryptpacket\":{\"keys\":[" + keys + "]}}"));
        assertEquals(16, found.get(0).size());
        assertEquals("SHA256:0", found.get(0).get(0));
    }
}
