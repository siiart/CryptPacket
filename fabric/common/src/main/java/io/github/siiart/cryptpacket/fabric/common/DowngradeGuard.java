package io.github.siiart.cryptpacket.fabric.common;

import io.github.siiart.cryptpacket.core.netty.RecordLayer;
import io.github.siiart.cryptpacket.core.trust.TrustStore;
import io.netty.channel.Channel;
import java.util.Optional;

/** Detects a pinned server that is no longer encrypting the connection. */
public final class DowngradeGuard {

    private final TrustStore trust;

    public DowngradeGuard(TrustStore trust) {
        this.trust = trust;
    }

    /** A message when the connection must be refused, empty when it may continue. */
    public Optional<String> refusal(String serverId, Channel channel) {
        try {
            if (trust.expectsSecure(serverId) && channel.pipeline().get(RecordLayer.DECODER_NAME) == null) {
                return Optional.of("This server used encryption before but is not encrypting this connection.");
            }
            return Optional.empty();
        } catch (RuntimeException e) {
            return Optional.of("CryptPacket cannot read its trust data: " + e.getMessage());
        }
    }
}
