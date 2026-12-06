package io.github.siiart.cryptpacket.core.negotiation;

import io.github.siiart.cryptpacket.core.HandshakeException;
import io.github.siiart.cryptpacket.core.HandshakeException.Reason;
import io.github.siiart.cryptpacket.core.record.RecordCipher;
import io.github.siiart.cryptpacket.core.suite.HandshakeSuite;
import io.github.siiart.cryptpacket.core.suite.IdentityProvider;
import io.github.siiart.cryptpacket.core.suite.SuiteIds;
import io.github.siiart.cryptpacket.core.suite.SuiteRegistry;
import java.util.HashSet;
import java.util.List;
import java.util.function.Supplier;

/**
 * Server side of the negotiation. One instance per connection; not thread-safe.
 * Call order: {@link #hello()}, {@link #onSelection}, {@link #onConfirmation}.
 * Any failure is terminal; later calls are rejected.
 */
public final class ServerNegotiator {

    private static final int MAX_OFFERED = 16;

    private enum State { NEW, HELLO_SENT, HANDSHAKE_SENT, DONE, FAILED }

    private interface Step<T> {
        T run() throws HandshakeException;
    }

    private final SuiteRegistry registry;
    private final List<String> offered;
    private final IdentityProvider identities;
    private State state = State.NEW;
    private byte[] helloBytes;
    private HandshakeSuite.ServerSession session;

    public ServerNegotiator(SuiteRegistry registry, List<String> offered, IdentityProvider identities) {
        this(registry, validated(registry, offered), identities, true);
    }

    private ServerNegotiator(SuiteRegistry registry, List<String> offered, IdentityProvider identities,
            boolean validated) {
        this.registry = registry;
        this.offered = offered;
        this.identities = identities;
    }

    /**
     * A source of negotiators for one connection each. The suites are checked once, here, and not again for every
     * connection; the same exceptions as the constructor's are thrown.
     */
    public static Supplier<ServerNegotiator> factory(SuiteRegistry registry, List<String> offered,
            IdentityProvider identities) {
        List<String> checked = validated(registry, offered);
        return () -> new ServerNegotiator(registry, checked, identities, true);
    }

    private static List<String> validated(SuiteRegistry registry, List<String> offered) {
        if (offered.isEmpty() || offered.size() > MAX_OFFERED) {
            throw new IllegalArgumentException("offered suite count must be 1.." + MAX_OFFERED);
        }
        if (new HashSet<>(offered).size() != offered.size()) {
            throw new IllegalArgumentException("duplicate offered suite");
        }
        for (String id : offered) {
            SuiteIds.require(id);
            if (registry.find(id).isEmpty()) {
                throw new IllegalArgumentException("unknown suite: " + id);
            }
        }
        return List.copyOf(offered);
    }

    /** Payload of the first login query. */
    public byte[] hello() throws HandshakeException {
        return guarded(() -> {
            require(State.NEW);
            helloBytes = Messages.encodeHello(offered);
            state = State.HELLO_SENT;
            return helloBytes.clone();
        });
    }

    /** Consumes the client's selection; returns the payload of the second login query. */
    public byte[] onSelection(byte[] payload) throws HandshakeException {
        return guarded(() -> {
            requirePayload(payload);
            require(State.HELLO_SENT);
            Messages.Selection selection = Messages.decodeSelection(payload);
            if (!offered.contains(selection.suite())) {
                throw new HandshakeException(Reason.NO_COMMON_SUITE, "suite was not offered");
            }
            HandshakeSuite suite = registry.find(selection.suite()).orElseThrow();
            byte[] prologue = Messages.prologue(helloBytes, selection.suite());
            session = suite.newServer(prologue, identities.identityFor(suite));
            byte[] reply = session.respond(selection.handshake());
            state = State.HANDSHAKE_SENT;
            return reply;
        });
    }

    /** Consumes the client's final acknowledgement and returns the record cipher to install, once. */
    public RecordCipher onConfirmation(byte[] payload) throws HandshakeException {
        return guarded(() -> {
            requirePayload(payload);
            require(State.HANDSHAKE_SENT);
            if (payload.length != 0) {
                throw new HandshakeException(Reason.PROTOCOL_VIOLATION, "unexpected confirmation payload");
            }
            RecordCipher transport = session.transport();
            session = null;
            state = State.DONE;
            return transport;
        });
    }

    private <T> T guarded(Step<T> step) throws HandshakeException {
        if (state == State.FAILED) {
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
        state = State.FAILED;
        session = null;
    }

    private static void requirePayload(byte[] payload) throws HandshakeException {
        if (payload == null) {
            throw new HandshakeException(Reason.PROTOCOL_VIOLATION, "missing payload");
        }
    }

    private void require(State expected) throws HandshakeException {
        if (state != expected) {
            throw new HandshakeException(Reason.PROTOCOL_VIOLATION, "unexpected step in state " + state);
        }
    }
}