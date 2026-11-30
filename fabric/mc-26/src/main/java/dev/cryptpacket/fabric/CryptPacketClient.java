package dev.cryptpacket.fabric;

import net.fabricmc.api.ClientModInitializer;
import net.minecraft.client.multiplayer.ClientHandshakePacketListenerImpl;

public final class CryptPacketClient implements ClientModInitializer {

    @Override
    public void onInitializeClient() {
    }

    public static boolean refuseDowngrade(ClientHandshakePacketListenerImpl handler) {
        return false;
    }
}
