package io.github.siiart.cryptpacket.core.suite;

import io.github.siiart.cryptpacket.core.HandshakeException;
import io.github.siiart.cryptpacket.core.HandshakeException.Reason;
import io.github.siiart.cryptpacket.core.crypto.CryptoException;
import io.github.siiart.cryptpacket.core.crypto.MlKem;
import io.github.siiart.cryptpacket.core.crypto.X25519;
import io.github.siiart.cryptpacket.core.identity.IdentityAlgorithm;
import io.github.siiart.cryptpacket.core.identity.IdentityKeys;
import io.github.siiart.cryptpacket.core.noise.NoiseCipher;
import io.github.siiart.cryptpacket.core.noise.NoiseNx;
import io.github.siiart.cryptpacket.core.record.RecordCipher;
import java.util.Arrays;

/**
 * Noise NX with X25519, SHA-256 and ChaCha20-Poly1305 (default) or AES-256-GCM, optionally as the
 * NXhfs hybrid that adds ML-KEM-768 or ML-KEM-1024 to the key exchange.
 *
 * <p>The server proves who it is with signatures, not with the X25519 key of the pattern: the payload of its message
 * carries its identity (ML-DSA-65 and/or Ed25519 public keys, see {@link IdentityKeys}) and a signature by each key
 * over the handshake hash, which covers both sides' fresh keys and the suite. The X25519 key of the pattern is made
 * anew when the suite is created, so it is never a long-lived secret and never pinned.
 */
public final class NoiseNxSuite implements HandshakeSuite {

    public static final String DEFAULT_ID = "noise-nx-25519-chachapoly-sha256";
    public static final String AES_GCM_ID = "noise-nx-25519-aesgcm-sha256";
    public static final String HYBRID_ID = "noise-nxhfs-25519+mlkem768-chachapoly-sha256";
    public static final String HYBRID_AES_GCM_ID = "noise-nxhfs-25519+mlkem768-aesgcm-sha256";
    public static final String HYBRID_1024_ID = "noise-nxhfs-25519+mlkem1024-chachapoly-sha256";
    public static final String HYBRID_1024_AES_GCM_ID = "noise-nxhfs-25519+mlkem1024-aesgcm-sha256";

    private static final byte[] NO_PAYLOAD = new byte[0];

    private final String id;
    private final NoiseCipher cipher;
    /** Null for plain NX. */
    private final MlKem kem;
    /** The static key the pattern asks for; it stays the same for the life of the suite and identifies nobody. */
    private final X25519.KeyPair patternKey = X25519.generate();

    public NoiseNxSuite() {
        this(DEFAULT_ID);
    }

    /** Creates the ChaCha20-Poly1305 suite under another wire id; intended for tests. */
    public NoiseNxSuite(String id) {
        this(id, NoiseCipher.CHACHA_POLY, null);
    }

    private NoiseNxSuite(String id, NoiseCipher cipher, MlKem kem) {
        this.id = id;
        this.cipher = cipher;
        this.kem = kem;
    }

    public static NoiseNxSuite aesGcm() {
        return new NoiseNxSuite(AES_GCM_ID, NoiseCipher.AES_GCM, null);
    }

    public static NoiseNxSuite hybrid() {
        return new NoiseNxSuite(HYBRID_ID, NoiseCipher.CHACHA_POLY, MlKem.ML_KEM_768);
    }

    public static NoiseNxSuite hybridAesGcm() {
        return new NoiseNxSuite(HYBRID_AES_GCM_ID, NoiseCipher.AES_GCM, MlKem.ML_KEM_768);
    }

    public static NoiseNxSuite hybrid1024() {
        return new NoiseNxSuite(HYBRID_1024_ID, NoiseCipher.CHACHA_POLY, MlKem.ML_KEM_1024);
    }

    public static NoiseNxSuite hybrid1024AesGcm() {
        return new NoiseNxSuite(HYBRID_1024_AES_GCM_ID, NoiseCipher.AES_GCM, MlKem.ML_KEM_1024);
    }

    @Override
    public String identityType() {
        return "identity";
    }

    @Override
    public String id() {
        return id;
    }

    /** A new identity with the default algorithm (ML-DSA-65). */
    @Override
    public StaticKey generateIdentity() {
        return IdentityKeys.generate(IdentityAlgorithm.DEFAULT);
    }

    @Override
    public StaticKey identityFromPrivate(byte[] privateKey) {
        return IdentityKeys.fromSecret(privateKey);
    }

    @Override
    public ClientSession newClient(byte[] prologue) {
        return new Client(kem == null
                ? NoiseNx.initiator(cipher, prologue)
                : NoiseNx.hybridInitiator(kem, cipher, prologue));
    }

    @Override
    public ServerSession newServer(byte[] prologue, StaticKey identity) {
        return new Server(kem == null
                ? NoiseNx.responder(cipher, prologue, patternKey)
                : NoiseNx.hybridResponder(kem, cipher, prologue, patternKey), identity);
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
                byte[] payload = noise.readMessage(message);
                // payload: identity length (2), identity, signatures
                if (payload.length < 2) {
                    throw new CryptoException("server identity missing");
                }
                int identityLength = ((payload[0] & 0xFF) << 8) | (payload[1] & 0xFF);
                if (2 + identityLength > payload.length) {
                    throw new CryptoException("server identity truncated");
                }
                byte[] identity = Arrays.copyOfRange(payload, 2, 2 + identityLength);
                IdentityKeys.verify(identity, Arrays.copyOfRange(payload, 2 + identityLength, payload.length),
                        noise.hashBeforePayload());
                serverKey = identity;
                transport = noise.split();
            } catch (CryptoException e) {
                // The client's own log: the reason (a bad signature, an algorithm it does not know) helps the player.
                throw new HandshakeException(Reason.BAD_MESSAGE, "handshake failed: " + e.getMessage(), e);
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
        private final StaticKey identity;
        private RecordCipher transport;

        Server(NoiseNx noise, StaticKey identity) {
            this.noise = noise;
            this.identity = identity;
        }

        @Override
        public byte[] respond(byte[] firstMessage) throws HandshakeException {
            try {
                if (noise.readMessage(firstMessage).length != 0) {
                    throw new HandshakeException(Reason.BAD_MESSAGE, "unexpected payload in first message");
                }
                byte[] reply = noise.writeMessage(hash -> {
                    byte[] signatures = IdentityKeys.sign(identity.privateKey(), hash);
                    byte[] publicPart = identity.publicKey();
                    byte[] payload = new byte[2 + publicPart.length + signatures.length];
                    payload[0] = (byte) (publicPart.length >>> 8);
                    payload[1] = (byte) publicPart.length;
                    System.arraycopy(publicPart, 0, payload, 2, publicPart.length);
                    System.arraycopy(signatures, 0, payload, 2 + publicPart.length, signatures.length);
                    return payload;
                });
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
