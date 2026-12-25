package labyvoice.mixin;

import de.maxhenkel.voicechat.voice.client.ClientPlayerStateManager;
import de.maxhenkel.voicechat.voice.common.PlayerState;
import labyvoice.LabyVoice;
import labyvoice.PlayerStates;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.Map;
import java.util.UUID;

@Mixin(value = ClientPlayerStateManager.class, remap = false)
abstract class PlayerStatesMixin implements PlayerStates {
    @Shadow
    private Map<UUID, PlayerState> states;

    @Override
    public Map<UUID, PlayerState> labyvoice$states() {
        return states;
    }

    @Inject(method = "isDisconnected", at = @At("HEAD"), cancellable = true)
    private void labyvoice$connected(CallbackInfoReturnable<Boolean> info) {
        if (LabyVoice.active) info.setReturnValue(false);
    }
}
