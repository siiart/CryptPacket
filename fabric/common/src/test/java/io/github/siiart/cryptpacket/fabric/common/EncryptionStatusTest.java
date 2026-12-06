package io.github.siiart.cryptpacket.fabric.common;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.siiart.cryptpacket.core.identity.IdentityKeys;
import io.github.siiart.cryptpacket.core.identity.IdentityAlgorithm;
import io.github.siiart.cryptpacket.core.HandshakeException;
import io.github.siiart.cryptpacket.core.negotiation.ClientPolicy;
import io.github.siiart.cryptpacket.core.negotiation.ServerNegotiator;
import io.github.siiart.cryptpacket.core.suite.NoiseNxSuite;
import io.github.siiart.cryptpacket.core.suite.SuiteRegistry;
import io.github.siiart.cryptpacket.core.trust.InMemoryTrustStore;
import io.netty.channel.embedded.EmbeddedChannel;
import io.netty.channel.local.LocalAddress;
import java.net.SocketAddress;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class EncryptionStatusTest {

    private static final String SUITE = NoiseNxSuite.DEFAULT_ID;

    @Test
    void saysNothingWithoutAConnection() {
        assertEquals(Optional.empty(), EncryptionStatus.line(null));
    }

    @Test
    void reportsAPlainConnection() {
        String line = EncryptionStatus.line(new EmbeddedChannel()).orElseThrow();
        assertTrue(line.contains("not encrypted"), line);
    }

    @Test
    void reportsTheNegotiatedSuiteOfAnEncryptedConnection() throws HandshakeException {
        SuiteRegistry registry = SuiteRegistry.of(new NoiseNxSuite());
        ServerNegotiator server = new ServerNegotiator(registry, List.of(SUITE),
                suite -> IdentityKeys.generate(IdentityAlgorithm.DEFAULT));
        ClientLoginFlow flow = new ClientLoginFlow(registry, new ClientPolicy(List.of(SUITE), true),
                new InMemoryTrustStore(), "example.com:25565", new PendingApproval(System::nanoTime));
        EmbeddedChannel channel = new EmbeddedChannel();

        flow.onHandshake(server.onSelection(flow.onHello(server.hello())), channel);

        String line = EncryptionStatus.line(channel).orElseThrow();
        assertTrue(line.contains("encrypted") && !line.contains("not encrypted"), line);
        assertTrue(line.contains("(" + SUITE + ")"), line);
    }

    @Test
    void saysWhenCryptPacketIsTurnedOff() {
        EmbeddedChannel channel = new EmbeddedChannel();
        ConnectionSwitch.decide(channel, false);
        String line = EncryptionStatus.line(channel).orElseThrow();
        assertTrue(line.contains("off"), line);
    }

    @Test
    void staysSilentForTheIntegratedServer() {
        EmbeddedChannel local = new EmbeddedChannel() {
            @Override
            protected SocketAddress remoteAddress0() {
                return new LocalAddress("integrated");
            }
        };
        assertEquals(Optional.empty(), EncryptionStatus.line(local));
    }
}
