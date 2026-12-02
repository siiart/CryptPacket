package io.github.siiart.cryptpacket.server;

import io.github.siiart.cryptpacket.core.HandshakeException;
import io.github.siiart.cryptpacket.core.negotiation.ServerNegotiator;
import io.github.siiart.cryptpacket.core.netty.RecordLayer;
import io.github.siiart.cryptpacket.core.record.RecordCipher;
import io.netty.channel.Channel;

/**
 * Drives one login: hello, selection, confirmation, then installs the record layer.
 * Every failure closes the connection; the record layer is never left half-installed.
 * Not thread-safe; all callbacks run on the connection's event loop.
 */
public final class LoginNegotiation {

    /** Shown to a client that cannot encrypt when the server requires it. */
    public static final String REQUIRED_MESSAGE =
            "This server requires CryptPacket encryption. Install the CryptPacket client mod to join.";
    /** Shown when negotiation was attempted but failed. */
    public static final String FAILED_MESSAGE = "CryptPacket could not secure the connection.";

    public enum Outcome { UPGRADED, VANILLA, REJECTED }

    public interface Listener {
        void onOutcome(Outcome outcome, String detail);
    }

    private final ServerNegotiator negotiator;
    private final LoginTransport transport;
    private final boolean requireEncryption;
    private final Listener listener;
    private boolean finished;

    public LoginNegotiation(ServerNegotiator negotiator, LoginTransport transport, boolean requireEncryption,
            Listener listener) {
        this.negotiator = negotiator;
        this.transport = transport;
        this.requireEncryption = requireEncryption;
        this.listener = listener;
    }

    public void start() {
        Channel channel;
        try {
            channel = transport.channel();
        } catch (ChannelUnavailableException e) {
            notSupported("connection channel unavailable: " + e.getMessage());
            return;
        }
        try {
            transport.query(LoginTransport.HELLO, negotiator.hello(), selection -> onSelection(channel, selection));
        } catch (HandshakeException | RuntimeException e) {
            reject("could not start: " + e.getMessage());
        }
    }

    private void onSelection(Channel channel, byte[] selection) {
        if (finished) {
            return;
        }
        if (selection == null) {
            notSupported("client does not support encryption");
            return;
        }
        try {
            byte[] reply = negotiator.onSelection(selection);
            transport.query(LoginTransport.HANDSHAKE, reply, confirmation -> onConfirmation(channel, confirmation));
        } catch (HandshakeException | RuntimeException e) {
            reject("negotiation failed: " + e.getMessage());
        }
    }

    private void onConfirmation(Channel channel, byte[] confirmation) {
        if (finished) {
            return;
        }
        if (confirmation == null) {
            reject("client rejected the handshake");
            return;
        }
        try {
            RecordCipher cipher = negotiator.onConfirmation(confirmation);
            RecordLayer.requireNoPendingInput(channel.pipeline());
            RecordLayer.install(channel.pipeline(), cipher);
        } catch (HandshakeException | RuntimeException e) {
            reject("could not upgrade: " + e.getMessage());
            return;
        }
        finish(Outcome.UPGRADED, "");
    }

    private void notSupported(String detail) {
        if (requireEncryption) {
            reject(detail, REQUIRED_MESSAGE);
        } else {
            finish(Outcome.VANILLA, detail);
        }
    }

    private void reject(String detail) {
        reject(detail, FAILED_MESSAGE);
    }

    private void reject(String detail, String playerMessage) {
        if (finished) {
            return;
        }
        String reported = detail;
        try {
            transport.disconnect(playerMessage);
        } catch (RuntimeException e) {
            reported = detail + " (could not disconnect: " + e.getMessage() + ")";
        }
        finish(Outcome.REJECTED, reported);
    }

    private void finish(Outcome outcome, String detail) {
        if (finished) {
            return;
        }
        finished = true;
        try {
            listener.onOutcome(outcome, detail);
        } catch (RuntimeException ignored) {
            // a faulty listener must not affect the connection
        }
    }
}
