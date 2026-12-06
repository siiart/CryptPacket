package io.github.siiart.cryptpacket.core.noise;

import io.github.siiart.cryptpacket.core.crypto.CryptoException;
import io.github.siiart.cryptpacket.core.crypto.MlKem;
import io.github.siiart.cryptpacket.core.crypto.X25519;
import java.io.ByteArrayOutputStream;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.function.Supplier;
import java.util.function.UnaryOperator;

/**
 * Noise_NX_25519_&lt;cipher&gt;_SHA256 handshake, or its hybrid form
 * Noise_NXhfs_25519+&lt;ML-KEM&gt;_&lt;cipher&gt;_SHA256. A single instance performs one
 * handshake; discard it after any failure.
 *
 * <pre>
 *   NX:    -> e
 *          <- e, ee, s, es
 *   NXhfs: -> e, e1
 *          <- e, ee, ekem1, s, es
 * </pre>
 *
 * The e1 and ekem1 tokens follow the "KEM-based Hybrid Forward Secrecy for Noise" extension
 * (revision 1, unofficial). The static key of the pattern is X25519 and does not identify the server: the suites
 * put a signature over the handshake hash in the payload of the second message and the client trusts that.
 */
public final class NoiseNx {

    public static final String PROTOCOL_NAME = protocolName(NoiseCipher.CHACHA_POLY);

    private static final int DH_LENGTH = X25519.KEY_LENGTH;
    private static final int ENCRYPTED_STATIC_LENGTH = DH_LENGTH + CipherState.TAG_LENGTH;

    private final boolean initiator;
    private final SymmetricState symmetric;
    private final Supplier<X25519.KeyPair> ephemeralSource;
    private final X25519.KeyPair staticKey;
    /** The post-quantum part of the hybrid pattern; null for the plain NX pattern. */
    private final MlKem kem;
    private final SecureRandom kemRandom;
    private X25519.KeyPair ephemeral;
    private MlKem.KeyPair kemEphemeral;
    private byte[] remoteKemPublic;
    private byte[] remoteEphemeral;
    private byte[] remoteStatic;
    private byte[] hashBeforePayload;
    private int step;
    private boolean split;

    private NoiseNx(NoiseCipher cipher, boolean initiator, byte[] prologue, X25519.KeyPair staticKey,
            Supplier<X25519.KeyPair> ephemeralSource, MlKem kem, SecureRandom kemRandom) {
        this.kem = kem;
        this.kemRandom = kemRandom;
        this.symmetric = new SymmetricState(
                kem == null ? protocolName(cipher) : hybridProtocolName(kem, cipher), cipher);
        this.initiator = initiator;
        this.staticKey = staticKey;
        this.ephemeralSource = ephemeralSource;
        symmetric.mixHash(prologue);
    }

    public static String protocolName(NoiseCipher cipher) {
        return "Noise_NX_25519_" + cipher.noiseName() + "_SHA256";
    }

    public static String hybridProtocolName(MlKem kem, NoiseCipher cipher) {
        return "Noise_NXhfs_25519+" + kem.noiseName() + "_" + cipher.noiseName() + "_SHA256";
    }

    public static NoiseNx hybridInitiator(MlKem kem, NoiseCipher cipher, byte[] prologue) {
        return new NoiseNx(cipher, true, prologue, null, X25519::generate, kem, new SecureRandom());
    }

    public static NoiseNx hybridResponder(MlKem kem, NoiseCipher cipher, byte[] prologue, X25519.KeyPair staticKey) {
        return new NoiseNx(cipher, false, prologue, staticKey, X25519::generate, kem, new SecureRandom());
    }

    /** With chosen randomness; intended for tests. */
    static NoiseNx hybrid(MlKem kem, NoiseCipher cipher, boolean initiator, byte[] prologue,
            X25519.KeyPair staticKey, Supplier<X25519.KeyPair> ephemeralSource, SecureRandom kemRandom) {
        return new NoiseNx(cipher, initiator, prologue, staticKey, ephemeralSource, kem, kemRandom);
    }

    public static NoiseNx initiator(byte[] prologue) {
        return initiator(NoiseCipher.CHACHA_POLY, prologue);
    }

    public static NoiseNx initiator(NoiseCipher cipher, byte[] prologue) {
        return initiator(cipher, prologue, X25519::generate);
    }

    public static NoiseNx initiator(byte[] prologue, Supplier<X25519.KeyPair> ephemeralSource) {
        return initiator(NoiseCipher.CHACHA_POLY, prologue, ephemeralSource);
    }

    public static NoiseNx initiator(NoiseCipher cipher, byte[] prologue, Supplier<X25519.KeyPair> ephemeralSource) {
        return new NoiseNx(cipher, true, prologue, null, ephemeralSource, null, null);
    }

    public static NoiseNx responder(byte[] prologue, X25519.KeyPair staticKey) {
        return responder(NoiseCipher.CHACHA_POLY, prologue, staticKey);
    }

    public static NoiseNx responder(NoiseCipher cipher, byte[] prologue, X25519.KeyPair staticKey) {
        return responder(cipher, prologue, staticKey, X25519::generate);
    }

    public static NoiseNx responder(byte[] prologue, X25519.KeyPair staticKey,
            Supplier<X25519.KeyPair> ephemeralSource) {
        return responder(NoiseCipher.CHACHA_POLY, prologue, staticKey, ephemeralSource);
    }

