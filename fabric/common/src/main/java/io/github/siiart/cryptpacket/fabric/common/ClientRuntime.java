package io.github.siiart.cryptpacket.fabric.common;

import io.github.siiart.cryptpacket.core.negotiation.ClientPolicy;
import io.github.siiart.cryptpacket.core.suite.SuiteRegistry;
import io.github.siiart.cryptpacket.core.trust.TrustStore;
import java.io.IOException;
import java.nio.file.Path;
import java.util.Optional;

/** Everything a client adapter needs; created once at startup. */
public final class ClientRuntime {

    private final SuiteRegistry registry = SuiteRegistry.defaults();
    private final ClientConfig config;
    private final FileTrustStore trust;
    private final PendingApproval approvals = new PendingApproval(System::nanoTime);
    private final DowngradeGuard guard;
    private final String blocked;

    private ClientRuntime(ClientConfig config, FileTrustStore trust, String blocked) {
        this.config = config;
        this.trust = trust;
        this.guard = new DowngradeGuard(trust);
        this.blocked = blocked;
    }

    /** Reads {@code cryptpacket.json} and {@code cryptpacket/trust.json} below the config directory. */
    public static ClientRuntime open(Path configDirectory) {
        FileTrustStore trust = FileTrustStore.open(configDirectory.resolve("cryptpacket").resolve("trust.json"));
        String blocked = trust.blockedReason().orElse(null);
        ClientConfig config = ClientConfig.defaults();
        try {
            config = ClientConfig.load(configDirectory.resolve("cryptpacket.json"));
        } catch (IOException e) {
            blocked = blocked != null ? blocked : e.getMessage();
        }
        return new ClientRuntime(config, trust, blocked);
    }

    /** Set when configuration or trust data is unreadable; connections must then be refused. */
    public Optional<String> blockedReason() {
        return Optional.ofNullable(blocked);
    }

    public ClientLoginFlow newFlow(String serverId) {
        return new ClientLoginFlow(registry, new ClientPolicy(config.suites(), config.trustOnFirstUse()), trust,
                serverId, approvals);
    }

    public DowngradeGuard guard() {
        return guard;
    }

    public TrustStore trust() {
        return trust;
    }

    public PendingApproval approvals() {
        return approvals;
    }
}
