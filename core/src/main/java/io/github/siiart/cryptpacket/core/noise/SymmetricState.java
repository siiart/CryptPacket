package io.github.siiart.cryptpacket.core.noise;

import io.github.siiart.cryptpacket.core.crypto.CryptoException;
import io.github.siiart.cryptpacket.core.crypto.Hkdf;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Arrays;

/** Noise SymmetricState with SHA-256 and the given AEAD. */
final class SymmetricState {

    private static final int HASH_LENGTH = 32;
    private static final byte[] EMPTY = new byte[0];

    private byte[] chainingKey;
    private byte[] hash;
    private final NoiseCipher kind;
    private final CipherState cipher;

    SymmetricState(String protocolName, NoiseCipher kind) {
        this.kind = kind;
        this.cipher = new CipherState(kind);
        byte[] name = protocolName.getBytes(StandardCharsets.US_ASCII);
        this.hash = name.length <= HASH_LENGTH ? Arrays.copyOf(name, HASH_LENGTH) : sha256(name);
        this.chainingKey = hash.clone();
    }

    void mixHash(byte[] data) {
        hash = sha256(hash, data);
    }

    void mixKey(byte[] inputKeyMaterial) {
        byte[][] out = Hkdf.hkdf2(chainingKey, inputKeyMaterial);
        chainingKey = out[0];
        cipher.initializeKey(out[1]);
    }

    byte[] encryptAndHash(byte[] plaintext) {
        byte[] ciphertext = cipher.encryptWithAd(hash, plaintext);
        mixHash(ciphertext);
        return ciphertext;
    }

    byte[] decryptAndHash(byte[] ciphertext) {
        byte[] plaintext = cipher.decryptWithAd(hash, ciphertext);
        mixHash(ciphertext);
        return plaintext;
    }

    /** Returns {initiator-to-responder, responder-to-initiator}. */
    CipherState[] split() {
        byte[][] out = Hkdf.hkdf2(chainingKey, EMPTY);
        CipherState first = new CipherState(kind);
        CipherState second = new CipherState(kind);
        first.initializeKey(out[0]);
        second.initializeKey(out[1]);
        return new CipherState[] {first, second};
    }

    byte[] handshakeHash() {
        return hash.clone();
    }

    private static byte[] sha256(byte[]... parts) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            for (byte[] part : parts) {
                digest.update(part);
            }
            return digest.digest();
        } catch (NoSuchAlgorithmException e) {
            throw new CryptoException("SHA-256 unavailable", e);
        }
    }
}
