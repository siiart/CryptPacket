package io.github.siiart.cryptpacket.fabric.mixin;

import com.llamalad7.mixinextras.sugar.Local;
import io.github.siiart.cryptpacket.fabric.DebugLine;
import java.util.List;
import net.minecraft.client.gui.components.DebugScreenOverlay;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

@Mixin(DebugScreenOverlay.class)
abstract class DebugOverlayMixin {

    // Present in every 1.21.x release, with the same signature. The flag is true for the left column.
    // Not required: a Minecraft release without it only loses the F3 line.
    @ModifyVariable(method = "renderLines", at = @At("HEAD"), argsOnly = true, require = 0)
    private List<String> cryptpacket$addStatus(List<String> lines, @Local(argsOnly = true) boolean left) {
        return left ? DebugLine.with(lines) : lines;
    }
}
