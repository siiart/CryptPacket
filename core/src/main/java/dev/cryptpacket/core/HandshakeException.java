package dev.cryptpacket.core;

/** A negotiation or handshake step failed; the connection must not be upgraded. */
public final class HandshakeException extends Exception {

    public enum Reason {
        UNSUPPORTED_VERSION,
        NO_COMMON_SUITE,
        BAD_MESSAGE,
        PROTOCOL_VIOLATION,
        KEY_CHANGED,
        UNTRUSTED_KEY,
        INTERNAL
    }

    private final Reason reason;

    public HandshakeException(Reason reason, String message) {
        super(message);
        this.reason = reason;
    }

    public HandshakeException(Reason reason, String message, Throwable cause) {
        super(message, cause);
        this.reason = reason;
    }

    public Reason reason() {
        return reason;
    }
}
