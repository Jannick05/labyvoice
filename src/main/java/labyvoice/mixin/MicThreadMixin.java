package labyvoice.mixin;

import de.maxhenkel.voicechat.voice.client.MicThread;
import de.maxhenkel.voicechat.voice.client.MicrophoneProcessor;
import labyvoice.LabyVoice;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** Typing the push to talk letter in the chat would otherwise send your voice. The microphone test in the settings still works. */
@Mixin(value = MicThread.class, remap = false)
abstract class MicThreadMixin {
    @Redirect(method = {"run", "isTalking"}, require = 2, at = @At(value = "INVOKE",
            target = "Lde/maxhenkel/voicechat/voice/client/MicrophoneProcessor;shouldTransmitAudio()Z"))
    private boolean labyvoice$notInMenus(MicrophoneProcessor processor) {
        return LabyVoice.menu == null && processor.shouldTransmitAudio();
    }
}
