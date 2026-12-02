package io.github.siiart.cryptpacket.core.crypto;

/** Raised when a cryptographic operation or a handshake message is invalid. */
public final class CryptoException extends RuntimeException {

    public CryptoException(String message) {
        super(message);
    }

    public CryptoException(String message, Throwable cause) {
        super(message, cause);
    }
}
