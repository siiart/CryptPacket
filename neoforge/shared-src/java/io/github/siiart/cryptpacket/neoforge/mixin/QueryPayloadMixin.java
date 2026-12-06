package io.github.siiart.cryptpacket.neoforge.mixin;

import io.github.siiart.cryptpacket.neoforge.RetainedQuery;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.protocol.login.ClientboundCustomQueryPacket;
import net.minecraft.network.protocol.login.custom.CustomQueryPayload;
import net.minecraft.resources.ResourceLocation;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Keeps the bytes of the queries of CryptPacket (Fabric API does the same for every unknown query). */
@Mixin(ClientboundCustomQueryPacket.class)
abstract class QueryPayloadMixin {

    @Inject(method = "readPayload", at = @At("HEAD"), cancellable = true)
    private static void cryptpacket$retain(ResourceLocation id, FriendlyByteBuf buf,
            CallbackInfoReturnable<CustomQueryPayload> cir) {
        if (id.getNamespace().equals("cryptpacket")) {
            byte[] data = new byte[buf.readableBytes()];
            buf.readBytes(data);
            cir.setReturnValue(new RetainedQuery(id, data));
        }
    }
}
