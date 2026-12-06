package io.github.siiart.cryptpacket.core.netty;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.siiart.cryptpacket.core.identity.IdentityKeys;
import io.github.siiart.cryptpacket.core.identity.IdentityAlgorithm;
import io.github.siiart.cryptpacket.core.HandshakeException;
import io.github.siiart.cryptpacket.core.record.RecordCipher;
import io.github.siiart.cryptpacket.core.suite.HandshakeSuite;
import io.github.siiart.cryptpacket.core.suite.NoiseNxSuite;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.ByteBufUtil;
import io.netty.buffer.Unpooled;
import io.netty.channel.embedded.EmbeddedChannel;
import io.netty.handler.codec.DecoderException;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Random;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class RecordLayerTest {

    @Test
    void sealsAndOpensTheStartOfALargerBuffer() {
        byte[] plaintext = new byte[100];
        java.util.Arrays.fill(plaintext, (byte) 7);
        byte[] record = new byte[200];
        byte[] opened = new byte[200];

        int sealed = senderCipher.seal(plaintext, 40, record);
        int length = receiverCipher.open(record, sealed, opened);

        assertEquals(40 + senderCipher.overhead(), sealed);
        assertEquals(40, length);
        assertArrayEquals(java.util.Arrays.copyOf(plaintext, 40), java.util.Arrays.copyOf(opened, length));
    }

    private EmbeddedChannel clientChannel;
    private EmbeddedChannel serverChannel;
    /** A second pair of ciphers that no channel uses. */
    private RecordCipher senderCipher;
    private RecordCipher receiverCipher;

    @BeforeEach
    void setUp() throws HandshakeException {
        NoiseNxSuite suite = new NoiseNxSuite();
        byte[] prologue = "test".getBytes(StandardCharsets.US_ASCII);
        HandshakeSuite.ClientSession client = suite.newClient(prologue);
        HandshakeSuite.ServerSession server = suite.newServer(prologue, IdentityKeys.generate(IdentityAlgorithm.DEFAULT));
        client.receive(server.respond(client.firstMessage()));
        RecordCipher clientCipher = client.transport();
        RecordCipher serverCipher = server.transport();

        clientChannel = new EmbeddedChannel();
        serverChannel = new EmbeddedChannel();
        RecordLayer.install(clientChannel.pipeline(), clientCipher);
        RecordLayer.install(serverChannel.pipeline(), serverCipher);

        HandshakeSuite.ClientSession sender = suite.newClient(prologue);
        HandshakeSuite.ServerSession receiver = suite.newServer(prologue, IdentityKeys.generate(IdentityAlgorithm.DEFAULT));
        sender.receive(receiver.respond(sender.firstMessage()));
        senderCipher = sender.transport();
        receiverCipher = receiver.transport();
    }

    @Test
    void deliversPlaintextAcrossTheLayer() {
        byte[] message = "hello world".getBytes(StandardCharsets.US_ASCII);
        byte[][] frames = sealed(message);

        assertTrue(frames[0].length > message.length);
        for (byte[] frame : frames) {
            serverChannel.writeInbound(Unpooled.wrappedBuffer(frame));
        }
        assertArrayEquals(message, drainInbound(serverChannel));
    }

    /** The handlers behind the layer, such as BungeeCord's framing, copy a buffer that is not direct. */
    @Test
    void deliversPlaintextInDirectBuffers() {
        serverChannel.writeInbound(Unpooled.wrappedBuffer(sealed("hello".getBytes(StandardCharsets.US_ASCII))[0]));

        ByteBuf delivered = serverChannel.readInbound();
        assertTrue(delivered.isDirect());
        delivered.release();
    }

    /** A short record after a long one must carry nothing of the long one. */
    @Test
    void deliversRecordsOfVaryingSizesExactly() {
        Random random = new Random(3);
        for (int size : new int[] {70_000, 1, 65_519, 17, 3000, 2}) {
            byte[] message = new byte[size];
            random.nextBytes(message);
            for (byte[] frame : sealed(message)) {
                serverChannel.writeInbound(Unpooled.wrappedBuffer(frame));
            }
            assertArrayEquals(message, drainInbound(serverChannel), "size " + size);
        }
    }

    /** The suites share the layer, but each cipher has its own rules for writing into a caller's buffer. */
    @Test
    void carriesRecordsSealedWithAesGcm() throws HandshakeException {
        NoiseNxSuite suite = NoiseNxSuite.aesGcm();
        byte[] prologue = "aes".getBytes(StandardCharsets.US_ASCII);
        HandshakeSuite.ClientSession client = suite.newClient(prologue);
        HandshakeSuite.ServerSession server = suite.newServer(prologue, IdentityKeys.generate(IdentityAlgorithm.DEFAULT));
        client.receive(server.respond(client.firstMessage()));
        clientChannel = new EmbeddedChannel();
        serverChannel = new EmbeddedChannel();
        RecordLayer.install(clientChannel.pipeline(), client.transport());
        RecordLayer.install(serverChannel.pipeline(), server.transport());

        Random random = new Random(4);
        for (int size : new int[] {70_000, 1, 3000}) {
            byte[] message = new byte[size];
            random.nextBytes(message);
            for (byte[] frame : sealed(message)) {
                serverChannel.writeInbound(Unpooled.wrappedBuffer(frame));
            }
            assertArrayEquals(message, drainInbound(serverChannel), "size " + size);
        }
    }

    @Test
    void reassemblesFramesDeliveredByteByByte() {
        byte[] message = new byte[3000];
        new Random(1).nextBytes(message);

        for (byte[] frame : sealed(message)) {
            for (byte b : frame) {
                serverChannel.writeInbound(Unpooled.wrappedBuffer(new byte[] {b}));
            }
        }
        assertArrayEquals(message, drainInbound(serverChannel));
    }

    @Test
    void splitsLargeWritesIntoMultipleRecords() {
        byte[] message = new byte[200_000];
        new Random(2).nextBytes(message);

        byte[][] frames = sealed(message);

        int records = 0;
        for (byte[] frame : frames) {
            int offset = 0;
            while (offset < frame.length) {
                int length = ((frame[offset] & 0xff) << 8) | (frame[offset + 1] & 0xff);
                assertTrue(length > 0);
                offset += 2 + length;
                records++;
            }
            assertEquals(frame.length, offset);
            serverChannel.writeInbound(Unpooled.wrappedBuffer(frame));
        }
        assertEquals(4, records);
        assertArrayEquals(message, drainInbound(serverChannel));
    }

    @Test
    void closesTheChannelWhenARecordIsTampered() {
        byte[][] frames = sealed("secret".getBytes(StandardCharsets.US_ASCII));
        frames[0][frames[0].length - 1] ^= 1;

        assertThrows(DecoderException.class, () -> serverChannel.writeInbound(Unpooled.wrappedBuffer(frames[0])));
        assertFalse(serverChannel.isOpen());
    }

    @Test
    void discardsEverythingAfterTheFirstBadRecord() {
        byte[] first = "first".getBytes(StandardCharsets.US_ASCII);
        byte[] second = "second".getBytes(StandardCharsets.US_ASCII);
        byte[] third = "third".getBytes(StandardCharsets.US_ASCII);
        byte[] frame0 = sealed(first)[0];
        byte[] frame1 = sealed(second)[0];
        byte[] frame2 = sealed(third)[0];
        frame1[frame1.length - 1] ^= 1;
        ByteArrayOutputStream joined = new ByteArrayOutputStream();
        joined.writeBytes(frame0);
        joined.writeBytes(frame1);
        joined.writeBytes(frame2);

        assertThrows(DecoderException.class,
                () -> serverChannel.writeInbound(Unpooled.wrappedBuffer(joined.toByteArray())));

        assertArrayEquals(first, drainInbound(serverChannel));
        assertFalse(serverChannel.isOpen());
    }

    @Test
    void rejectsNonByteBufOutboundMessages() {
        assertThrows(Exception.class, () -> clientChannel.writeOutbound("plain"));
        assertNull(clientChannel.readOutbound());
    }

    private byte[][] sealed(byte[] plaintext) {
        clientChannel.writeOutbound(Unpooled.wrappedBuffer(plaintext));
        java.util.List<byte[]> frames = new java.util.ArrayList<>();
        ByteBuf frame;
        while ((frame = clientChannel.readOutbound()) != null) {
            frames.add(ByteBufUtil.getBytes(frame));
            frame.release();
        }
        return frames.toArray(new byte[0][]);
    }

    private static byte[] drainInbound(EmbeddedChannel channel) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ByteBuf buf;
        while ((buf = channel.readInbound()) != null) {
            out.writeBytes(ByteBufUtil.getBytes(buf));
            buf.release();
        }
        return out.toByteArray();
    }

    @Test
    void deferredEncoderLeavesOnlyTheNextWriteInPlaintext() throws HandshakeException {
        NoiseNxSuite suite = new NoiseNxSuite();
        byte[] prologue = "deferred".getBytes(StandardCharsets.US_ASCII);
        HandshakeSuite.ClientSession client = suite.newClient(prologue);
        HandshakeSuite.ServerSession server = suite.newServer(prologue, IdentityKeys.generate(IdentityAlgorithm.DEFAULT));
        client.receive(server.respond(client.firstMessage()));
        EmbeddedChannel channel = new EmbeddedChannel();
        RecordLayer.installEncoderAfterNextWrite(channel.pipeline(), client.transport());

        byte[] first = "response".getBytes(StandardCharsets.US_ASCII);
        byte[] second = "after".getBytes(StandardCharsets.US_ASCII);
        channel.writeOutbound(Unpooled.wrappedBuffer(first));
        channel.writeOutbound(Unpooled.wrappedBuffer(second));

        ByteBuf plain = channel.readOutbound();
        assertArrayEquals(first, ByteBufUtil.getBytes(plain));
        ByteBuf sealed = channel.readOutbound();
        assertTrue(sealed.readableBytes() > second.length);
        assertTrue(channel.pipeline().get(RecordLayer.ENCODER_NAME) instanceof RecordEncoder);
    }

    @Test
    void detectsBytesLeftInAFrameDecoder() throws HandshakeException {
        class Holder extends io.netty.handler.codec.ByteToMessageDecoder {
            @Override
            protected void decode(io.netty.channel.ChannelHandlerContext ctx, ByteBuf in,
                    java.util.List<Object> out) {
            }
        }
        EmbeddedChannel channel = new EmbeddedChannel(new Holder());
        RecordLayer.requireNoPendingInput(channel.pipeline());

        channel.writeInbound(Unpooled.wrappedBuffer(new byte[] {1, 2, 3}));

        HandshakeException e = assertThrows(HandshakeException.class,
                () -> RecordLayer.requireNoPendingInput(channel.pipeline()));
        assertEquals(HandshakeException.Reason.PROTOCOL_VIOLATION, e.reason());
    }
}
