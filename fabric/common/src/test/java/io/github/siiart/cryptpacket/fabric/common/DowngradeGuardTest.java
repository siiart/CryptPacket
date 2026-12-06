package io.github.siiart.cryptpacket.fabric.common;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.siiart.cryptpacket.core.identity.IdentityKeys;
import io.github.siiart.cryptpacket.core.identity.IdentityAlgorithm;
import io.github.siiart.cryptpacket.core.netty.RecordLayer;
import io.github.siiart.cryptpacket.core.suite.HandshakeSuite;
import io.github.siiart.cryptpacket.core.suite.NoiseNxSuite;
import io.github.siiart.cryptpacket.core.trust.InMemoryTrustStore;
import io.github.siiart.cryptpacket.core.trust.TrustStore;
import io.netty.channel.embedded.EmbeddedChannel;
import java.util.HashSet;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;

class DowngradeGuardTest {

    private final InMemoryTrustStore trust = new InMemoryTrustStore();
    private final Set<String> choices = new HashSet<>();
    private final PlaintextChoices store = new PlaintextChoices() {
        @Override
        public boolean acceptsPlaintext(String serverId) {
            return choices.contains(serverId);
        }

        @Override
        public void rememberPlaintext(String serverId) {
            choices.add(serverId);
        }

        @Override
        public void forgetPlaintext(String serverId) {
            choices.remove(serverId);
        }
    };
    private final DowngradeGuard guard = new DowngradeGuard(trust, store);

    private static EmbeddedChannel permitted(String serverId) {
        PlaintextPermit permit = new PlaintextPermit();
        permit.grant(serverId);
        EmbeddedChannel channel = new EmbeddedChannel();
        permit.begin(serverId, channel);
        return channel;
    }

    private static EmbeddedChannel encrypted(EmbeddedChannel channel) throws Exception {
        NoiseNxSuite suite = new NoiseNxSuite();
        HandshakeSuite.ClientSession client = suite.newClient(new byte[] {1});
        HandshakeSuite.ServerSession server = suite.newServer(new byte[] {1}, IdentityKeys.generate(IdentityAlgorithm.DEFAULT));
        client.receive(server.respond(client.firstMessage()));
        RecordLayer.installDecoder(channel.pipeline(), client.transport());
        return channel;
    }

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

        assertTrue(guard.refusal("a:25565", encrypted(new EmbeddedChannel())).isEmpty());
    }

    @Test
    void aStrippedLayerCanBeAllowedByThePlayer() {
        trust.pinIfAbsent("a:25565", "suite", "SHA256:x");
        assertTrue(guard.refusal("a:25565", new EmbeddedChannel()).orElseThrow().mayBeAllowed());
    }

    @Test
    void anAllowedConnectionPassesWithoutALayerAndKeepsThePin() {
        trust.pinIfAbsent("a:25565", "suite", "SHA256:x");

        assertTrue(guard.refusal("a:25565", permitted("a:25565")).isEmpty());
        assertEquals(Optional.of("SHA256:x"), trust.pinned("a:25565", "suite"));
        // Allowing alone remembers nothing: the join has not happened yet.
        assertTrue(guard.refusal("a:25565", new EmbeddedChannel()).isPresent());
    }

    @Test
    void anAllowedJoinIsRememberedForLaterConnections() {
        trust.pinIfAbsent("a:25565", "suite", "SHA256:x");

        assertTrue(guard.joined("a:25565", permitted("a:25565")));

        assertTrue(guard.refusal("a:25565", new EmbeddedChannel()).isEmpty());
        assertEquals(Optional.of("SHA256:x"), trust.pinned("a:25565", "suite"));
    }

    @Test
    void aJoinThatWasNotAllowedOrWasEncryptedRemembersNothing() throws Exception {
        assertFalse(guard.joined("a:25565", new EmbeddedChannel()));
        assertFalse(guard.joined("a:25565", encrypted(permitted("a:25565"))));
        assertTrue(choices.isEmpty());
    }

    @Test
    void theChoiceEndsWhenTheServerOffersEncryptionAgain() {
        trust.pinIfAbsent("a:25565", "suite", "SHA256:x");
        guard.joined("a:25565", permitted("a:25565"));

        guard.encryptionOffered("a:25565");

        assertTrue(guard.refusal("a:25565", new EmbeddedChannel()).isPresent());
    }

    @Test
    void refusesWhenTheTrustDataCannotBeRead() {
        TrustStore broken = brokenStore();
        choices.add("a:25565");
        EmbeddedChannel allowed = permitted("a:25565");

        // Not something the player can wave through: it is unknown whether the server is pinned.
        assertFalse(new DowngradeGuard(broken, store).refusal("a:25565", new EmbeddedChannel()).orElseThrow()
                .mayBeAllowed());
        assertTrue(new DowngradeGuard(broken, store).refusal("a:25565", allowed).isPresent());
    }

    private static TrustStore brokenStore() {
        return new TrustStore() {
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
    }
}
