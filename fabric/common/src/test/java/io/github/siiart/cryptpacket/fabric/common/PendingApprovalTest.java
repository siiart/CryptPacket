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
                approvals.peek());

        now.set(5 * MINUTE);
        assertTrue(approvals.peek().isPresent());

        now.set(11 * MINUTE);
        assertTrue(approvals.peek().isEmpty());
    }

    @Test
    void aConfirmationOpenedInTimeCanBeCompletedAfterTheOfferExpired() {
        InMemoryTrustStore trust = new InMemoryTrustStore();
        trust.pinIfAbsent("a:25565", "suite", "SHA256:old");
        approvals.offer(change);
        PendingApproval.Request request = approvals.peek().orElseThrow();

        now.set(30 * MINUTE);

        assertTrue(approvals.approve(request, trust));
        assertEquals(Optional.of("SHA256:new"), trust.pinned("a:25565", "suite"));
    }

    @Test
    void aNewOfferReplacesTheOldOne() {
        approvals.offer(change);
        approvals.offer(new KeyChange("b:25565", "suite", "SHA256:x", "SHA256:y"));
        assertEquals("b:25565", approvals.peek().orElseThrow().serverId());
    }

    @Test
    void approvingReplacesThePinAndClearsTheRequest() {
        InMemoryTrustStore trust = new InMemoryTrustStore();
        trust.pinIfAbsent("a:25565", "suite", "SHA256:old");
        approvals.offer(change);

        assertTrue(approvals.approve(approvals.peek().orElseThrow(), trust));

        assertEquals(Optional.of("SHA256:new"), trust.pinned("a:25565", "suite"));
        assertTrue(approvals.peek().isEmpty());
    }

    @Test
    void approvingAStaleRequestDoesNothing() {
        InMemoryTrustStore trust = new InMemoryTrustStore();
        trust.pinIfAbsent("a:25565", "suite", "SHA256:old");
        approvals.offer(change);
        PendingApproval.Request request = approvals.peek().orElseThrow();
        approvals.offer(new KeyChange("b:25565", "suite", "SHA256:x", "SHA256:y"));

        assertFalse(approvals.approve(request, trust));

        assertEquals(Optional.of("SHA256:old"), trust.pinned("a:25565", "suite"));
    }
}
