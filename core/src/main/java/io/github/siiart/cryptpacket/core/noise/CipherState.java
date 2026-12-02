package io.github.siiart.cryptpacket.core.noise;

import io.github.siiart.cryptpacket.core.crypto.CryptoException;
import java.security.GeneralSecurityException;
import javax.crypto.AEADBadTagException;
import javax.crypto.Cipher;
import javax.crypto.spec.SecretKeySpec;

/**
 * Noise CipherState. Not thread-safe: each instance must be used from a single
 * thread at a time.
 */
final class CipherState {

    static final int KEY_LENGTH = 32;
    static final int TAG_LENGTH = 16;

    private final NoiseCipher kind;
    private final Cipher cipher;
    private SecretKeySpec key;
    private long nonce;
    private boolean failed;

    CipherState(NoiseCipher kind) {
        this.kind = kind;
        try {
            this.cipher = Cipher.getInstance(kind.transformation());
        } catch (GeneralSecurityException e) {
            throw new CryptoException(kind.transformation() + " unavailable", e);
        }
    }

    void initializeKey(byte[] newKey) {
        if (newKey.length != KEY_LENGTH) {
            throw new CryptoException("cipher key must be 32 bytes");
        }
        this.key = new SecretKeySpec(newKey, kind.keyAlgorithm());
        this.nonce = 0;
    }

    byte[] encryptWithAd(byte[] ad, byte[] plaintext) {
        if (key == null) {
            return plaintext;
        }
        return process(Cipher.ENCRYPT_MODE, ad, plaintext);
    }

    byte[] decryptWithAd(byte[] ad, byte[] ciphertext) {
        if (key == null) {
            return ciphertext;
        }
        if (ciphertext.length < TAG_LENGTH) {
            throw new CryptoException("ciphertext shorter than tag");
        }
        return process(Cipher.DECRYPT_MODE, ad, ciphertext);
    }

    private byte[] process(int mode, byte[] ad, byte[] input) {
        if (failed) {
            throw new CryptoException("cipher state failed");
        }
        if (nonce == -1L) {
            throw new CryptoException("nonce exhausted");
        }
        long current = nonce++;
        try {
            cipher.init(mode, key, kind.parameters(current));
            cipher.updateAAD(ad);
            return cipher.doFinal(input);
        } catch (AEADBadTagException e) {
            failed = true;
            throw new CryptoException("authentication failed", e);
        } catch (GeneralSecurityException e) {
            failed = true;
            throw new CryptoException("cipher failure", e);
        }
    }
}
