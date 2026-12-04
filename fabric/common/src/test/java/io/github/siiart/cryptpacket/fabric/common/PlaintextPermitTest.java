package io.github.siiart.cryptpacket.fabric.common;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.netty.channel.embedded.EmbeddedChannel;
import java.util.Optional;
import org.junit.jupiter.api.Test;

/** The player's one-time permission to join a pinned server that stopped encrypting. */
class PlaintextPermitTest {

    private static final String SERVER = "a:25565";

    private final PlaintextPermit permit = new PlaintextPermit();

    private boolean connect(String serverId) {
        EmbeddedChannel channel = new EmbeddedChannel();
        permit.begin(serverId, channel);
        return PlaintextPermit.allows(channel);
    }

    @Test
    void nothingIsAllowedWithoutAGrant() {
        assertFalse(connect(SERVER));
    }

    @Test
    void aGrantCoversOneConnectionOnly() {
        permit.grant(SERVER);
        assertTrue(connect(SERVER));
        assertFalse(connect(SERVER));
    }

    @Test
    void aConnectionToAnotherServerUsesTheGrantUp() {
        permit.grant(SERVER);
        assertFalse(connect("b:25565"));
        assertFalse(connect(SERVER));
    }

    @Test
    void aRevokedGrantAllowsNothing() {
        permit.grant(SERVER);
        permit.revoke();
        assertFalse(connect(SERVER));
    }

    @Test
    void anOfferIsTakenByOneDisconnectScreen() {
        permit.offer(SERVER);
        assertEquals(Optional.of(SERVER), permit.takeOffer());
        assertEquals(Optional.empty(), permit.takeOffer());
    }

    @Test
    void aNewConnectionDropsAnOfferNobodyTook() {
        permit.offer(SERVER);
        connect("b:25565");
        assertEquals(Optional.empty(), permit.takeOffer());
    }

    @Test
    void anOfferAloneAllowsNothing() {
        permit.offer(SERVER);
        assertFalse(connect(SERVER));
    }
}
