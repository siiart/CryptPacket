package dev.cryptpacket.core.suite;

import dev.cryptpacket.core.HandshakeException;
import dev.cryptpacket.core.HandshakeException.Reason;
import dev.cryptpacket.core.crypto.CryptoException;
import dev.cryptpacket.core.crypto.X25519;
import dev.cryptpacket.core.noise.NoiseNx;
import dev.cryptpacket.core.record.RecordCipher;

/** Noise NX with X25519, ChaCha20-Poly1305 and SHA-256. */
public final class NoiseNxSuite implements HandshakeSuite {

    public static final String DEFAULT_ID = "noise-nx-25519-chachapoly-sha256";

    private static final byte[] NO_PAYLOAD = new byte[0];

    private final String id;

    public NoiseNxSuite() {
        this(DEFAULT_ID);
    }

    /** Creates the suite under another wire id; intended for tests. */
    public NoiseNxSuite(String id) {
        this.id = id;
    }

    @Override
    public String id() {
        return id;
    }

    @Override
    public StaticKey generateIdentity() {
        X25519.KeyPair pair = X25519.generate();
        return new StaticKey(pair.privateKey(), pair.publicKey());
    }

    @Override
    public StaticKey identityFromPrivate(byte[] privateKey) {
        try {
            X25519.KeyPair pair = X25519.fromPrivate(privateKey);
            return new StaticKey(pair.privateKey(), pair.publicKey());
        } catch (CryptoException e) {
            throw new IllegalArgumentException("invalid private key", e);
        }
    }

    @Override
    public ClientSession newClient(byte[] prologue) {
        return new Client(NoiseNx.initiator(prologue));
    }

    @Override
    public ServerSession newServer(byte[] prologue, StaticKey identity) {
        X25519.KeyPair pair = X25519.fromPrivate(identity.privateKey());
        return new Server(NoiseNx.responder(prologue, pair));
    }

    private static final class Client implements ClientSession {

        private final NoiseNx noise;
        private RecordCipher transport;
        private byte[] serverKey;

        Client(NoiseNx noise) {
            this.noise = noise;
        }

        @Override
        public byte[] firstMessage() throws HandshakeException {
            try {
                return noise.writeMessage(NO_PAYLOAD);
            } catch (CryptoException e) {
                throw new HandshakeException(Reason.BAD_MESSAGE, "handshake failed", e);
            }
        }

        @Override
        public void receive(byte[] message) throws HandshakeException {
            try {
                noise.readMessage(message);
                serverKey = noise.remoteStatic();
                transport = noise.split();
            } catch (CryptoException e) {
                throw new HandshakeException(Reason.BAD_MESSAGE, "handshake failed", e);
            }
        }

        @Override
        public byte[] serverPublicKey() {
            if (serverKey == null) {
                throw new IllegalStateException("handshake not finished");
            }
            return serverKey.clone();
        }

        @Override
        public RecordCipher transport() {
            if (transport == null) {
                throw new IllegalStateException("handshake not finished");
            }
            return transport;
        }
    }

    private static final class Server implements ServerSession {

        private final NoiseNx noise;
        private RecordCipher transport;

        Server(NoiseNx noise) {
            this.noise = noise;
        }

        @Override
        public byte[] respond(byte[] firstMessage) throws HandshakeException {
            try {
                if (noise.readMessage(firstMessage).length != 0) {
                    throw new HandshakeException(Reason.BAD_MESSAGE, "unexpected payload in first message");
                }
                byte[] reply = noise.writeMessage(NO_PAYLOAD);
                transport = noise.split();
                return reply;
            } catch (CryptoException e) {
                throw new HandshakeException(Reason.BAD_MESSAGE, "handshake failed", e);
            }
        }

        @Override
        public RecordCipher transport() {
            if (transport == null) {
                throw new IllegalStateException("handshake not finished");
            }
            return transport;
        }
    }
}
