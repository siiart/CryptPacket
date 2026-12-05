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
    private boolean shown;

    public PendingApproval(LongSupplier clock) {
        this.clock = clock;
    }

    public synchronized void offer(KeyChange change) {
        request = new Request(change.serverId(), change.suiteId(), change.pinnedFingerprint(),
                change.presentedFingerprint());
        offeredAt = clock.getAsLong();
        shown = false;
    }

    /**
     * The request to offer on the disconnect screen being opened. Each key change is handed out once, so that a later,
     * unrelated disconnect does not offer it again; empty too once {@link #OFFER_NANOS} have passed since it was made.
     */
    public synchronized Optional<Request> take() {
        if (request == null || shown || clock.getAsLong() - offeredAt > OFFER_NANOS) {
            return Optional.empty();
        }
        shown = true;
        return Optional.of(request);
    }

    /** A new login starts: a key change that was never shown belongs to an earlier connection. */
    public synchronized void begin() {
        shown = true;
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
