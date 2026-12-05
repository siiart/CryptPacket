package io.github.siiart.cryptpacket.core.noise;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import io.github.siiart.cryptpacket.core.crypto.CryptoException;
import io.github.siiart.cryptpacket.core.crypto.MlKem;
import io.github.siiart.cryptpacket.core.crypto.X25519;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.Arrays;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;

/** The NXhfs pattern. The extension specification publishes no test vectors, so these check behaviour. */
class NoiseNxHybridTest {

    private static final byte[] PROLOGUE = "prologue".getBytes(StandardCharsets.US_ASCII);
    private static final byte[] EMPTY = new byte[0];
    private static final int FIRST_LENGTH = 32 + 1184;

    private final X25519.KeyPair identity = X25519.generate();

    @ParameterizedTest
    @CsvSource({"ML_KEM_768, CHACHA_POLY, 1216, 1200", "ML_KEM_768, AES_GCM, 1216, 1200",
            "ML_KEM_1024, CHACHA_POLY, 1600, 1680", "ML_KEM_1024, AES_GCM, 1600, 1680"})
    void agreesOnTransportKeysAndSendsTheStaticKey(MlKem kem, NoiseCipher cipher, int firstLength, int secondLength) {
        NoiseNx client = NoiseNx.hybridInitiator(kem, cipher, PROLOGUE);
        NoiseNx server = NoiseNx.hybridResponder(kem, cipher, PROLOGUE, identity);

        byte[] first = client.writeMessage(EMPTY);
        assertEquals(firstLength, first.length);
        server.readMessage(first);
        byte[] second = server.writeMessage(EMPTY);
        assertEquals(secondLength, second.length);
        client.readMessage(second);

        assertArrayEquals(identity.publicKey(), client.remoteStatic());
        assertArrayEquals(server.handshakeHash(), client.handshakeHash());
        byte[] message = "data".getBytes(StandardCharsets.US_ASCII);
        NoiseTransport clientSide = client.split();
        NoiseTransport serverSide = server.split();
        assertArrayEquals(message, serverSide.open(clientSide.seal(message)));
        assertArrayEquals(message, clientSide.open(serverSide.seal(message)));
    }

    @Test
    void aTamperedKemPublicKeyOrCiphertextFailsTheHandshake() {
        for (boolean tamperFirst : new boolean[] {true, false}) {
            NoiseNx client = NoiseNx.hybridInitiator(MlKem.ML_KEM_768, NoiseCipher.CHACHA_POLY, PROLOGUE);
            NoiseNx server = NoiseNx.hybridResponder(MlKem.ML_KEM_768, NoiseCipher.CHACHA_POLY, PROLOGUE, identity);
            byte[] first = client.writeMessage(EMPTY);
            if (tamperFirst) {
                first[40] ^= 1;
            }
            assertThrows(CryptoException.class, () -> {
                server.readMessage(first);
                byte[] second = server.writeMessage(EMPTY);
                if (!tamperFirst) {
                    second[40] ^= 1;
                }
                client.readMessage(second);
            });
        }
    }

    @Test
    void rejectsTruncatedMessagesAndTheOtherPattern() {
        NoiseNx client = NoiseNx.hybridInitiator(MlKem.ML_KEM_768, NoiseCipher.CHACHA_POLY, PROLOGUE);
        byte[] first = client.writeMessage(EMPTY);
        assertThrows(CryptoException.class, () -> NoiseNx.hybridResponder(MlKem.ML_KEM_768, NoiseCipher.CHACHA_POLY, PROLOGUE, identity)
                .readMessage(Arrays.copyOf(first, FIRST_LENGTH - 1)));
        assertThrows(CryptoException.class, () -> NoiseNx.hybridResponder(MlKem.ML_KEM_768, NoiseCipher.CHACHA_POLY, PROLOGUE, identity)
                .readMessage(new byte[32]));

        NoiseNx server = NoiseNx.hybridResponder(MlKem.ML_KEM_768, NoiseCipher.CHACHA_POLY, PROLOGUE, identity);
        server.readMessage(first);
        byte[] second = server.writeMessage(EMPTY);
        assertThrows(CryptoException.class, () -> client.readMessage(Arrays.copyOf(second, 200)));

        NoiseNx plain = NoiseNx.initiator(NoiseCipher.CHACHA_POLY, PROLOGUE);
        NoiseNx hybrid = NoiseNx.hybridResponder(MlKem.ML_KEM_768, NoiseCipher.CHACHA_POLY, PROLOGUE, identity);
        byte[] plainFirst = plain.writeMessage(EMPTY);
        assertThrows(CryptoException.class, () -> hybrid.readMessage(plainFirst));
    }

    @Test
    void usesTheHybridProtocolName() {
        assertEquals("Noise_NXhfs_25519+MLKEM768_ChaChaPoly_SHA256",
                NoiseNx.hybridProtocolName(MlKem.ML_KEM_768, NoiseCipher.CHACHA_POLY));
        assertEquals("Noise_NXhfs_25519+MLKEM1024_AESGCM_SHA256",
                NoiseNx.hybridProtocolName(MlKem.ML_KEM_1024, NoiseCipher.AES_GCM));
    }

    /** Fixed randomness gives a fixed transcript; a different hash means the wire format or key schedule changed. */
    @Test
    void keepsTheTranscriptStable() {
        X25519.KeyPair fixed = X25519.fromPrivate(filled(1));
        NoiseNx client = NoiseNx.hybrid(MlKem.ML_KEM_768, NoiseCipher.CHACHA_POLY, true, PROLOGUE, null,
                () -> X25519.fromPrivate(filled(2)), new Counting());
        NoiseNx server = NoiseNx.hybrid(MlKem.ML_KEM_768, NoiseCipher.CHACHA_POLY, false, PROLOGUE, fixed,
                () -> X25519.fromPrivate(filled(3)), new Counting());
        server.readMessage(client.writeMessage(EMPTY));
        client.readMessage(server.writeMessage(EMPTY));

        assertEquals("0e85117b0d2da64080bb553a397673fe86549c6bd7bbe593376a79d8375e1be3", java.util.HexFormat.of().formatHex(client.handshakeHash()));
    }

    private static byte[] filled(int value) {
        byte[] bytes = new byte[32];
        Arrays.fill(bytes, (byte) value);
        return bytes;
    }

    private static final class Counting extends SecureRandom {

        private int next;

        @Override
        public void nextBytes(byte[] bytes) {
            for (int i = 0; i < bytes.length; i++) {
                bytes[i] = (byte) next++;
            }
        }
    }
}
