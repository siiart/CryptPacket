package io.github.siiart.cryptpacket.core.noise;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.github.siiart.cryptpacket.core.crypto.X25519;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.HexFormat;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * Replays Noise_NX_25519 vectors. The ChaChaPoly one is the published cacophony entry. The AESGCM one has the same
 * inputs; its outputs come from an independent implementation (Python, `cryptography` package) that first reproduced
 * the ChaChaPoly vector byte for byte.
 */
class NoiseNxVectorTest {

    private static final HexFormat HEX = HexFormat.of();

    @ParameterizedTest
    @CsvSource({"/noise-nx-vector.json,CHACHA_POLY", "/noise-nx-aesgcm-vector.json,AES_GCM"})
    void matchesVector(String resource, NoiseCipher cipher) throws IOException {
        JsonObject vector;
        try (InputStream in = getClass().getResourceAsStream(resource)) {
            vector = JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject();
        }
        assertEquals(vector.get("protocol_name").getAsString(), NoiseNx.protocolName(cipher));
        NoiseNx initiator = NoiseNx.initiator(
                cipher,
                hex(vector, "init_prologue"),
                () -> X25519.fromPrivate(hex(vector, "init_ephemeral")));
        NoiseNx responder = NoiseNx.responder(
                cipher,
                hex(vector, "resp_prologue"),
                X25519.fromPrivate(hex(vector, "resp_static")),
                () -> X25519.fromPrivate(hex(vector, "resp_ephemeral")));
        JsonArray messages = vector.getAsJsonArray("messages");

        byte[] payload0 = hex(messages.get(0).getAsJsonObject(), "payload");
        byte[] message0 = initiator.writeMessage(payload0);
        assertArrayEquals(hex(messages.get(0).getAsJsonObject(), "ciphertext"), message0);
        assertArrayEquals(payload0, responder.readMessage(message0));

        byte[] payload1 = hex(messages.get(1).getAsJsonObject(), "payload");
        byte[] message1 = responder.writeMessage(payload1);
        assertArrayEquals(hex(messages.get(1).getAsJsonObject(), "ciphertext"), message1);
        assertArrayEquals(payload1, initiator.readMessage(message1));

        byte[] expectedHash = hex(vector, "handshake_hash");
        assertArrayEquals(expectedHash, initiator.handshakeHash());
        assertArrayEquals(expectedHash, responder.handshakeHash());

        NoiseTransport initiatorTransport = initiator.split();
        NoiseTransport responderTransport = responder.split();
        for (int i = 2; i < messages.size(); i++) {
            JsonObject message = messages.get(i).getAsJsonObject();
            byte[] payload = hex(message, "payload");
            byte[] ciphertext = hex(message, "ciphertext");
            NoiseTransport sender = i % 2 == 0 ? initiatorTransport : responderTransport;
            NoiseTransport receiver = i % 2 == 0 ? responderTransport : initiatorTransport;
            assertArrayEquals(ciphertext, sender.seal(payload));
            assertArrayEquals(payload, receiver.open(ciphertext));
        }
    }

    private static byte[] hex(JsonObject object, String field) {
        return HEX.parseHex(object.get(field).getAsString());
    }
}
