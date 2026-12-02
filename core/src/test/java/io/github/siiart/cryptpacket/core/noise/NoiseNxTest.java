package io.github.siiart.cryptpacket.core.noise;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.siiart.cryptpacket.core.crypto.CryptoException;
import io.github.siiart.cryptpacket.core.crypto.X25519;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;

class NoiseNxTest {

    private static final byte[] PROLOGUE = "test".getBytes(StandardCharsets.US_ASCII);
    private static final byte[] PAYLOAD = "payload".getBytes(StandardCharsets.US_ASCII);

    @Test
    void completesHandshakeAndExchangesRecords() {
        X25519.KeyPair serverKey = X25519.generate();
        NoiseNx client = NoiseNx.initiator(PROLOGUE);
        NoiseNx server = NoiseNx.responder(PROLOGUE, serverKey);

        server.readMessage(client.writeMessage(new byte[0]));
        client.readMessage(server.writeMessage(new byte[0]));

        assertTrue(client.isComplete());
        assertTrue(server.isComplete());
        assertArrayEquals(serverKey.publicKey(), client.remoteStatic());
        assertArrayEquals(client.handshakeHash(), server.handshakeHash());

        NoiseTransport clientTransport = client.split();
        NoiseTransport serverTransport = server.split();
        assertArrayEquals(PAYLOAD, serverTransport.open(clientTransport.seal(PAYLOAD)));
        assertArrayEquals(PAYLOAD, clientTransport.open(serverTransport.seal(PAYLOAD)));
    }

    @Test
    void failsWhenPrologueDiffers() {
        NoiseNx client = NoiseNx.initiator(PROLOGUE);
        NoiseNx server = NoiseNx.responder("other".getBytes(StandardCharsets.US_ASCII), X25519.generate());

        server.readMessage(client.writeMessage(new byte[0]));
        byte[] reply = server.writeMessage(new byte[0]);

        assertThrows(CryptoException.class, () -> client.readMessage(reply));
    }

    @Test
    void failsWhenServerMessageIsTampered() {
        NoiseNx client = NoiseNx.initiator(PROLOGUE);
        NoiseNx server = NoiseNx.responder(PROLOGUE, X25519.generate());

        server.readMessage(client.writeMessage(new byte[0]));
        byte[] reply = server.writeMessage(new byte[0]);
        reply[40] ^= 1;

        assertThrows(CryptoException.class, () -> client.readMessage(reply));
    }

    @Test
    void rejectsOutOfOrderCalls() {
        NoiseNx client = NoiseNx.initiator(PROLOGUE);
        assertThrows(CryptoException.class, () -> client.readMessage(new byte[80]));
        assertThrows(CryptoException.class, client::split);
    }

    @Test
    void rejectsTruncatedMessages() {
        NoiseNx server = NoiseNx.responder(PROLOGUE, X25519.generate());
        assertThrows(CryptoException.class, () -> server.readMessage(new byte[10]));
    }

    @Test
    void rejectsTamperedTransportRecord() {
        NoiseNx client = NoiseNx.initiator(PROLOGUE);
        NoiseNx server = NoiseNx.responder(PROLOGUE, X25519.generate());
        server.readMessage(client.writeMessage(new byte[0]));
        client.readMessage(server.writeMessage(new byte[0]));
        NoiseTransport clientTransport = client.split();
        NoiseTransport serverTransport = server.split();

        byte[] record = clientTransport.seal(PAYLOAD);
        record[0] ^= 1;

        assertThrows(CryptoException.class, () -> serverTransport.open(record));
    }

    @Test
    void failsPermanentlyAfterATamperedRecord() {
        NoiseNx client = NoiseNx.initiator(PROLOGUE);
        NoiseNx server = NoiseNx.responder(PROLOGUE, X25519.generate());
        server.readMessage(client.writeMessage(new byte[0]));
        client.readMessage(server.writeMessage(new byte[0]));
        NoiseTransport clientTransport = client.split();
        NoiseTransport serverTransport = server.split();

        byte[] valid = clientTransport.seal(PAYLOAD);
        byte[] tampered = valid.clone();
        tampered[0] ^= 1;

        assertThrows(CryptoException.class, () -> serverTransport.open(tampered));
        assertThrows(CryptoException.class, () -> serverTransport.open(valid));
    }

    @Test
    void rejectsSecondSplit() {
        NoiseNx client = NoiseNx.initiator(PROLOGUE);
        NoiseNx server = NoiseNx.responder(PROLOGUE, X25519.generate());
        server.readMessage(client.writeMessage(new byte[0]));
        client.readMessage(server.writeMessage(new byte[0]));
        client.split();

        CryptoException e = assertThrows(CryptoException.class, client::split);
        assertEquals("already split", e.getMessage());
    }
}
