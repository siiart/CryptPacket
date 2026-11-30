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

    /** Details of a changed server key, so the caller can ask the user and call {@code TrustStore.replace}. */
    public record KeyChange(String serverId, String suiteId, String pinnedFingerprint, String presentedFingerprint) {
    }

    private final Reason reason;
    private final KeyChange keyChange;

    public HandshakeException(Reason reason, String message) {
        super(message);
        this.reason = reason;
        this.keyChange = null;
    }

    public HandshakeException(String message, KeyChange keyChange) {
        super(message);
        this.reason = Reason.KEY_CHANGED;
        this.keyChange = keyChange;
    }

    public HandshakeException(Reason reason, String message, Throwable cause) {
        super(message, cause);
        this.reason = reason;
        this.keyChange = null;
    }

    public Reason reason() {
        return reason;
    }

    /** Non-null only when {@link #reason()} is {@link Reason#KEY_CHANGED}. */
    public KeyChange keyChange() {
        return keyChange;
    }
}
