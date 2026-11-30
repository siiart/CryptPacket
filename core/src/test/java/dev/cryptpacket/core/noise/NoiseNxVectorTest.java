package dev.cryptpacket.core.noise;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.cryptpacket.core.crypto.X25519;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.HexFormat;
import org.junit.jupiter.api.Test;

/** Replays the Noise_NX_25519_ChaChaPoly_SHA256 entry of the cacophony test vectors. */
class NoiseNxVectorTest {

    private static final HexFormat HEX = HexFormat.of();

    @Test
    void matchesPublishedVector() throws IOException {
        JsonObject vector;
        try (InputStream in = getClass().getResourceAsStream("/noise-nx-vector.json")) {
            vector = JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject();
        }
        NoiseNx initiator = NoiseNx.initiator(
                hex(vector, "init_prologue"),
                () -> X25519.fromPrivate(hex(vector, "init_ephemeral")));
        NoiseNx responder = NoiseNx.responder(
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
