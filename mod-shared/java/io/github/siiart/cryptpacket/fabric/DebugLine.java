package io.github.siiart.cryptpacket.fabric;

import io.github.siiart.cryptpacket.fabric.common.DebugEntries;
import io.github.siiart.cryptpacket.fabric.common.EncryptionStatus;
import io.github.siiart.cryptpacket.fabric.mixin.CommonListenerAccessor;
import io.github.siiart.cryptpacket.fabric.mixin.ConnectionAccessor;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;

/**
 * The F3 line about the current connection. From 1.21.9 it is a debug screen entry of its own; before that it is added
 * to the lines of the screen, whose mixin target differs per version.
 */
public final class DebugLine {

    private static final DebugEntries ENTRIES =
            new DebugEntries(DebugEntries.GAME, DebugLine.class.getClassLoader(), DebugLine::text);
    private static final boolean HAS_ENTRIES = ENTRIES.gameHasEntries();

    private DebugLine() {
    }

    /** The game's list of debug entries is about to be rebuilt. */
    public static void onEntryListRebuild(Object entryList) {
        ENTRIES.onRebuild(entryList);
    }

    /**
     * The lines of a game without debug entries, with the status inserted below the version line; the same list when
     * there is nothing to add.
     */
    public static List<String> with(List<String> lines) {
        if (HAS_ENTRIES) {
            return lines;
        }
        return text().map(text -> {
            List<String> copy = new ArrayList<>(lines);
            copy.add(Math.min(1, copy.size()), text);
            return (List<String>) copy;
        }).orElse(lines);
    }

    private static Optional<String> text() {
        ClientPacketListener listener = Minecraft.getInstance().getConnection();
        if (listener == null) {
            return Optional.empty();
        }
        var connection = ((CommonListenerAccessor) (Object) listener).cryptpacket$connection();
        var channel = ((ConnectionAccessor) (Object) connection).cryptpacket$channel();
        return EncryptionStatus.line(channel);
    }
}
