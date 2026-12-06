package io.github.siiart.cryptpacket.core.negotiation;

import io.github.siiart.cryptpacket.core.HandshakeException;
import io.github.siiart.cryptpacket.core.HandshakeException.Reason;
import io.github.siiart.cryptpacket.core.suite.SuiteIds;
import java.io.ByteArrayOutputStream;
import java.nio.BufferUnderflowException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/** Wire format of the login-phase negotiation messages. */
public final class Messages {

    public static final int PROTOCOL_VERSION = 2;

    private static final int MAX_SUITES = 16;
    private static final byte[] PROLOGUE_LABEL = "cryptpacket/1".getBytes(StandardCharsets.US_ASCII);

    private Messages() {
    }

    /** Server hello: protocol version and the offered suites in preference order. */
    public record Hello(int version, List<String> suites) {
    }

    /** Client reply: the chosen suite and the first handshake message. */
    public record Selection(String suite, byte[] handshake) {
    }

    public static byte[] encodeHello(List<String> suites) {
        if (suites.isEmpty() || suites.size() > MAX_SUITES) {
            throw new IllegalArgumentException("suite count must be 1.." + MAX_SUITES);
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write(PROTOCOL_VERSION);
        out.write(suites.size());
        for (String suite : suites) {
            writeSuite(out, suite);
        }
        return out.toByteArray();
    }

    public static Hello decodeHello(byte[] data) throws HandshakeException {
        try {
            ByteBuffer buffer = ByteBuffer.wrap(data);
            int version = buffer.get() & 0xff;
            if (version != PROTOCOL_VERSION) {
                return new Hello(version, List.of());
            }
            int count = buffer.get() & 0xff;
            if (count == 0 || count > MAX_SUITES) {
                throw bad("invalid suite count");
            }
            List<String> suites = new ArrayList<>(count);
            for (int i = 0; i < count; i++) {
                suites.add(readSuite(buffer));
            }
            if (buffer.hasRemaining()) {
                throw bad("trailing bytes in hello");
            }
            return new Hello(version, List.copyOf(suites));
        } catch (BufferUnderflowException e) {
            throw bad("truncated hello");
        }
    }

    public static byte[] encodeSelection(String suite, byte[] handshake) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        writeSuite(out, suite);
        out.writeBytes(handshake);
        return out.toByteArray();
    }

    public static Selection decodeSelection(byte[] data) throws HandshakeException {
        try {
            ByteBuffer buffer = ByteBuffer.wrap(data);
            String suite = readSuite(buffer);
            byte[] handshake = new byte[buffer.remaining()];
            buffer.get(handshake);
            return new Selection(suite, handshake);
        } catch (BufferUnderflowException e) {
            throw bad("truncated selection");
        }
    }

    /** Binds the negotiation transcript into the Noise prologue to detect tampering. */
    public static byte[] prologue(byte[] helloBytes, String suiteId) {
        byte[] suite = suiteId.getBytes(StandardCharsets.US_ASCII);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.writeBytes(PROLOGUE_LABEL);
        out.write(helloBytes.length >>> 8);
        out.write(helloBytes.length);
        out.writeBytes(helloBytes);
        out.write(suite.length);
        out.writeBytes(suite);
        return out.toByteArray();
    }

    private static void writeSuite(ByteArrayOutputStream out, String suite) {
        byte[] bytes = SuiteIds.require(suite).getBytes(StandardCharsets.US_ASCII);
        out.write(bytes.length);
        out.writeBytes(bytes);
    }

    private static String readSuite(ByteBuffer buffer) throws HandshakeException {
        int length = buffer.get() & 0xff;
        if (length == 0 || length > 64) {
            throw bad("invalid suite id length");
        }
        byte[] bytes = new byte[length];
        buffer.get(bytes);
        String suite = new String(bytes, StandardCharsets.US_ASCII);
        if (!SuiteIds.isValid(suite)) {
            throw bad("invalid suite id");
        }
        return suite;
    }

    private static HandshakeException bad(String message) {
        return new HandshakeException(Reason.BAD_MESSAGE, message);
    }
}
