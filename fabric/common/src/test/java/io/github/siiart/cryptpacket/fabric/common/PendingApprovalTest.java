package io.github.siiart.cryptpacket.fabric.common;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.siiart.cryptpacket.core.HandshakeException.KeyChange;
import io.github.siiart.cryptpacket.core.trust.InMemoryTrustStore;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;

class PendingApprovalTest {

    private static final long MINUTE = 60L * 1_000_000_000L;

    private final AtomicLong now = new AtomicLong();
    private final PendingApproval approvals = new PendingApproval(now::get);
    private final KeyChange change = new KeyChange("a:25565", "suite", "SHA256:old", "SHA256:new");

    @Test
    void offeredChangesAreVisibleUntilTheyExpire() {
        approvals.offer(change);
        assertEquals(Optional.of(new PendingApproval.Request("a:25565", "suite", "SHA256:old", "SHA256:new")),
                approvals.take());

        approvals.offer(change);
        now.set(5 * MINUTE);
        assertTrue(approvals.take().isPresent());

        approvals.offer(change);
        now.set(16 * MINUTE);
        assertTrue(approvals.take().isEmpty());
    }

    @Test
    void anOfferIsHandedOutOnce() {
        approvals.offer(change);
        assertTrue(approvals.take().isPresent());
        assertTrue(approvals.take().isEmpty(), "a later, unrelated disconnect must not offer it again");

        approvals.offer(change);
        assertTrue(approvals.take().isPresent(), "refused again, so offered again");
    }

    @Test
    void aNewLoginDropsAnOfferThatWasNeverShown() {
        approvals.offer(change);
        approvals.begin();
        assertTrue(approvals.take().isEmpty());
    }

    @Test
    void aConfirmationOpenedInTimeCanBeCompletedAfterTheOfferExpired() {
        InMemoryTrustStore trust = new InMemoryTrustStore();
        trust.pinIfAbsent("a:25565", "suite", "SHA256:old");
        approvals.offer(change);
        PendingApproval.Request request = approvals.take().orElseThrow();

        now.set(30 * MINUTE);

        assertTrue(approvals.approve(request, trust));
        assertEquals(Optional.of("SHA256:new"), trust.pinned("a:25565", "suite"));
    }

    @Test
    void aNewOfferReplacesTheOldOne() {
        approvals.offer(change);
        approvals.offer(new KeyChange("b:25565", "suite", "SHA256:x", "SHA256:y"));
        assertEquals("b:25565", approvals.take().orElseThrow().serverId());
    }

    @Test
    void approvingReplacesThePinAndClearsTheRequest() {
        InMemoryTrustStore trust = new InMemoryTrustStore();
        trust.pinIfAbsent("a:25565", "suite", "SHA256:old");
        approvals.offer(change);

        PendingApproval.Request request = approvals.take().orElseThrow();
        assertTrue(approvals.approve(request, trust));

        assertEquals(Optional.of("SHA256:new"), trust.pinned("a:25565", "suite"));
        assertFalse(approvals.approve(request, trust));
    }

    @Test
    void approvingAStaleRequestDoesNothing() {
        InMemoryTrustStore trust = new InMemoryTrustStore();
        trust.pinIfAbsent("a:25565", "suite", "SHA256:old");
        approvals.offer(change);
        PendingApproval.Request request = approvals.take().orElseThrow();
        approvals.offer(new KeyChange("b:25565", "suite", "SHA256:x", "SHA256:y"));

        assertFalse(approvals.approve(request, trust));

        assertEquals(Optional.of("SHA256:old"), trust.pinned("a:25565", "suite"));
    }
}
