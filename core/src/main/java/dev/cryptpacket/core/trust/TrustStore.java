package dev.cryptpacket.core.trust;

/** Client-side pins of server identity keys. */
public interface TrustStore {

    TrustDecision check(String serverId, String suiteId, byte[] publicKey);

    void remember(String serverId, String suiteId, byte[] publicKey);

    /** True once any key has been pinned for the server; used to refuse downgrades. */
    boolean expectsSecure(String serverId);
}
