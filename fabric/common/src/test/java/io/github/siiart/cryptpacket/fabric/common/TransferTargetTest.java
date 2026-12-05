package io.github.siiart.cryptpacket.fabric.common;

import static org.junit.jupiter.api.Assertions.assertEquals;

import io.netty.channel.embedded.EmbeddedChannel;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class TransferTargetTest {

    private final TransferTarget transfers = new TransferTarget();
    private final EmbeddedChannel channel = new EmbeddedChannel();

    @Test
    void aTransferredConnectionIsIdentifiedByWhereItWasSent() {
        transfers.connecting("Play.Example.com", 25566, true);
        transfers.begin(channel);
        assertEquals(Optional.of("play.example.com:25566"), TransferTarget.of(channel));
    }

    @Test
    void anOrdinaryConnectionKeepsItsServerListEntry() {
        transfers.connecting("play.example.com", 25565, false);
        transfers.begin(channel);
        assertEquals(Optional.empty(), TransferTarget.of(channel));
    }

    @Test
    void theTargetBelongsToOneConnectionOnly() {
        transfers.connecting("play.example.com", 25565, true);
        transfers.begin(channel);

        EmbeddedChannel next = new EmbeddedChannel();
        transfers.begin(next);

        assertEquals(Optional.empty(), TransferTarget.of(next));
    }

    @Test
    void aLaterConnectReplacesATransferThatNeverLoggedIn() {
        transfers.connecting("play.example.com", 25565, true);
        transfers.connecting("other.example.com", 25565, false);
        transfers.begin(channel);
        assertEquals(Optional.empty(), TransferTarget.of(channel));
    }

    @Test
    void forgettingDropsATransferThatNeverLoggedIn() {
        transfers.connecting("play.example.com", 25565, true);
        transfers.forget();
        transfers.begin(channel);
        assertEquals(Optional.empty(), TransferTarget.of(channel));
    }
}
