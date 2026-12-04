package io.github.siiart.cryptpacket.fabric.common;

import io.github.siiart.cryptpacket.core.netty.RecordLayer;
import io.github.siiart.cryptpacket.core.trust.TrustStore;
import io.netty.channel.Channel;
import java.util.Optional;

/** Detects a pinned server that is no longer encrypting the connection. */
public final class DowngradeGuard {

    /** Why a connection is refused, and whether the player may allow one such connection anyway. */
    public record Refusal(String message, boolean mayBeAllowed) {
    }

    private final TrustStore trust;
    private final PlaintextChoices choices;

    public DowngradeGuard(TrustStore trust, PlaintextChoices choices) {
        this.trust = trust;
        this.choices = choices;
    }

    /** A refusal when the connection must not continue, empty when it may. */
    public Optional<Refusal> refusal(String serverId, Channel channel) {
        try {
            if (trust.expectsSecure(serverId) && !encrypted(channel) && !PlaintextPermit.allows(channel)
                    && !choices.acceptsPlaintext(serverId)) {
                return Optional.of(new Refusal(
                        "This server used encryption before but is not encrypting this connection.", true));
            }
            return Optional.empty();
        } catch (RuntimeException e) {
            return Optional.of(new Refusal("CryptPacket cannot read its trust data: " + e.getMessage(), false));
        }
    }

    /**
     * Called once a login has finished. An allowed connection that really joined without encryption is remembered, so
     * the player is not asked again; true if it was.
     */
    public boolean joined(String serverId, Channel channel) {
        if (!PlaintextPermit.allows(channel) || encrypted(channel)) {
            return false;
        }
        choices.rememberPlaintext(serverId);
        return true;
    }

    /** The server speaks CryptPacket again, so downgrade protection applies to it again; true if it had not. */
    public boolean encryptionOffered(String serverId) {
        if (!choices.acceptsPlaintext(serverId)) {
            return false;
        }
        choices.forgetPlaintext(serverId);
        return true;
    }

    private static boolean encrypted(Channel channel) {
        return channel.pipeline().get(RecordLayer.DECODER_NAME) != null;
    }
}
