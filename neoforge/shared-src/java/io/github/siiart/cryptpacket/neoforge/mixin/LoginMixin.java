package io.github.siiart.cryptpacket.neoforge.mixin;

import io.github.siiart.cryptpacket.fabric.CryptPacketClient;
import io.github.siiart.cryptpacket.fabric.McCompat;
import io.github.siiart.cryptpacket.neoforge.RetainedQuery;
import io.netty.buffer.Unpooled;
import net.minecraft.client.multiplayer.ClientHandshakePacketListenerImpl;
import net.minecraft.network.Connection;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.protocol.login.ClientboundCustomQueryPacket;
import net.minecraft.network.protocol.login.ServerboundCustomQueryAnswerPacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** What the Fabric API reports as events: a login begins, and a login query arrives. */
@Mixin(ClientHandshakePacketListenerImpl.class)
abstract class LoginMixin {

    @Inject(method = "<init>", at = @At("RETURN"))
    private void cryptpacket$begin(CallbackInfo ci) {
        CryptPacketClient.loginInit((ClientHandshakePacketListenerImpl) (Object) this);
    }

    @Inject(method = "handleCustomQuery", at = @At("HEAD"), cancellable = true)
    private void cryptpacket$answer(ClientboundCustomQueryPacket packet, CallbackInfo ci) {
        RetainedQuery query = RetainedQuery.of(packet.payload());
        if (query == null) {
            return;
        }
        ClientHandshakePacketListenerImpl self = (ClientHandshakePacketListenerImpl) (Object) this;
        FriendlyByteBuf request = new FriendlyByteBuf(Unpooled.wrappedBuffer(query.data()));
        var answer = query.id().equals(McCompat.HELLO) ? CryptPacketClient.onHello(self, request)
                : query.id().equals(McCompat.HANDSHAKE) ? CryptPacketClient.onHandshake(self, request) : null;
        byte[] reply = null;
        FriendlyByteBuf buf = answer == null ? null : answer.getNow(null);
        if (buf != null) {
            reply = new byte[buf.readableBytes()];
            buf.readBytes(reply);
        }
        byte[] bytes = reply;
        Connection connection = ((io.github.siiart.cryptpacket.fabric.mixin.HandshakeListenerAccessor) (Object) this)
                .cryptpacket$connection();
        connection.send(new ServerboundCustomQueryAnswerPacket(packet.transactionId(),
                bytes == null ? null : out -> out.writeBytes(bytes)));
        ci.cancel();
    }
}
