package io.github.siiart.cryptpacket.core.trust;

import java.util.Optional;

/** Client-side pins of server identity keys, stored as {@link Fingerprint} strings. */
public interface TrustStore {

    Optional<String> pinned(String serverId, String suiteId);

    /** Atomically stores the fingerprint unless one exists for the server and suite; true if stored. */
    boolean pinIfAbsent(String serverId, String suiteId, String fingerprint);

    /** True if the server has this fingerprint pinned under any suite. */
    boolean trustsKey(String serverId, String fingerprint);

    /**
     * Records a changed key the user explicitly approved. Every other pin of the server is dropped: they hold the
     * identity that was just replaced, which must not stay acceptable under another suite.
     */
    void replace(String serverId, String suiteId, String fingerprint);

    /** True once any key has been pinned for the server; used to refuse downgrades. */
    boolean expectsSecure(String serverId);
}
