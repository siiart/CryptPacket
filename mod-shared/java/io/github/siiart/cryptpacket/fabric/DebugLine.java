package io.github.siiart.cryptpacket.fabric;

import io.github.siiart.cryptpacket.fabric.common.EncryptionStatus;
import io.github.siiart.cryptpacket.fabric.mixin.CommonListenerAccessor;
import io.github.siiart.cryptpacket.fabric.mixin.ConnectionAccessor;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;

/** The F3 line about the current connection; the debug screen's own mixin target differs per version. */
public final class DebugLine {

    private DebugLine() {
    }

    /** The lines with the status inserted below the version line, or the same list when there is nothing to add. */
    public static List<String> with(List<String> lines) {
        Minecraft client = Minecraft.getInstance();
        ClientPacketListener listener = client.getConnection();
        if (listener == null || !McCompat.debugScreenOpen(client)) {
            return lines;
        }
        var connection = ((CommonListenerAccessor) (Object) listener).cryptpacket$connection();
        var channel = ((ConnectionAccessor) (Object) connection).cryptpacket$channel();
        return EncryptionStatus.line(channel).map(text -> {
            List<String> copy = new ArrayList<>(lines);
            copy.add(Math.min(1, copy.size()), text);
            return (List<String>) copy;
        }).orElse(lines);
    }
}
