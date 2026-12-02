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

    // The method name is the same in 26.1 through 26.3 although its parameters changed in between.
    // The flag is true for the left column. Not required: a release without it only loses the F3 line.
    @ModifyVariable(method = "extractLines", at = @At("HEAD"), argsOnly = true, require = 0)
    private List<String> cryptpacket$addStatus(List<String> lines, @Local(argsOnly = true) boolean left) {
        return left ? DebugLine.with(lines) : lines;
    }
}
