package io.github.siiart.cryptpacket.fabric.pingmixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import io.github.siiart.cryptpacket.fabric.McCompat;
import io.github.siiart.cryptpacket.fabric.ServerListMark;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.multiplayer.ServerSelectionList;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.network.chat.Component;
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
    private Component statusIconTooltip;
    @Unique
    private List<Component> cryptpacket$lines;

    /*
     * Up to 1.21.5 the tooltip is split at line breaks, so the second line can be part of it. From 1.21.6 it is not:
     * the line break would reach other mods that draw or change the tooltip as a glyph, so the note follows on the
     * same line there, and cryptpacket$tooltip below draws the two lines instead.
     */
    @Inject(method = "refreshStatus", at = @At("TAIL"))
    private void cryptpacket$mark(CallbackInfo ci) {
        cryptpacket$lines = null;
        Component note = ServerListMark.note(serverData);
        if (note == null || statusIconTooltip == null) {
            return;
        }
        // The blue copies of the vanilla sprites are made by assets/minecraft/atlases/gui.json.
        McCompat.blueStatusIcon(this);
        cryptpacket$lines = List.of(statusIconTooltip, note);
        statusIconTooltip = statusIconTooltip.copy().append(McCompat.SINGLE_LINE_TOOLTIP ? " - " : "\n").append(note);
    }

    /*
     * From 1.21.6 the tooltip is one line unless given as a list. The call it replaces does not exist in 1.21, which
     * this module compiles against, so it is named by its descriptor. NeoForge runs the game with the names used here:
     * the entry is drawn by render and the call is GuiGraphics.setTooltipForNextFrame(Component, int, int). The call
     * made instead is renderComponentTooltip in 1.21 and setComponentTooltipForNextFrame from 1.21.6.
     */
    @WrapOperation(method = "render", remap = false, require = 0, at = @At(value = "INVOKE", remap = false,
            target = "Lnet/minecraft/client/gui/GuiGraphics;setTooltipForNextFrame(Lnet/minecraft/network/chat/Component;II)V"))
    private void cryptpacket$tooltip(GuiGraphics graphics, Component tooltip, int x, int y,
            Operation<Void> original) {
        if (cryptpacket$lines != null && tooltip == statusIconTooltip
                && McCompat.tooltip(graphics, Minecraft.getInstance().font, cryptpacket$lines, x, y)) {
            return;
        } else {
            original.call(graphics, tooltip, x, y);
        }
    }
}
