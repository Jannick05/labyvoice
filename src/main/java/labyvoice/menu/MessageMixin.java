package labyvoice.menu;

import com.llamalad7.mixinextras.sugar.Local;
import labyvoice.Menu;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.GameRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The last moment before the game puts everything on the screen. The high priority places it after other mods here. */
@Mixin(value = GameRenderer.class, priority = 5000)
abstract class MessageMixin {
    @Inject(method = "render", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/render/GuiRenderer;render(Lcom/mojang/blaze3d/buffers/GpuBufferSlice;)V"))
    private void labyvoice$message(CallbackInfo info, @Local GuiGraphics g) {
        Menu.message(g);
    }
}
