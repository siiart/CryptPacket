package io.github.siiart.cryptpacket.integration.client;

import io.github.siiart.cryptpacket.core.HandshakeException;
import io.github.siiart.cryptpacket.core.negotiation.ClientNegotiator;
import io.github.siiart.cryptpacket.core.negotiation.ClientPolicy;
import io.github.siiart.cryptpacket.core.record.RecordCipher;
import io.github.siiart.cryptpacket.core.suite.SuiteRegistry;
import io.github.siiart.cryptpacket.core.trust.InMemoryTrustStore;
import java.io.BufferedInputStream;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.security.KeyFactory;
import java.security.SecureRandom;
import java.security.spec.X509EncodedKeySpec;
import java.util.UUID;
import java.util.zip.InflaterInputStream;
import javax.crypto.Cipher;
import javax.crypto.CipherInputStream;
import javax.crypto.CipherOutputStream;
import javax.crypto.spec.IvParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * Minimal Minecraft login client for integration testing. Usage:
 * {@code HeadlessClient <host> <port> <username> <cryptpacket|inject|vanilla|padded> [protocol]}.
 * {@code padded} is a vanilla client whose Handshake starts with the bytes of a legacy server list ping.
 */
public final class HeadlessClient {

    private static final int DEFAULT_PROTOCOL = 769;

    private final String host;
    private final int port;
    private final String username;
    private final boolean cryptpacket;
    private final boolean inject;
    private final boolean padded;
    private final int protocol;

    private InputStream in;
    private OutputStream out;
    private int compressionThreshold = -1;
    private boolean recordLayer;
    private boolean aes;
    private ClientNegotiator negotiator;

    private HeadlessClient(String host, int port, String username, String mode, int protocol) {
        this.host = host;
        this.port = port;
        this.username = username;
        this.inject = mode.equals("inject");
        this.padded = mode.equals("padded");
        this.cryptpacket = !mode.equals("vanilla") && !padded;
        this.protocol = protocol;
    }

    /**
     * The host name length that makes the Handshake frame 254 bytes long, so that it starts with FE 01 like a legacy
     * server list ping: the frame is packet id (1), protocol, name length (2), name, port (2) and next state (1).
     */
    private int paddedHostLength() {
        int protocolLength = protocol < 128 ? 1 : 2;
        return 254 - (1 + protocolLength + 2 + 2 + 1);
    }

    public static void main(String[] args) throws Exception {
        if (args.length < 4) {
            System.err.println(
                    "usage: HeadlessClient <host> <port> <username> <cryptpacket|inject|vanilla|padded> [protocol]");
            System.exit(2);
        }
        int protocol = args.length > 4 ? Integer.parseInt(args[4]) : DEFAULT_PROTOCOL;
        HeadlessClient client = new HeadlessClient(args[0], Integer.parseInt(args[1]), args[2],
                args[3], protocol);
        System.exit(client.run());
    }

    private int run() throws Exception {
        try (Socket socket = new Socket(host, port)) {
            socket.setSoTimeout(15_000);
            in = new BufferedInputStream(socket.getInputStream());
            out = socket.getOutputStream();
            if (cryptpacket) {
                negotiator = new ClientNegotiator(SuiteRegistry.defaults(), ClientPolicy.defaults(),
                        new InMemoryTrustStore(), host + ":" + port);
            }
            sendHandshakeAndLoginStart();
            while (true) {
                Packet packet = readPacket();
                System.out.println("recv 0x" + Integer.toHexString(packet.id));
                switch (packet.id) {
                    case 0x00 -> {
                        System.out.println("DISCONNECT " + readString(packet.body));
                        return 1;
                    }
                    case 0x01 -> handleEncryptionRequest(packet.body);
                    case 0x02 -> {
                        System.out.printf("LOGIN_SUCCESS record_layer=%s aes=%s compression=%d suite=%s%n",
                                recordLayer, aes, compressionThreshold, recordLayer ? negotiator.suite() : "none");
                        return 0;
                    }
                    case 0x03 -> compressionThreshold = readVarInt(packet.body);
                    case 0x04 -> handlePluginRequest(packet.body);
                    default -> System.out.println("unexpected packet 0x" + Integer.toHexString(packet.id));
                }
            }
        } catch (HandshakeException e) {
            System.out.println("HANDSHAKE_FAILED " + e.reason() + ": " + e.getMessage());
            return 3;
        }
    }

