package io.github.siiart.cryptpacket.core.suite;

import io.github.siiart.cryptpacket.core.HandshakeException;
import io.github.siiart.cryptpacket.core.HandshakeException.Reason;
import io.github.siiart.cryptpacket.core.crypto.CryptoException;
import io.github.siiart.cryptpacket.core.crypto.X25519;
import io.github.siiart.cryptpacket.core.noise.NoiseCipher;
import io.github.siiart.cryptpacket.core.noise.NoiseNx;
import io.github.siiart.cryptpacket.core.record.RecordCipher;

/**
 * Noise NX with X25519, SHA-256 and ChaCha20-Poly1305 (default) or AES-256-GCM, optionally as the
 * NXhfs hybrid that adds ML-KEM-768 to the key exchange.
 */
public final class NoiseNxSuite implements HandshakeSuite {

    public static final String DEFAULT_ID = "noise-nx-25519-chachapoly-sha256";
    public static final String AES_GCM_ID = "noise-nx-25519-aesgcm-sha256";
    public static final String HYBRID_ID = "noise-nxhfs-25519+mlkem768-chachapoly-sha256";
    public static final String HYBRID_AES_GCM_ID = "noise-nxhfs-25519+mlkem768-aesgcm-sha256";

    private static final byte[] NO_PAYLOAD = new byte[0];

    private final String id;
    private final NoiseCipher cipher;
    private final boolean hybrid;

    public NoiseNxSuite() {
        this(DEFAULT_ID);
    }

    /** Creates the ChaCha20-Poly1305 suite under another wire id; intended for tests. */
    public NoiseNxSuite(String id) {
        this(id, NoiseCipher.CHACHA_POLY, false);
    }

    private NoiseNxSuite(String id, NoiseCipher cipher, boolean hybrid) {
        this.id = id;
        this.cipher = cipher;
        this.hybrid = hybrid;
    }

    public static NoiseNxSuite aesGcm() {
        return new NoiseNxSuite(AES_GCM_ID, NoiseCipher.AES_GCM, false);
    }

    public static NoiseNxSuite hybrid() {
        return new NoiseNxSuite(HYBRID_ID, NoiseCipher.CHACHA_POLY, true);
    }

    public static NoiseNxSuite hybridAesGcm() {
        return new NoiseNxSuite(HYBRID_AES_GCM_ID, NoiseCipher.AES_GCM, true);
    }

    @Override
    public String identityType() {
        return "x25519";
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
        return new Client(hybrid ? NoiseNx.hybridInitiator(cipher, prologue) : NoiseNx.initiator(cipher, prologue));
    }

    @Override
    public ServerSession newServer(byte[] prologue, StaticKey identity) {
        X25519.KeyPair pair = X25519.fromPrivate(identity.privateKey());
        return new Server(hybrid
                ? NoiseNx.hybridResponder(cipher, prologue, pair)
                : NoiseNx.responder(cipher, prologue, pair));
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
