package labyvoice.test.mixin;

import labyvoice.LabyVoice;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Pretends LabyMod's server accepted the login, so the test needs no account and no network. */
@Mixin(value = LabyVoice.class, remap = false)
abstract class ForceActive {
    @Inject(method = "tick", at = @At("HEAD"), cancellable = true)
    private void force(CallbackInfo info) {
        LabyVoice.active = true;
        info.cancel();
    }
}