    public static NoiseNx responder(NoiseCipher cipher, byte[] prologue, X25519.KeyPair staticKey,
            Supplier<X25519.KeyPair> ephemeralSource) {
        return new NoiseNx(cipher, false, prologue, staticKey, ephemeralSource, null, null);
    }

    public byte[] writeMessage(byte[] payload) {
        return writeMessage(hash -> payload);
    }

    /**
     * Writes a message whose payload is made from the handshake hash as it stands just before the payload: it covers
     * every key and ciphertext of the message and of those before it, so something signed over it is bound to this
     * handshake alone.
     */
    public byte[] writeMessage(UnaryOperator<byte[]> payloadFromHash) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        if (initiator && step == 0) {
            ephemeral = ephemeralSource.get();
            out.writeBytes(ephemeral.publicKey());
            symmetric.mixHash(ephemeral.publicKey());
            if (kem != null) {
                kemEphemeral = kem.generate(kemRandom);
                out.writeBytes(symmetric.encryptAndHash(kemEphemeral.publicKey()));
            }
            out.writeBytes(symmetric.encryptAndHash(payloadFromHash.apply(symmetric.handshakeHash())));
        } else if (!initiator && step == 1) {
            ephemeral = ephemeralSource.get();
            out.writeBytes(ephemeral.publicKey());
            symmetric.mixHash(ephemeral.publicKey());
            symmetric.mixKey(X25519.agree(ephemeral.privateKey(), remoteEphemeral));
            if (kem != null) {
                MlKem.Encapsulation encapsulation = kem.encapsulate(remoteKemPublic, kemRandom);
                out.writeBytes(symmetric.encryptAndHash(encapsulation.ciphertext()));
                symmetric.mixKey(encapsulation.secret());
            }
            out.writeBytes(symmetric.encryptAndHash(staticKey.publicKey()));
            symmetric.mixKey(X25519.agree(staticKey.privateKey(), remoteEphemeral));
            out.writeBytes(symmetric.encryptAndHash(payloadFromHash.apply(symmetric.handshakeHash())));
        } else {
            throw new CryptoException("unexpected write at step " + step);
        }
        step++;
        return out.toByteArray();
    }

    public byte[] readMessage(byte[] message) {
        byte[] payload;
        if (!initiator && step == 0) {
            int end = DH_LENGTH + (kem == null ? 0 : kem.publicKeyLength());
            requireAtLeast(message, end);
            remoteEphemeral = Arrays.copyOfRange(message, 0, DH_LENGTH);
            symmetric.mixHash(remoteEphemeral);
            if (kem != null) {
                remoteKemPublic = symmetric.decryptAndHash(Arrays.copyOfRange(message, DH_LENGTH, end));
            }
            hashBeforePayload = symmetric.handshakeHash();
            payload = symmetric.decryptAndHash(Arrays.copyOfRange(message, end, message.length));
        } else if (initiator && step == 1) {
            int staticStart = DH_LENGTH + (kem == null ? 0 : kem.ciphertextLength() + CipherState.TAG_LENGTH);
            int staticEnd = staticStart + ENCRYPTED_STATIC_LENGTH;
            requireAtLeast(message, staticEnd);
            remoteEphemeral = Arrays.copyOfRange(message, 0, DH_LENGTH);
            symmetric.mixHash(remoteEphemeral);
            symmetric.mixKey(X25519.agree(ephemeral.privateKey(), remoteEphemeral));
            if (kem != null) {
                byte[] ciphertext = symmetric.decryptAndHash(Arrays.copyOfRange(message, DH_LENGTH, staticStart));
                symmetric.mixKey(kemEphemeral.decapsulate(ciphertext));
            }
            remoteStatic = symmetric.decryptAndHash(Arrays.copyOfRange(message, staticStart, staticEnd));
            symmetric.mixKey(X25519.agree(ephemeral.privateKey(), remoteStatic));
            hashBeforePayload = symmetric.handshakeHash();
            payload = symmetric.decryptAndHash(Arrays.copyOfRange(message, staticEnd, message.length));
        } else {
            throw new CryptoException("unexpected read at step " + step);
        }
        step++;
        return payload;
    }

    /** The handshake hash as it stood before the payload of the last message read; what the sender made it from. */
    public byte[] hashBeforePayload() {
        if (hashBeforePayload == null) {
            throw new CryptoException("no message read yet");
        }
        return hashBeforePayload.clone();
    }

    public boolean isComplete() {
        return step == 2;
    }

    /**
     * The peer's static key of the pattern; available to the initiator once the second message is read. The suites
     * do not use it to identify the server (they verify a signature, see {@code NoiseNxSuite}); it is here for the
     * pattern itself and its tests.
     */
    public byte[] remoteStatic() {
        if (remoteStatic == null) {
            throw new CryptoException("remote static key not available");
        }
        return remoteStatic.clone();
    }

    public byte[] handshakeHash() {
        return symmetric.handshakeHash();
    }

    public NoiseTransport split() {
        if (!isComplete()) {
            throw new CryptoException("handshake incomplete");
        }
        if (split) {
            throw new CryptoException("already split");
        }
        split = true;
        CipherState[] states = symmetric.split();
        return initiator
                ? new NoiseTransport(states[0], states[1])
                : new NoiseTransport(states[1], states[0]);
    }

    private static void requireAtLeast(byte[] message, int length) {
        if (message.length < length) {
            throw new CryptoException("handshake message too short");
        }
    }
}
