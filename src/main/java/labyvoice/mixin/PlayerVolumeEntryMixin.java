package labyvoice.mixin;

import de.maxhenkel.voicechat.gui.volume.PlayerVolumeEntry;
import de.maxhenkel.voicechat.voice.common.PlayerState;
import labyvoice.Mutes;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(value = PlayerVolumeEntry.class, remap = false)
abstract class PlayerVolumeEntryMixin {
    @Redirect(method = "renderElement", at = @At(value = "INVOKE", target = "Lde/maxhenkel/voicechat/voice/common/PlayerState;getName()Ljava/lang/String;"))
    private String labyvoice$muted(PlayerState state) {
        return Mutes.name(state.getUuid(), state.getName());
    }
}
