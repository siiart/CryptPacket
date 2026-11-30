package dev.cryptpacket.core.negotiation;

import dev.cryptpacket.core.HandshakeException;
import dev.cryptpacket.core.HandshakeException.Reason;
import dev.cryptpacket.core.record.RecordCipher;
import dev.cryptpacket.core.suite.HandshakeSuite;
import dev.cryptpacket.core.suite.IdentityProvider;
import dev.cryptpacket.core.suite.SuiteRegistry;
import java.util.List;

/**
 * Server side of the negotiation. One instance per connection; not thread-safe.
 * Call order: {@link #hello()}, {@link #onSelection}, {@link #onConfirmation}.
 */
public final class ServerNegotiator {

    private enum State { NEW, HELLO_SENT, HANDSHAKE_SENT, DONE }

    private final SuiteRegistry registry;
    private final List<String> offered;
    private final IdentityProvider identities;
    private State state = State.NEW;
    private byte[] helloBytes;
    private HandshakeSuite.ServerSession session;

    public ServerNegotiator(SuiteRegistry registry, List<String> offered, IdentityProvider identities) {
        for (String id : offered) {
            if (registry.find(id).isEmpty()) {
                throw new IllegalArgumentException("unknown suite: " + id);
            }
        }
        this.registry = registry;
        this.offered = List.copyOf(offered);
        this.identities = identities;
    }

    /** Payload of the first login query. */
    public byte[] hello() throws HandshakeException {
        require(State.NEW);
        helloBytes = Messages.encodeHello(offered);
        state = State.HELLO_SENT;
        return helloBytes.clone();
    }

    /** Consumes the client's selection; returns the payload of the second login query. */
    public byte[] onSelection(byte[] payload) throws HandshakeException {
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
    }

    /** Consumes the client's final acknowledgement and returns the record cipher to install. */
    public RecordCipher onConfirmation(byte[] payload) throws HandshakeException {
        require(State.HANDSHAKE_SENT);
        if (payload.length != 0) {
            throw new HandshakeException(Reason.PROTOCOL_VIOLATION, "unexpected confirmation payload");
        }
        state = State.DONE;
        return session.transport();
    }

    private void require(State expected) throws HandshakeException {
        if (state != expected) {
            throw new HandshakeException(Reason.PROTOCOL_VIOLATION, "unexpected step in state " + state);
        }
    }
}