    private void sendHandshakeAndLoginStart() throws IOException {
        ByteArrayOutputStream body = new ByteArrayOutputStream();
        DataOutputStream data = new DataOutputStream(body);
        writeVarInt(data, protocol);
        writeString(data, padded ? "a".repeat(paddedHostLength()) : host);
        data.writeShort(port);
        writeVarInt(data, 2);
        sendPacket(0x00, body.toByteArray());

        body.reset();
        writeString(data, username);
        // The name alone up to 1.18.2 (758); 1.19 (759) adds a flag for signature data, 1.19.1 and 1.19.2 (760) a
        // flag for the UUID after it, 1.19.3 to 1.20.1 (761 to 763) a flag before the UUID, and 1.20.2 (764) on the UUID.
        UUID uuid = UUID.nameUUIDFromBytes(("OfflinePlayer:" + username).getBytes(StandardCharsets.UTF_8));
        if (protocol == 759) {
            data.writeBoolean(false);
        } else if (protocol == 760) {
            data.writeBoolean(false);
            data.writeBoolean(false);
        } else if (protocol >= 761) {
            if (protocol < 764) {
                data.writeBoolean(true);
            }
            data.writeLong(uuid.getMostSignificantBits());
            data.writeLong(uuid.getLeastSignificantBits());
        }
        sendPacket(0x00, body.toByteArray());
    }

    private void handlePluginRequest(DataInputStream body) throws IOException, HandshakeException {
        int id = readVarInt(body);
        String channel = readString(body);
        byte[] payload = body.readAllBytes();
        ByteArrayOutputStream reply = new ByteArrayOutputStream();
        DataOutputStream data = new DataOutputStream(reply);
        writeVarInt(data, id);

        if (negotiator != null && channel.equals("cryptpacket:hello")) {
            byte[] response = negotiator.onHello(payload);
            data.writeBoolean(true);
            data.write(response);
            sendPacket(0x02, reply.toByteArray());
        } else if (negotiator != null && channel.equals("cryptpacket:handshake")) {
            byte[] response = negotiator.onServerHandshake(payload);
            data.writeBoolean(true);
            data.write(response);
            if (inject) {
                ByteArrayOutputStream extra = new ByteArrayOutputStream();
                DataOutputStream extraData = new DataOutputStream(extra);
                writeVarInt(extraData, 9999);
                extraData.writeBoolean(false);
                byte[] both = concat(frame(0x02, reply.toByteArray()), frame(0x02, extra.toByteArray()));
                out.write(both);
                out.flush();
            } else {
                sendPacket(0x02, reply.toByteArray());
            }
            RecordCipher cipher = negotiator.transport();
            in = new RecordStreams.In(in, cipher);
            out = new RecordStreams.Out(out, cipher);
            recordLayer = true;
        } else {
            data.writeBoolean(false);
            sendPacket(0x02, reply.toByteArray());
        }
    }

