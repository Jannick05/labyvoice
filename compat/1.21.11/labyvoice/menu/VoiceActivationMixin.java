package labyvoice.menu;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import labyvoice.Menu;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import de.maxhenkel.voicechat.gui.widgets.VoiceActivationSlider;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.resources.Identifier;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Keeps their picture of how loud you are, which is drawn between the bar and the knob. */
@Mixin(VoiceActivationSlider.class)
abstract class VoiceActivationMixin {
    @WrapOperation(method = "renderWidget", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/GuiGraphics;blitSprite(Lcom/mojang/blaze3d/pipeline/RenderPipeline;Lnet/minecraft/resources/Identifier;IIII)V"))
    private void labyvoice$parts(GuiGraphics g, RenderPipeline pipeline, Identifier sprite, int x, int y, int w, int h, Operation<Void> original) {
        if (w > 20) Menu.field(g, x, y, w, h);
        else Menu.knob(g, x, y, w, h);
    }
}
