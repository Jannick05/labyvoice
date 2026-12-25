package labyvoice.mixin;

import de.maxhenkel.voicechat.voice.client.RenderEvents;
import labyvoice.LabyVoice;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = RenderEvents.class, remap = false)
abstract class RenderEventsMixin {
    @Inject(method = "shouldShowIcons", at = @At("HEAD"), cancellable = true)
    private void labyvoice$showIcons(CallbackInfoReturnable<Boolean> info) {
        if (LabyVoice.active) info.setReturnValue(true);
    }
}
