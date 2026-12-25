package labyvoice.mixin;

import de.maxhenkel.voicechat.voice.client.KeyEvents;
import labyvoice.LabyVoice;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = KeyEvents.class, remap = false)
abstract class KeyEventsMixin {
    @Inject(method = "checkConnected", at = @At("HEAD"), cancellable = true)
    private void labyvoice$connected(CallbackInfoReturnable<Boolean> info) {
        if (LabyVoice.active) info.setReturnValue(true);
    }

    /** Groups and recording read the server connection, which does not exist here. */
    @Inject(method = "handleKeybinds", at = @At("HEAD"))
    private void labyvoice$skipServerFeatures(CallbackInfo info) {
        if (!LabyVoice.active) return;
        while (KeyEvents.KEY_GROUP.consumeClick() || KeyEvents.KEY_TOGGLE_RECORDING.consumeClick()) {
            LabyVoice.status("not available with LabyMod users");
        }
    }
}
