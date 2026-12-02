package io.github.siiart.cryptpacket.core.noise;

import io.github.siiart.cryptpacket.core.crypto.CryptoException;
import io.github.siiart.cryptpacket.core.crypto.X25519;
import java.io.ByteArrayOutputStream;
import java.util.Arrays;
import java.util.function.Supplier;

/**
 * Noise_NX_25519_&lt;cipher&gt;_SHA256 handshake. A single instance performs one
 * handshake; discard it after any failure.
 *
 * <pre>
 *   -> e
 *   <- e, ee, s, es
 * </pre>
 */
public final class NoiseNx {

    public static final String PROTOCOL_NAME = protocolName(NoiseCipher.CHACHA_POLY);

    private static final int DH_LENGTH = X25519.KEY_LENGTH;
    private static final int ENCRYPTED_STATIC_LENGTH = DH_LENGTH + CipherState.TAG_LENGTH;

    private final boolean initiator;
    private final SymmetricState symmetric;
    private final Supplier<X25519.KeyPair> ephemeralSource;
    private final X25519.KeyPair staticKey;
    private X25519.KeyPair ephemeral;
    private byte[] remoteEphemeral;
    private byte[] remoteStatic;
    private int step;
    private boolean split;

    private NoiseNx(NoiseCipher cipher, boolean initiator, byte[] prologue, X25519.KeyPair staticKey,
            Supplier<X25519.KeyPair> ephemeralSource) {
        this.symmetric = new SymmetricState(protocolName(cipher), cipher);
        this.initiator = initiator;
        this.staticKey = staticKey;
        this.ephemeralSource = ephemeralSource;
        symmetric.mixHash(prologue);
    }

    public static String protocolName(NoiseCipher cipher) {
        return "Noise_NX_25519_" + cipher.noiseName() + "_SHA256";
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
        return new NoiseNx(cipher, true, prologue, null, ephemeralSource);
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
        return new NoiseNx(cipher, false, prologue, staticKey, ephemeralSource);
    }

    public byte[] writeMessage(byte[] payload) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        if (initiator && step == 0) {
            ephemeral = ephemeralSource.get();
            out.writeBytes(ephemeral.publicKey());
            symmetric.mixHash(ephemeral.publicKey());
            out.writeBytes(symmetric.encryptAndHash(payload));
        } else if (!initiator && step == 1) {
            ephemeral = ephemeralSource.get();
            out.writeBytes(ephemeral.publicKey());
            symmetric.mixHash(ephemeral.publicKey());
            symmetric.mixKey(X25519.agree(ephemeral.privateKey(), remoteEphemeral));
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
            requireAtLeast(message, DH_LENGTH);
            remoteEphemeral = Arrays.copyOfRange(message, 0, DH_LENGTH);
            symmetric.mixHash(remoteEphemeral);
            payload = symmetric.decryptAndHash(Arrays.copyOfRange(message, DH_LENGTH, message.length));
        } else if (initiator && step == 1) {
            requireAtLeast(message, DH_LENGTH + ENCRYPTED_STATIC_LENGTH);
            remoteEphemeral = Arrays.copyOfRange(message, 0, DH_LENGTH);
            symmetric.mixHash(remoteEphemeral);
            symmetric.mixKey(X25519.agree(ephemeral.privateKey(), remoteEphemeral));
            int staticEnd = DH_LENGTH + ENCRYPTED_STATIC_LENGTH;
            remoteStatic = symmetric.decryptAndHash(Arrays.copyOfRange(message, DH_LENGTH, staticEnd));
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
