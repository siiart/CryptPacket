package io.github.siiart.cryptpacket.fabric.pingmixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import io.github.siiart.cryptpacket.fabric.ServerListMark;
import java.util.List;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.multiplayer.ServerSelectionList;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Draws the ping bars of a server that supports CryptPacket in blue and says so below the ping time. */
@Mixin(ServerSelectionList.OnlineServerEntry.class)
abstract class ServerEntryMixin {

    @Shadow
    @Final
    private ServerData serverData;
    @Shadow
    private Identifier statusIcon;
    @Shadow
    private Component statusIconTooltip;
    @Unique
    private Component cryptpacket$note;

    @Inject(method = "refreshStatus", at = @At("TAIL"))
    private void cryptpacket$mark(CallbackInfo ci) {
        cryptpacket$note = ServerListMark.note(serverData);
        if (cryptpacket$note != null) {
            // The blue copies of the vanilla sprites are made by assets/minecraft/atlases/gui.json.
            statusIcon = Identifier.withDefaultNamespace("gui/sprites/" + statusIcon.getPath() + "_cryptpacket");
        }
    }

    @WrapOperation(method = "extractContent", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/"
            + "GuiGraphicsExtractor;setTooltipForNextFrame(Lnet/minecraft/network/chat/Component;II)V"))
    private void cryptpacket$tooltip(GuiGraphicsExtractor graphics, Component tooltip, int x, int y,
            Operation<Void> original) {
        if (cryptpacket$note != null && tooltip == statusIconTooltip) {
            graphics.setTooltipForNextFrame(
                    List.of(tooltip.getVisualOrderText(), cryptpacket$note.getVisualOrderText()), x, y);
        } else {
            original.call(graphics, tooltip, x, y);
        }
    }
}
