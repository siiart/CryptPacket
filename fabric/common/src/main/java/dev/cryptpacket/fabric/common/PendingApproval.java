package dev.cryptpacket.fabric.common;

import dev.cryptpacket.core.HandshakeException.KeyChange;
import dev.cryptpacket.core.trust.TrustStore;
import java.util.Optional;
import java.util.function.LongSupplier;

/** Holds the most recent key change for a short time so the disconnect screen can offer to approve it. */
public final class PendingApproval {

    private static final long TTL_NANOS = 15_000_000_000L;

    public record Request(String serverId, String suiteId, String pinnedFingerprint, String presentedFingerprint) {
    }

    private final LongSupplier clock;
    private Request request;
    private long offeredAt;

    public PendingApproval(LongSupplier clock) {
        this.clock = clock;
    }

    public synchronized void offer(KeyChange change) {
        request = new Request(change.serverId(), change.suiteId(), change.pinnedFingerprint(),
                change.presentedFingerprint());
        offeredAt = clock.getAsLong();
    }

    public synchronized Optional<Request> peek() {
        if (request != null && clock.getAsLong() - offeredAt > TTL_NANOS) {
            request = null;
        }
        return Optional.ofNullable(request);
    }

    /** Replaces the pin only if the request is still the current one. */
    public synchronized void approve(Request approved, TrustStore trust) {
        if (!peek().map(approved::equals).orElse(false)) {
            return;
        }
        trust.replace(approved.serverId(), approved.suiteId(), approved.presentedFingerprint());
        request = null;
    }
}
