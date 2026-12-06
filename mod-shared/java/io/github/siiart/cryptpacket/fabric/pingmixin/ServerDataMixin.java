package io.github.siiart.cryptpacket.fabric.pingmixin;

import io.github.siiart.cryptpacket.fabric.PingMarked;
import java.util.List;
import net.minecraft.client.multiplayer.ServerData;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

@Mixin(ServerData.class)
abstract class ServerDataMixin implements PingMarked {

    // Written by the network thread, read by the render thread.
    @Unique
    private volatile List<String> cryptpacket$keys;

    @Override
    public List<String> cryptpacket$keys() {
        return cryptpacket$keys;
    }

    @Override
    public void cryptpacket$keys(List<String> keys) {
        cryptpacket$keys = keys;
    }
}
