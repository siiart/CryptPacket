package io.github.siiart.cryptpacket.core.negotiation;

import io.github.siiart.cryptpacket.core.HandshakeException;
import io.github.siiart.cryptpacket.core.HandshakeException.Reason;
import io.github.siiart.cryptpacket.core.record.RecordCipher;
import io.github.siiart.cryptpacket.core.suite.HandshakeSuite;
import io.github.siiart.cryptpacket.core.suite.SuiteRegistry;
import io.github.siiart.cryptpacket.core.trust.Fingerprint;
import io.github.siiart.cryptpacket.core.trust.TrustStore;
import java.util.List;
import java.util.Optional;

/**
 * Client side of the negotiation. One instance per connection; not thread-safe.
 * Call order: {@link #onHello}, {@link #onServerHandshake}, {@link #transport()}.
 * Any failure is terminal; later calls are rejected.
 */
public final class ClientNegotiator {

    private static final byte[] EMPTY = new byte[0];

    private interface Step<T> {
        T run() throws HandshakeException;
    }

    private final SuiteRegistry registry;
    private final ClientPolicy policy;
    private final TrustStore trust;
    private final String serverId;
    private String suiteId;
    private HandshakeSuite.ClientSession session;
    private boolean helloReceived;
    private boolean done;
    private boolean failed;

    public ClientNegotiator(SuiteRegistry registry, ClientPolicy policy, TrustStore trust, String serverId) {
        this.registry = registry;
        this.policy = policy;
        this.trust = trust;
        this.serverId = serverId;
    }

    /** Consumes the first login query; returns the payload of the reply. */
    public byte[] onHello(byte[] payload) throws HandshakeException {
        return guarded(() -> {
            requirePayload(payload);
            if (helloReceived) {
                throw new HandshakeException(Reason.PROTOCOL_VIOLATION, "hello already received");
            }
            helloReceived = true;
            Messages.Hello hello = Messages.decodeHello(payload);
            if (hello.version() != Messages.PROTOCOL_VERSION) {
                throw new HandshakeException(Reason.UNSUPPORTED_VERSION,
                        "server protocol version " + hello.version());
            }
            for (String candidate : hello.suites()) {
                if (policy.acceptedSuites().contains(candidate) && registry.find(candidate).isPresent()) {
                    suiteId = candidate;
                    break;
                }
            }
            if (suiteId == null) {
                List<String> turnedOff = hello.suites().stream().filter(id -> registry.find(id).isPresent()).toList();
                if (!turnedOff.isEmpty()) {
                    throw new HandshakeException(Reason.SUITE_DISABLED,
                            "the server only offers suites that are turned off in your CryptPacket settings: "
                                    + String.join(", ", turnedOff));
                }
                throw new HandshakeException(Reason.NO_COMMON_SUITE, "no acceptable suite offered");
            }
            HandshakeSuite suite = registry.find(suiteId).orElseThrow();
            session = suite.newClient(Messages.prologue(payload, suiteId));
            return Messages.encodeSelection(suiteId, session.firstMessage());
        });
    }

    /** Consumes the second login query, verifies the pinned key; returns the payload of the reply. */
    public byte[] onServerHandshake(byte[] payload) throws HandshakeException {
        return guarded(() -> {
            requirePayload(payload);
            if (session == null || done) {
                throw new HandshakeException(Reason.PROTOCOL_VIOLATION, "unexpected server handshake");
            }
            session.receive(payload);
            verifyServerKey(session.serverPublicKey());
            done = true;
            return EMPTY;
        });
    }

    /** The suite chosen from the server's offer; null before {@link #onHello} has chosen one. */
    public String suite() {
        return suiteId;
    }

    /** Returns the record cipher to install; may be called once, after the negotiation succeeded. */
    public RecordCipher transport() {
        if (!done || failed) {
            throw new IllegalStateException("negotiation not finished");
        }
        if (session == null) {
            throw new IllegalStateException("transport already taken");
        }
        RecordCipher transport = session.transport();
        session = null;
        return transport;
    }

    private void verifyServerKey(byte[] key) throws HandshakeException {
        String fingerprint = Fingerprint.of(key);
        Optional<String> pinned = trust.pinned(serverId, suiteId);
        if (pinned.isEmpty() && trust.trustsKey(serverId, fingerprint)) {
            // The handshake proved the server holds a key already trusted for it, only under another suite.
            trust.pinIfAbsent(serverId, suiteId, fingerprint);
            pinned = trust.pinned(serverId, suiteId);
        }
        if (pinned.isEmpty()) {
            if (!policy.trustOnFirstUse()) {
                throw new HandshakeException(Reason.UNTRUSTED_KEY, "unknown server key " + fingerprint);
            }
            if (trust.expectsSecure(serverId)) {
                // Never pinned silently: a downgrade to a suite the attacker controls looks the same.
                throw new HandshakeException(Reason.UNPINNED_SUITE, "no key pinned for suite " + suiteId + ", now "
                        + fingerprint, new HandshakeException.KeyChange(serverId, suiteId, null, fingerprint));
            }
            if (trust.pinIfAbsent(serverId, suiteId, fingerprint)) {
                return;
            }
            pinned = trust.pinned(serverId, suiteId);
        }
        if (pinned.isEmpty() || !pinned.get().equals(fingerprint)) {
            throw new HandshakeException("server key changed, now " + fingerprint,
                    new HandshakeException.KeyChange(serverId, suiteId, pinned.orElse(null), fingerprint));
        }
    }

    private <T> T guarded(Step<T> step) throws HandshakeException {
        if (failed) {
            throw new HandshakeException(Reason.PROTOCOL_VIOLATION, "negotiation failed");
        }
        try {
            return step.run();
        } catch (HandshakeException e) {
            fail();
            throw e;
        } catch (RuntimeException e) {
            fail();
            // The cause is part of the message because callers log only that.
            throw new HandshakeException(Reason.INTERNAL, "internal error: " + e, e);
        }
    }

    private void fail() {
        failed = true;
        session = null;
    }

    private static void requirePayload(byte[] payload) throws HandshakeException {
        if (payload == null) {
            throw new HandshakeException(Reason.PROTOCOL_VIOLATION, "missing payload");
        }
    }
}