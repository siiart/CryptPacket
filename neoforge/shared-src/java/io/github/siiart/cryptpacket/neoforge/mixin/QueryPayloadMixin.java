package io.github.siiart.cryptpacket.neoforge.mixin;

import io.github.siiart.cryptpacket.neoforge.RetainedQuery;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.protocol.login.ClientboundCustomQueryPacket;
import net.minecraft.network.protocol.login.custom.CustomQueryPayload;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import org.spongepowered.asm.mixin.injection.Coerce;

/** Keeps the bytes of the queries of CryptPacket (Fabric API does the same for every unknown query). */
@Mixin(ClientboundCustomQueryPacket.class)
abstract class QueryPayloadMixin {

    @Inject(method = "readPayload", at = @At("HEAD"), cancellable = true)
    // The name is a ResourceLocation, or an Identifier from Minecraft 1.21.11: the mod does not name either class.
    private static void cryptpacket$retain(@Coerce Object id, FriendlyByteBuf buf,
            CallbackInfoReturnable<CustomQueryPayload> cir) {
        if (id.toString().startsWith("cryptpacket:")) {
            byte[] data = new byte[buf.readableBytes()];
            buf.readBytes(data);
            cir.setReturnValue(RetainedQuery.payload(id, data));
        }
    }
}
