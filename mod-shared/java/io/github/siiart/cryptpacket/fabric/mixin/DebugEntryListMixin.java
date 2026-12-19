package io.github.siiart.cryptpacket.fabric.mixin;

import io.github.siiart.cryptpacket.fabric.DebugLine;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * The list of F3 entries, which the game has from 1.21.9. Named as text, by its intermediary name (Fabric up to
 * 1.21.11) and Minecraft's own: the class does not exist in the older versions, one of which the 1.21.x modules compile
 * against. Not required, so those only skip it.
 */
@Pseudo
@Mixin(targets = {"net.minecraft.class_11633", "net.minecraft.client.gui.components.debug.DebugScreenEntryList"},
        remap = false)
abstract class DebugEntryListMixin {

    @Inject(method = {"method_72777", "rebuildCurrentList"}, at = @At("HEAD"), require = 0, remap = false)
    private void cryptpacket$register(CallbackInfo ci) {
        DebugLine.onEntryListRebuild(this);
    }
}
