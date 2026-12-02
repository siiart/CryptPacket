package io.github.siiart.cryptpacket.core.trust;

import java.util.Optional;

/** Client-side pins of server identity keys, stored as {@link Fingerprint} strings. */
public interface TrustStore {

    Optional<String> pinned(String serverId, String suiteId);

    /** Atomically stores the fingerprint unless one exists for the server and suite; true if stored. */
    boolean pinIfAbsent(String serverId, String suiteId, String fingerprint);

    /** Overwrites a pin after the user explicitly approved a changed key. */
    void replace(String serverId, String suiteId, String fingerprint);

    /** True once any key has been pinned for the server; used to refuse downgrades. */
    boolean expectsSecure(String serverId);
}
