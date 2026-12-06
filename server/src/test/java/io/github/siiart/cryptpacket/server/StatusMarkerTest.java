package io.github.siiart.cryptpacket.server;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.netty.buffer.ByteBuf;
import io.netty.buffer.ByteBufUtil;
import io.netty.buffer.Unpooled;
import io.netty.channel.ChannelFuture;
import io.netty.channel.embedded.EmbeddedChannel;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

class StatusMarkerTest {

    private static final String STATUS = "{\"version\":{\"name\":\"x\",\"protocol\":1},\"description\":\"hi\"}";
    private static final String MARKED = "{\"cryptpacket\":{\"keys\":[\"SHA256:a+b/c=\",\"SHA256:d\"]},"
            + "\"version\":{\"name\":\"x\",\"protocol\":1},\"description\":\"hi\"}";

    private final EmbeddedChannel channel =
            new EmbeddedChannel(new StatusMarker(List.of("SHA256:a+b/c=", "SHA256:d", "SHA256:a+b/c=")));

    @AfterEach
    void tearDown() {
        channel.finishAndReleaseAll();
    }

    private static void varInt(ByteArrayOutputStream out, int value) {
        while ((value & ~0x7f) != 0) {
            out.write((value & 0x7f) | 0x80);
            value >>>= 7;
        }
        out.write(value);
    }

    /** A framed status response, as the server's own encoders produce it. */
    private static byte[] response(String json) {
        byte[] text = json.getBytes(StandardCharsets.UTF_8);
        ByteArrayOutputStream body = new ByteArrayOutputStream();
        varInt(body, 0);
        varInt(body, text.length);
        body.writeBytes(text);
        ByteArrayOutputStream frame = new ByteArrayOutputStream();
        varInt(frame, body.size());
        frame.writeBytes(body.toByteArray());
        return frame.toByteArray();
    }

    private ChannelFuture write(byte[] bytes) {
        return channel.writeAndFlush(Unpooled.wrappedBuffer(bytes));
    }

    private byte[] sent() {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ByteBuf buffer;
        while ((buffer = channel.readOutbound()) != null) {
            out.writeBytes(ByteBufUtil.getBytes(buffer));
            buffer.release();
        }
        return out.toByteArray();
    }

    private boolean present() {
        return channel.pipeline().get(StatusMarker.class) != null;
    }

    @Test
    void addsEachKeyOnceToTheStatusResponseAndLeaves() {
        ChannelFuture written = write(response(STATUS));
        assertArrayEquals(response(MARKED), sent());
        assertTrue(written.isSuccess());
        assertTrue(!present());
    }

    @Test
    void touchesOnlyTheFirstResponse() {
        write(response(STATUS));
        sent();
        write(response(STATUS));
        assertArrayEquals(response(STATUS), sent());
    }

    /** BungeeCord and Velocity may write the length and the packet separately. */
    @Test
    void joinsAResponseWrittenInPieces() {
        byte[] bytes = response(STATUS);
        for (int split = 1; split < 6; split++) {
            EmbeddedChannel pieces = new EmbeddedChannel(new StatusMarker(List.of("SHA256:a+b/c=", "SHA256:d")));
            ChannelFuture first = pieces.write(Unpooled.wrappedBuffer(Arrays.copyOfRange(bytes, 0, split)));
            assertNull(pieces.readOutbound(), "nothing goes out before the frame is complete");
            ChannelFuture second = pieces.writeAndFlush(Unpooled.wrappedBuffer(
                    Arrays.copyOfRange(bytes, split, bytes.length)));
            ByteBuf out = pieces.readOutbound();
            assertArrayEquals(response(MARKED), ByteBufUtil.getBytes(out), "split at " + split);
            out.release();
            assertTrue(first.isSuccess() && second.isSuccess());
            pieces.finishAndReleaseAll();
        }
    }

    @Test
    void passesAnythingThatIsNotAStatusResponse() {
        byte[][] others = {
            {0x09, 0x01, 0, 0, 0, 0, 0, 0, 0, 7}, // a pong
            {(byte) 0xFF, 0x00, 0x23, 0x00, (byte) 0xA7, 0x00, 0x31}, // the answer to a legacy ping
            {(byte) 0xff, (byte) 0xff, (byte) 0xff, (byte) 0xff, (byte) 0xff, 0x01}, // no length
            response("[]"),
            response("{}"),
        };
        for (byte[] other : others) {
            EmbeddedChannel plain = new EmbeddedChannel(new StatusMarker(List.of("SHA256:d")));
            plain.writeAndFlush(Unpooled.wrappedBuffer(other));
            ByteBuf out = plain.readOutbound();
            assertArrayEquals(other, ByteBufUtil.getBytes(out));
            out.release();
            assertNull(plain.pipeline().get(StatusMarker.class));
            plain.finishAndReleaseAll();
        }
    }

    /** Clients read no more than 32767 characters; a mark must not break a ping that worked. */
    @Test
    void leavesAResponseThatHasNoRoomForTheMark() {
        String full = "{\"description\":\"" + "a".repeat(32767 - 18) + "\"}";
        assertEquals(32767, full.length());
        write(response(full));
        assertArrayEquals(response(full), sent());
    }

    @Test
    void sendsWhatItHeldWhenTheConnectionIsClosed() {
        byte[] half = Arrays.copyOf(response(STATUS), 10);
        channel.write(Unpooled.wrappedBuffer(half));
        channel.close();
        assertArrayEquals(half, sent());
    }

    @Test
    void releasesWhatItHeldWhenItIsRemoved() {
        ByteBuf part = Unpooled.wrappedBuffer(Arrays.copyOf(response(STATUS), 10));
        ChannelFuture written = channel.write(part);
        channel.pipeline().remove(StatusMarker.class);
        assertEquals(0, part.refCnt());
        assertTrue(written.isDone());
    }

    @Test
    void acceptsAVoidPromise() {
        channel.writeAndFlush(Unpooled.wrappedBuffer(response(STATUS)), channel.voidPromise());
        assertArrayEquals(response(MARKED), sent());
    }
}
