package io.github.siiart.cryptpacket.core.record;

/**
 * Authenticated encryption of discrete records. Implementations keep
 * independent state per direction and are not thread-safe.
 */
public interface RecordCipher {

    /** Bytes added to every sealed record. */
    int overhead();

    byte[] seal(byte[] plaintext);

    /** Throws {@link io.github.siiart.cryptpacket.core.crypto.CryptoException} when authentication fails. */
    byte[] open(byte[] record);
}
