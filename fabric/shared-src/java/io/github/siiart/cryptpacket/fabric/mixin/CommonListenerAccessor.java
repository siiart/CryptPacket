package io.github.siiart.cryptpacket.fabric.mixin;

import net.minecraft.client.multiplayer.ClientCommonPacketListenerImpl;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.network.Connection;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(ClientCommonPacketListenerImpl.class)
public interface CommonListenerAccessor {

    @Accessor("connection")
    Connection cryptpacket$connection();

    @Accessor("serverData")
    ServerData cryptpacket$serverData();
}
