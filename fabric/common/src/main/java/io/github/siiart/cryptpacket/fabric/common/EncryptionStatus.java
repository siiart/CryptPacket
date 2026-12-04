package io.github.siiart.cryptpacket.fabric.common;

import io.github.siiart.cryptpacket.core.netty.RecordLayer;
import io.netty.channel.Channel;
import io.netty.channel.local.LocalAddress;
import java.util.Optional;

/** The text the debug screen (F3) shows about a connection. */
public final class EncryptionStatus {

    private static final String GREEN = "§a";
    private static final String GRAY = "§7";
    private static final String RESET = "§r";

    private EncryptionStatus() {
    }

    /** Empty when there is nothing to say: no connection, or the integrated server of a singleplayer world. */
    public static Optional<String> line(Channel channel) {
        if (channel == null || channel.remoteAddress() instanceof LocalAddress) {
            return Optional.empty();
        }
        if (ConnectionSwitch.isOff(channel)) {
            return Optional.of("CryptPacket: " + GRAY + "off" + RESET);
        }
        if (channel.pipeline().get(RecordLayer.DECODER_NAME) == null) {
            return Optional.of("CryptPacket: " + GRAY + "not encrypted" + RESET);
        }
        String suite = channel.attr(RecordLayer.SUITE).get();
        return Optional.of("CryptPacket: " + GREEN + "encrypted" + RESET + (suite != null ? " (" + suite + ")" : ""));
    }
}