    private void handleEncryptionRequest(DataInputStream body) throws Exception {
        readString(body);
        byte[] publicKey = readBytes(body);
        byte[] verifyToken = readBytes(body);

        byte[] secret = new byte[16];
        new SecureRandom().nextBytes(secret);
        Cipher rsa = Cipher.getInstance("RSA/ECB/PKCS1Padding");
        rsa.init(Cipher.ENCRYPT_MODE, KeyFactory.getInstance("RSA").generatePublic(new X509EncodedKeySpec(publicKey)));

        ByteArrayOutputStream reply = new ByteArrayOutputStream();
        DataOutputStream data = new DataOutputStream(reply);
        writeBytes(data, rsa.doFinal(secret));
        writeBytes(data, rsa.doFinal(verifyToken));
        sendPacket(0x01, reply.toByteArray());

        Cipher decrypt = Cipher.getInstance("AES/CFB8/NoPadding");
        decrypt.init(Cipher.DECRYPT_MODE, new SecretKeySpec(secret, "AES"), new IvParameterSpec(secret));
        Cipher encrypt = Cipher.getInstance("AES/CFB8/NoPadding");
        encrypt.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(secret, "AES"), new IvParameterSpec(secret));
        in = new CipherInputStream(in, decrypt);
        out = new CipherOutputStream(out, encrypt);
        aes = true;
    }

    private record Packet(int id, DataInputStream body) {
    }

    private Packet readPacket() throws IOException {
        int length = readVarInt(in);
        System.out.println("frame length=" + length + " compression=" + compressionThreshold);
        byte[] frame = new byte[length];
        int offset = 0;
        try {
            while (offset < length) {
                int count = in.read(frame, offset, length - offset);
                if (count < 0) {
                    throw new IOException("connection closed");
                }
                offset += count;
            }
        } catch (java.net.SocketTimeoutException e) {
            System.out.println("timeout after " + offset + "/" + length + " bytes: "
                    + java.util.HexFormat.of().formatHex(frame, 0, offset));
            throw e;
        }
        InputStream content = new ByteArrayInputStream(frame);
        if (compressionThreshold >= 0) {
            DataInputStream header = new DataInputStream(content);
            int uncompressed = readVarInt(header);
            if (uncompressed != 0) {
                content = new InflaterInputStream(content);
            }
        }
        DataInputStream data = new DataInputStream(content);
        return new Packet(readVarInt(data), data);
    }

    private void sendPacket(int id, byte[] body) throws IOException {
        out.write(frame(id, body));
        out.flush();
    }

    private static byte[] concat(byte[] first, byte[] second) {
        byte[] joined = java.util.Arrays.copyOf(first, first.length + second.length);
        System.arraycopy(second, 0, joined, first.length, second.length);
        return joined;
    }

    private byte[] frame(int id, byte[] body) throws IOException {
        ByteArrayOutputStream payload = new ByteArrayOutputStream();
        DataOutputStream data = new DataOutputStream(payload);
        if (compressionThreshold >= 0) {
            writeVarInt(data, 0);
        }
        writeVarInt(data, id);
        data.write(body);

        ByteArrayOutputStream frame = new ByteArrayOutputStream();
        writeVarInt(new DataOutputStream(frame), payload.size());
        frame.write(payload.toByteArray());
        return frame.toByteArray();
    }

    private static int readVarInt(InputStream stream) throws IOException {
        int value = 0;
        for (int shift = 0; shift < 35; shift += 7) {
            int b = stream.read();
            if (b < 0) {
                throw new IOException("connection closed");
            }
            value |= (b & 0x7f) << shift;
            if ((b & 0x80) == 0) {
                return value;
            }
        }
        throw new IOException("varint too long");
    }

    private static void writeVarInt(DataOutputStream stream, int value) throws IOException {
        while ((value & ~0x7f) != 0) {
            stream.writeByte((value & 0x7f) | 0x80);
            value >>>= 7;
        }
        stream.writeByte(value);
    }

    private static String readString(DataInputStream stream) throws IOException {
        return new String(readBytes(stream), StandardCharsets.UTF_8);
    }

    private static byte[] readBytes(DataInputStream stream) throws IOException {
        byte[] bytes = new byte[readVarInt(stream)];
        stream.readFully(bytes);
        return bytes;
    }

    private static void writeString(DataOutputStream stream, String value) throws IOException {
        writeBytes(stream, value.getBytes(StandardCharsets.UTF_8));
    }

    private static void writeBytes(DataOutputStream stream, byte[] value) throws IOException {
        writeVarInt(stream, value.length);
        stream.write(value);
    }
}
