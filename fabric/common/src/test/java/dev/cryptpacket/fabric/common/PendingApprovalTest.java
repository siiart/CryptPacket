package dev.cryptpacket.fabric.common;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.cryptpacket.core.HandshakeException.KeyChange;
import dev.cryptpacket.core.trust.InMemoryTrustStore;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;

class PendingApprovalTest {

    private static final long SECOND = 1_000_000_000L;

    private final AtomicLong now = new AtomicLong();
    private final PendingApproval approvals = new PendingApproval(now::get);
    private final KeyChange change = new KeyChange("a:25565", "suite", "SHA256:old", "SHA256:new");

    @Test
    void offeredChangesAreVisibleUntilTheyExpire() {
        approvals.offer(change);
        assertEquals(Optional.of(new PendingApproval.Request("a:25565", "suite", "SHA256:old", "SHA256:new")),
                approvals.peek());

        now.set(30 * SECOND);
        assertTrue(approvals.peek().isEmpty());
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

        approvals.approve(approvals.peek().orElseThrow(), trust);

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

        approvals.approve(request, trust);

        assertEquals(Optional.of("SHA256:old"), trust.pinned("a:25565", "suite"));
    }
}
