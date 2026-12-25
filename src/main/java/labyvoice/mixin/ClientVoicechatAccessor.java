package labyvoice.mixin;

import de.maxhenkel.voicechat.voice.client.ClientVoicechat;
import de.maxhenkel.voicechat.voice.client.ClientVoicechatConnection;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

@Mixin(value = ClientVoicechat.class, remap = false)
public interface ClientVoicechatAccessor {
    @Invoker("startMicThread")
    void labyvoice$startMicThread(ClientVoicechatConnection connection);
}
