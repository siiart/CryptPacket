package io.github.siiart.cryptpacket.neoforge;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.protocol.login.custom.CustomQueryPayload;
import net.minecraft.resources.ResourceLocation;

/** A login query of CryptPacket with its bytes kept: the game itself reads and drops the bytes of unknown queries. */
public record RetainedQuery(ResourceLocation id, byte[] data) implements CustomQueryPayload {

    @Override
    public void write(FriendlyByteBuf buf) {
        buf.writeBytes(data);
    }
}
