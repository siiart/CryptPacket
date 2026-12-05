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

    /**
     * Seals the first {@code length} bytes of {@code plaintext} into {@code record}, which has room for them and the
     * {@link #overhead()}. Returns the length of the record.
     */
    int seal(byte[] plaintext, int length, byte[] record);

    /** Like {@link #open(byte[])} for the first {@code length} bytes; returns the length of the plaintext. */
    int open(byte[] record, int length, byte[] plaintext);
}
