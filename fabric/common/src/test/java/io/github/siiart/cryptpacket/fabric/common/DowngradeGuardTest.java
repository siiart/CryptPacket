package io.github.siiart.cryptpacket.fabric.common;

import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.siiart.cryptpacket.core.netty.RecordLayer;
import io.github.siiart.cryptpacket.core.suite.HandshakeSuite;
import io.github.siiart.cryptpacket.core.suite.NoiseNxSuite;
import io.github.siiart.cryptpacket.core.trust.InMemoryTrustStore;
import io.github.siiart.cryptpacket.core.trust.TrustStore;
import io.netty.channel.embedded.EmbeddedChannel;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class DowngradeGuardTest {

    private final InMemoryTrustStore trust = new InMemoryTrustStore();
    private final DowngradeGuard guard = new DowngradeGuard(trust);

    @Test
    void allowsUnpinnedServersWithoutALayer() {
        assertTrue(guard.refusal("a:25565", new EmbeddedChannel()).isEmpty());
    }

    @Test
    void refusesPinnedServersWithoutALayer() {
        trust.pinIfAbsent("a:25565", "suite", "SHA256:x");
        assertTrue(guard.refusal("a:25565", new EmbeddedChannel()).isPresent());
    }

    @Test
    void allowsPinnedServersWithALayer() throws Exception {
        trust.pinIfAbsent("a:25565", "suite", "SHA256:x");
        NoiseNxSuite suite = new NoiseNxSuite();
        HandshakeSuite.ClientSession client = suite.newClient(new byte[] {1});
        HandshakeSuite.ServerSession server = suite.newServer(new byte[] {1}, suite.generateIdentity());
        client.receive(server.respond(client.firstMessage()));
        EmbeddedChannel channel = new EmbeddedChannel();
        RecordLayer.installDecoder(channel.pipeline(), client.transport());

        assertTrue(guard.refusal("a:25565", channel).isEmpty());
    }

    @Test
    void refusesWhenTheTrustDataCannotBeRead() {
        TrustStore broken = new TrustStore() {
            @Override
            public Optional<String> pinned(String serverId, String suiteId) {
                throw new IllegalStateException("unreadable");
            }

            @Override
            public boolean pinIfAbsent(String serverId, String suiteId, String fingerprint) {
                throw new IllegalStateException("unreadable");
            }

            @Override
            public boolean trustsKey(String serverId, String fingerprint) {
                throw new IllegalStateException("unreadable");
            }

            @Override
            public void replace(String serverId, String suiteId, String fingerprint) {
                throw new IllegalStateException("unreadable");
            }

            @Override
            public boolean expectsSecure(String serverId) {
                throw new IllegalStateException("unreadable");
            }
        };
        assertTrue(new DowngradeGuard(broken).refusal("a:25565", new EmbeddedChannel()).isPresent());
    }
}
