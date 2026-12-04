package io.github.siiart.cryptpacket.core.noise;

import io.github.siiart.cryptpacket.core.crypto.CryptoException;
import io.github.siiart.cryptpacket.core.crypto.MlKem768;
import io.github.siiart.cryptpacket.core.crypto.X25519;
import java.io.ByteArrayOutputStream;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.function.Supplier;

/**
 * Noise_NX_25519_&lt;cipher&gt;_SHA256 handshake, or its hybrid form
 * Noise_NXhfs_25519+MLKEM768_&lt;cipher&gt;_SHA256. A single instance performs one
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
 * (revision 1, unofficial). The server's static key is X25519 in both forms, so only secrecy is
 * post-quantum, not authentication.
 */
public final class NoiseNx {

    public static final String PROTOCOL_NAME = protocolName(NoiseCipher.CHACHA_POLY);

    private static final int DH_LENGTH = X25519.KEY_LENGTH;
    private static final int ENCRYPTED_STATIC_LENGTH = DH_LENGTH + CipherState.TAG_LENGTH;
    private static final int ENCRYPTED_KEM_LENGTH = MlKem768.CIPHERTEXT_LENGTH + CipherState.TAG_LENGTH;

    private final boolean initiator;
    private final SymmetricState symmetric;
    private final Supplier<X25519.KeyPair> ephemeralSource;
    private final X25519.KeyPair staticKey;
    /** Randomness for ML-KEM; null for the plain NX pattern. */
    private final SecureRandom kemRandom;
    private X25519.KeyPair ephemeral;
    private MlKem768.KeyPair kemEphemeral;
    private byte[] remoteKemPublic;
    private byte[] remoteEphemeral;
    private byte[] remoteStatic;
    private int step;
    private boolean split;

    private NoiseNx(NoiseCipher cipher, boolean initiator, byte[] prologue, X25519.KeyPair staticKey,
            Supplier<X25519.KeyPair> ephemeralSource, SecureRandom kemRandom) {
        this.kemRandom = kemRandom;
        this.symmetric = new SymmetricState(
                kemRandom == null ? protocolName(cipher) : hybridProtocolName(cipher), cipher);
        this.initiator = initiator;
        this.staticKey = staticKey;
        this.ephemeralSource = ephemeralSource;
        symmetric.mixHash(prologue);
    }

    public static String protocolName(NoiseCipher cipher) {
        return "Noise_NX_25519_" + cipher.noiseName() + "_SHA256";
    }

    public static String hybridProtocolName(NoiseCipher cipher) {
        return "Noise_NXhfs_25519+MLKEM768_" + cipher.noiseName() + "_SHA256";
    }

    public static NoiseNx hybridInitiator(NoiseCipher cipher, byte[] prologue) {
        return new NoiseNx(cipher, true, prologue, null, X25519::generate, new SecureRandom());
    }

    public static NoiseNx hybridResponder(NoiseCipher cipher, byte[] prologue, X25519.KeyPair staticKey) {
        return new NoiseNx(cipher, false, prologue, staticKey, X25519::generate, new SecureRandom());
    }

    /** With chosen randomness; intended for tests. */
    static NoiseNx hybrid(NoiseCipher cipher, boolean initiator, byte[] prologue, X25519.KeyPair staticKey,
            Supplier<X25519.KeyPair> ephemeralSource, SecureRandom kemRandom) {
        return new NoiseNx(cipher, initiator, prologue, staticKey, ephemeralSource, kemRandom);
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
        return new NoiseNx(cipher, true, prologue, null, ephemeralSource, null);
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
        return new NoiseNx(cipher, false, prologue, staticKey, ephemeralSource, null);
    }

    public byte[] writeMessage(byte[] payload) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        if (initiator && step == 0) {
            ephemeral = ephemeralSource.get();
            out.writeBytes(ephemeral.publicKey());
            symmetric.mixHash(ephemeral.publicKey());
            if (kemRandom != null) {
                kemEphemeral = MlKem768.generate(kemRandom);
                out.writeBytes(symmetric.encryptAndHash(kemEphemeral.publicKey()));
            }
            out.writeBytes(symmetric.encryptAndHash(payload));
        } else if (!initiator && step == 1) {
            ephemeral = ephemeralSource.get();
            out.writeBytes(ephemeral.publicKey());
            symmetric.mixHash(ephemeral.publicKey());
            symmetric.mixKey(X25519.agree(ephemeral.privateKey(), remoteEphemeral));
            if (kemRandom != null) {
                MlKem768.Encapsulation encapsulation = MlKem768.encapsulate(remoteKemPublic, kemRandom);
                out.writeBytes(symmetric.encryptAndHash(encapsulation.ciphertext()));
                symmetric.mixKey(encapsulation.secret());
            }
            out.writeBytes(symmetric.encryptAndHash(staticKey.publicKey()));
            symmetric.mixKey(X25519.agree(staticKey.privateKey(), remoteEphemeral));
            out.writeBytes(symmetric.encryptAndHash(payload));
        } else {
            throw new CryptoException("unexpected write at step " + step);
        }
        step++;
        return out.toByteArray();
    }

    public byte[] readMessage(byte[] message) {
        byte[] payload;
        if (!initiator && step == 0) {
            int end = DH_LENGTH + (kemRandom == null ? 0 : MlKem768.PUBLIC_KEY_LENGTH);
            requireAtLeast(message, end);
            remoteEphemeral = Arrays.copyOfRange(message, 0, DH_LENGTH);
            symmetric.mixHash(remoteEphemeral);
            if (kemRandom != null) {
                remoteKemPublic = symmetric.decryptAndHash(Arrays.copyOfRange(message, DH_LENGTH, end));
            }
            payload = symmetric.decryptAndHash(Arrays.copyOfRange(message, end, message.length));
        } else if (initiator && step == 1) {
            int staticStart = DH_LENGTH + (kemRandom == null ? 0 : ENCRYPTED_KEM_LENGTH);
            int staticEnd = staticStart + ENCRYPTED_STATIC_LENGTH;
            requireAtLeast(message, staticEnd);
            remoteEphemeral = Arrays.copyOfRange(message, 0, DH_LENGTH);
            symmetric.mixHash(remoteEphemeral);
            symmetric.mixKey(X25519.agree(ephemeral.privateKey(), remoteEphemeral));
            if (kemRandom != null) {
                byte[] ciphertext = symmetric.decryptAndHash(Arrays.copyOfRange(message, DH_LENGTH, staticStart));
                symmetric.mixKey(kemEphemeral.decapsulate(ciphertext));
            }
            remoteStatic = symmetric.decryptAndHash(Arrays.copyOfRange(message, staticStart, staticEnd));
            symmetric.mixKey(X25519.agree(ephemeral.privateKey(), remoteStatic));
            payload = symmetric.decryptAndHash(Arrays.copyOfRange(message, staticEnd, message.length));
        } else {
            throw new CryptoException("unexpected read at step " + step);
        }
        step++;
        return payload;
    }

    public boolean isComplete() {
        return step == 2;
    }

    /** The peer's static key; available to the initiator once the second message is read. */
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
