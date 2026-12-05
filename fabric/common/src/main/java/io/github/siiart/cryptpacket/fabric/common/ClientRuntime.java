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
    private final Path configFile;
    private final String configError;
    private final FileTrustStore trust;
    private final PendingApproval approvals = new PendingApproval(System::nanoTime);
    private final PlaintextPermit plaintext = new PlaintextPermit();
    private final TransferTarget transfers = new TransferTarget();
    private final DowngradeGuard guard;
    private final String blocked;
    private volatile ClientConfig config;

    private ClientRuntime(Path configFile, ClientConfig config, String configError, FileTrustStore trust) {
        this.configFile = configFile;
        this.config = config;
        this.configError = configError;
        this.trust = trust;
        this.guard = new DowngradeGuard(trust, trust);
        this.blocked = trust.blockedReason().orElse(configError);
    }

    /** Reads {@code cryptpacket.json} and {@code cryptpacket/trust.json} below the config directory. */
    public static ClientRuntime open(Path configDirectory) {
        FileTrustStore trust = FileTrustStore.open(configDirectory.resolve("cryptpacket").resolve("trust.json"));
        Path file = configDirectory.resolve("cryptpacket.json");
        try {
            return new ClientRuntime(file, ClientConfig.load(file), null, trust);
        } catch (IOException e) {
            return new ClientRuntime(file, ClientConfig.defaults(), e.getMessage(), trust);
        }
    }

    /** Set when configuration or trust data is unreadable; connections must then be refused. */
    public Optional<String> blockedReason() {
        return Optional.ofNullable(blocked);
    }

    /** Set when {@code cryptpacket.json} could not be read; it is then never overwritten. */
    public Optional<String> configError() {
        return Optional.ofNullable(configError);
    }

    public ClientConfig config() {
        return config;
    }

    /** Saves new settings; connections opened from now on use them. */
    public void update(ClientConfig next) throws IOException {
        if (configError != null) {
            throw new IllegalStateException(configError);
        }
        next.save(configFile);
        config = next;
    }

    public ClientLoginFlow newFlow(String serverId) {
        ClientConfig current = config;
        return new ClientLoginFlow(registry, new ClientPolicy(current.suites(), current.trustOnFirstUse()), trust,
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

    public PlaintextPermit plaintext() {
        return plaintext;
    }

    public TransferTarget transfers() {
        return transfers;
    }
}
