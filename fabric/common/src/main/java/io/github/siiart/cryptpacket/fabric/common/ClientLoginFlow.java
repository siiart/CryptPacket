package io.github.siiart.cryptpacket.fabric.common;

import io.github.siiart.cryptpacket.core.HandshakeException;
import io.github.siiart.cryptpacket.core.HandshakeException.Reason;
import io.github.siiart.cryptpacket.core.negotiation.ClientNegotiator;
import io.github.siiart.cryptpacket.core.negotiation.ClientPolicy;
import io.github.siiart.cryptpacket.core.netty.RecordLayer;
import io.github.siiart.cryptpacket.core.record.RecordCipher;
import io.github.siiart.cryptpacket.core.suite.SuiteRegistry;
import io.github.siiart.cryptpacket.core.trust.TrustStore;
import io.netty.channel.Channel;

/** The client's side of one login. Not thread-safe; used from the connection's event loop. */
public final class ClientLoginFlow {

    private final ClientNegotiator negotiator;
    private final TrustStore trust;
    private final String serverId;
    private final PendingApproval approvals;
    private boolean upgraded;

    public ClientLoginFlow(SuiteRegistry registry, ClientPolicy policy, TrustStore trust, String serverId,
            PendingApproval approvals) {
        this.negotiator = new ClientNegotiator(registry, policy, trust, serverId);
        this.trust = trust;
        this.serverId = serverId;
        this.approvals = approvals;
    }

    /**
     * Handles the first query. Returns the reply payload, or null to answer "not understood" so an unpinned server
     * that offers nothing usable is treated as a vanilla server.
     */
    public byte[] onHello(byte[] payload) throws HandshakeException {
        try {
            return negotiator.onHello(payload);
        } catch (HandshakeException e) {
            boolean incompatible = e.reason() == Reason.UNSUPPORTED_VERSION || e.reason() == Reason.NO_COMMON_SUITE;
            if (incompatible && !pinnedOrUnknown()) {
                return null;
            }
            throw e;
        }
    }

    /** Handles the second query and installs the record layer; returns the reply payload. */
    public byte[] onHandshake(byte[] payload, Channel channel) throws HandshakeException {
        try {
            byte[] reply = negotiator.onServerHandshake(payload);
            RecordLayer.requireNoPendingInput(channel.pipeline());
            RecordCipher cipher = negotiator.transport();
            RecordLayer.installDecoder(channel.pipeline(), cipher);
            RecordLayer.installEncoderAfterNextWrite(channel.pipeline(), cipher);
            channel.attr(RecordLayer.SUITE).set(negotiator.suite());
            upgraded = true;
            return reply;
        } catch (HandshakeException e) {
            if (e.keyChange() != null) {
                approvals.offer(e.keyChange());
            }
            throw e;
        }
    }

    public boolean upgraded() {
        return upgraded;
    }

    // Unreadable trust data must never allow the vanilla fallback.
    private boolean pinnedOrUnknown() {
        try {
            return trust.expectsSecure(serverId);
        } catch (RuntimeException e) {
            return true;
        }
    }
}
