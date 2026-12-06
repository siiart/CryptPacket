package io.github.siiart.cryptpacket.neoforge.mixin;

import io.github.siiart.cryptpacket.fabric.CryptPacketClient;
import net.minecraft.client.multiplayer.ClientConfigurationPacketListenerImpl;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The login succeeded when the configuration phase begins. */
@Mixin(ClientConfigurationPacketListenerImpl.class)
abstract class ConfigurationMixin {

    @Inject(method = "<init>", at = @At("RETURN"))
    private void cryptpacket$begin(CallbackInfo ci) {
        CryptPacketClient.configurationInit((ClientConfigurationPacketListenerImpl) (Object) this);
    }
}
