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

    /** Encrypts the first {@code length} bytes of {@code input} into {@code output}; a key must be set. */
    int encryptWithAd(byte[] ad, byte[] input, int length, byte[] output) {
        return process(Cipher.ENCRYPT_MODE, ad, input, length, output);
    }

    int decryptWithAd(byte[] ad, byte[] input, int length, byte[] output) {
        if (length < TAG_LENGTH) {
            throw new CryptoException("ciphertext shorter than tag");
        }
        return process(Cipher.DECRYPT_MODE, ad, input, length, output);
    }

    private byte[] process(int mode, byte[] ad, byte[] input) {
        return run(mode, ad, () -> cipher.doFinal(input));
    }

    private int process(int mode, byte[] ad, byte[] input, int length, byte[] output) {
        if (key == null) {
            throw new CryptoException("no cipher key");
        }
        return run(mode, ad, () -> cipher.doFinal(input, 0, length, output, 0));
    }

    private interface Operation<T> {
        T run() throws GeneralSecurityException;
    }

    // Every use of the key takes the next nonce, and a failure ends the state.
    private <T> T run(int mode, byte[] ad, Operation<T> operation) {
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
            return operation.run();
        } catch (AEADBadTagException e) {
            failed = true;
            throw new CryptoException("authentication failed", e);
        } catch (GeneralSecurityException e) {
            failed = true;
            throw new CryptoException("cipher failure", e);
        }
    }
}
