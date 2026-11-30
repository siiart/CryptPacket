package dev.cryptpacket.core.trust;

public enum TrustDecision {
    /** The key matches the stored pin. */
    TRUSTED,
    /** No pin is stored for this server and suite. */
    UNKNOWN,
    /** A different key is pinned for this server and suite. */
    CHANGED
}
