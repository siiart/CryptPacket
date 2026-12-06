package io.github.siiart.cryptpacket.fabric;

import io.github.siiart.cryptpacket.fabric.common.PingMark;
import io.github.siiart.cryptpacket.fabric.common.StatusReader;
import io.github.siiart.cryptpacket.fabric.mixin.ConnectionAccessor;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.network.Connection;
import net.minecraft.network.chat.Component;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** What the server list mixins share between the Minecraft families. */
public final class ServerListMark {

    private static final Logger LOG = LoggerFactory.getLogger("cryptpacket");

    private ServerListMark() {
    }

    /** Looks for the mark in the answer to the ping that is being sent over {@code connection}. */
    public static void watch(ServerData data, Connection connection) {
        if (!((Object) data instanceof PingMarked marked)) {
            return;
        }
        marked.cryptpacket$keys(null);
        connection.runOnceConnected(connected -> {
            try {
                ((ConnectionAccessor) connected).cryptpacket$channel().pipeline()
                        .addAfter("splitter", StatusReader.NAME, new StatusReader(marked::cryptpacket$keys));
            } catch (RuntimeException e) {
                LOG.debug("event=ping_not_read", e); // the ping itself is unaffected
            }
        });
    }

    /** The line to show below the ping time, or null when the entry is to look as the game draws it. */
    public static Component note(ServerData data) {
        if (data.state() != ServerData.State.SUCCESSFUL || !((Object) data instanceof PingMarked marked)) {
            return null;
        }
        PingMark mark = PingMark.of(CryptPacketClient.runtime(), data.ip, marked.cryptpacket$keys());
        return switch (mark) {
            case NONE -> null;
            case UNVERIFIED -> Component.translatable("cryptpacket.ping.unverified");
            case VERIFIED -> Component.translatable("cryptpacket.ping.verified");
        };
    }
}
