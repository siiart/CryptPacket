package io.github.siiart.cryptpacket.fabric.pingmixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import io.github.siiart.cryptpacket.fabric.ServerListMark;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.multiplayer.ServerStatusPinger;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.status.ClientStatusPacketListener;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(ServerStatusPinger.class)
abstract class ServerStatusPingerMixin {

    // The status request is sent after this returns, so the answer cannot arrive before the reader is in place.
    @WrapOperation(method = "pingServer", at = @At(value = "INVOKE", target = "Lnet/minecraft/network/Connection;"
            + "initiateServerboundStatusConnection(Ljava/lang/String;I"
            + "Lnet/minecraft/network/protocol/status/ClientStatusPacketListener;)V"))
    private void cryptpacket$watchStatus(Connection connection, String host, int port,
            ClientStatusPacketListener listener, Operation<Void> original, @Local(argsOnly = true) ServerData data) {
        original.call(connection, host, port, listener);
        ServerListMark.watch(data, connection);
    }
}
