package io.github.siiart.cryptpacket.fabric.common;

import io.github.siiart.cryptpacket.core.HandshakeException.KeyChange;
import io.github.siiart.cryptpacket.core.trust.TrustStore;
import java.util.Optional;
import java.util.function.LongSupplier;

/** Holds the most recent key change so the disconnect screen can offer to approve it. */
public final class PendingApproval {

    /** How long the disconnect screen keeps offering the button; long enough to compare fingerprints. */
    private static final long OFFER_NANOS = 10L * 60 * 1_000_000_000L;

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

    /** The request to offer now; empty once {@link #OFFER_NANOS} have passed since it was made. */
    public synchronized Optional<Request> peek() {
        if (request != null && clock.getAsLong() - offeredAt > OFFER_NANOS) {
            return Optional.empty();
        }
        return Optional.ofNullable(request);
    }

    /**
     * Replaces the pin if {@code approved} is still the latest request. A confirmation that was opened in time can
     * be completed after the offer window has passed; a newer key change for any server supersedes it.
     */
    public synchronized boolean approve(Request approved, TrustStore trust) {
        if (!approved.equals(request)) {
            return false;
        }
        trust.replace(approved.serverId(), approved.suiteId(), approved.presentedFingerprint());
        request = null;
        return true;
    }
}
