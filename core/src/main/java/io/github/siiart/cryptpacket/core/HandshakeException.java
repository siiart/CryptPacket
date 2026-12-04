package io.github.siiart.cryptpacket.core;

/** A negotiation or handshake step failed; the connection must not be upgraded. */
public final class HandshakeException extends Exception {

    public enum Reason {
        UNSUPPORTED_VERSION,
        NO_COMMON_SUITE,
        /** The server offers suites this client knows, but its settings allow none of them. */
        SUITE_DISABLED,
        BAD_MESSAGE,
        PROTOCOL_VIOLATION,
        KEY_CHANGED,
        /** The server has a pin, but not for the suite it now uses (for example after a suite migration). */
        UNPINNED_SUITE,
        UNTRUSTED_KEY,
        INTERNAL
    }

    /**
     * Details of a key the user may approve, so the caller can ask and call {@code TrustStore.replace}.
     * {@code pinnedFingerprint} is null when no key is pinned for the suite yet.
     */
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

    public HandshakeException(Reason reason, String message, KeyChange keyChange) {
        super(message);
        this.reason = reason;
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

    /** Non-null only when {@link #reason()} is {@link Reason#KEY_CHANGED} or {@link Reason#UNPINNED_SUITE}. */
    public KeyChange keyChange() {
        return keyChange;
    }
}
