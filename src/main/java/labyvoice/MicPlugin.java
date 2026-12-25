package labyvoice;

import de.maxhenkel.voicechat.api.VoicechatPlugin;
import de.maxhenkel.voicechat.api.events.ClientSoundEvent;
import de.maxhenkel.voicechat.api.events.EventRegistration;

/** Receives microphone audio after Simple Voice Chat's own push to talk, mute and processing. */
public class MicPlugin implements VoicechatPlugin {
    @Override
    public String getPluginId() {
        return "labyvoice";
    }

    @Override
    public void registerEvents(EventRegistration registration) {
        registration.registerEvent(ClientSoundEvent.class, event -> LabyVoice.onMicrophone(event.getRawAudio()));
    }
}
