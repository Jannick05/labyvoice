package labyvoice.menu;

import labyvoice.Menu;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.client.gui.components.AbstractWidget;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(AbstractSliderButton.class)
abstract class SliderMixin {
    @Shadow
    protected double value;

    @Inject(method = "renderWidget", at = @At("HEAD"), cancellable = true)
    private void labyvoice$slider(GuiGraphics g, int mouseX, int mouseY, float delta, CallbackInfo info) {
        if (!Menu.open()) return;
        Menu.slider(g, (AbstractWidget) (Object) this, value);
        info.cancel();
    }
}
