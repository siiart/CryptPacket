package io.github.siiart.cryptpacket.fabric.mixin;

import io.github.siiart.cryptpacket.fabric.CryptPacketClient;
import net.minecraft.client.multiplayer.ClientHandshakePacketListenerImpl;
import net.minecraft.network.protocol.login.ClientboundHelloPacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Runs before the vanilla encryption response, so a downgraded server never sees the Mojang join. */
@Mixin(ClientHandshakePacketListenerImpl.class)
abstract class HelloGuardMixin {

    @Inject(method = "handleHello", at = @At("HEAD"), cancellable = true)
    private void cryptpacket$refuseDowngrade(ClientboundHelloPacket packet, CallbackInfo ci) {
        if (CryptPacketClient.refuseDowngrade((ClientHandshakePacketListenerImpl) (Object) this)) {
            ci.cancel();
        }
    }
}
