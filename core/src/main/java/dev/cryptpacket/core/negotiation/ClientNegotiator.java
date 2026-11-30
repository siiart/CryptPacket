package dev.cryptpacket.core.negotiation;

import dev.cryptpacket.core.HandshakeException;
import dev.cryptpacket.core.HandshakeException.Reason;
import dev.cryptpacket.core.record.RecordCipher;
import dev.cryptpacket.core.suite.HandshakeSuite;
import dev.cryptpacket.core.suite.SuiteRegistry;
import dev.cryptpacket.core.trust.Fingerprint;
import dev.cryptpacket.core.trust.TrustDecision;
import dev.cryptpacket.core.trust.TrustStore;

/**
 * Client side of the negotiation. One instance per connection; not thread-safe.
 * Call order: {@link #onHello}, {@link #onServerHandshake}, {@link #transport()}.
 */
public final class ClientNegotiator {

    private static final byte[] EMPTY = new byte[0];

    private final SuiteRegistry registry;
    private final ClientPolicy policy;
    private final TrustStore trust;
    private final String serverId;
    private String suiteId;
    private HandshakeSuite.ClientSession session;
    private boolean done;

    public ClientNegotiator(SuiteRegistry registry, ClientPolicy policy, TrustStore trust, String serverId) {
        this.registry = registry;
        this.policy = policy;
        this.trust = trust;
        this.serverId = serverId;
    }

    /** Consumes the first login query; returns the payload of the reply. */
    public byte[] onHello(byte[] payload) throws HandshakeException {
        if (session != null) {
            throw new HandshakeException(Reason.PROTOCOL_VIOLATION, "hello already received");
        }
        Messages.Hello hello = Messages.decodeHello(payload);
        if (hello.version() != Messages.PROTOCOL_VERSION) {
            throw new HandshakeException(Reason.UNSUPPORTED_VERSION, "server protocol version " + hello.version());
        }
        for (String candidate : hello.suites()) {
            if (policy.acceptedSuites().contains(candidate) && registry.find(candidate).isPresent()) {
                suiteId = candidate;
                break;
            }
        }
        if (suiteId == null) {
            throw new HandshakeException(Reason.NO_COMMON_SUITE, "no acceptable suite offered");
        }
        HandshakeSuite suite = registry.find(suiteId).orElseThrow();
        session = suite.newClient(Messages.prologue(payload, suiteId));
        return Messages.encodeSelection(suiteId, session.firstMessage());
    }

    /** Consumes the second login query, verifies the pinned key; returns the payload of the reply. */
    public byte[] onServerHandshake(byte[] payload) throws HandshakeException {
        if (session == null || done) {
            throw new HandshakeException(Reason.PROTOCOL_VIOLATION, "unexpected server handshake");
        }
        session.receive(payload);
        byte[] key = session.serverPublicKey();
        switch (trust.check(serverId, suiteId, key)) {
            case TRUSTED -> { }
            case CHANGED -> throw new HandshakeException(Reason.KEY_CHANGED,
                    "server key changed, now " + Fingerprint.of(key));
            case UNKNOWN -> {
                if (!policy.trustOnFirstUse()) {
                    throw new HandshakeException(Reason.UNTRUSTED_KEY,
                            "unknown server key " + Fingerprint.of(key));
                }
                trust.remember(serverId, suiteId, key);
            }
        }
        done = true;
        return EMPTY;
    }

    public RecordCipher transport() {
        if (!done) {
            throw new IllegalStateException("negotiation not finished");
        }
        return session.transport();
    }
}
