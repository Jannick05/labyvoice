package labyvoice.mixin;

import de.maxhenkel.voicechat.voice.client.ClientPlayerStateManager;
import de.maxhenkel.voicechat.voice.client.RenderEvents;
import labyvoice.Mutes;
import labyvoice.TabIcon;
import net.minecraft.resources.Identifier;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.Redirect;

import java.util.Map;
import java.util.UUID;

/** Puts the icons from the player list behind the name tags, instead of Simple Voice Chat's own. */
@Mixin(value = RenderEvents.class, remap = false)
abstract class NameTagIconMixin {
    @Shadow
    @Final
    private static Identifier SPEAKER_ICON;
    @Shadow
    @Final
    private static Identifier WHISPER_SPEAKER_ICON;
    @Shadow
    @Final
    private static Identifier SPEAKER_OFF_ICON;
    @Unique
    private static final Identifier labyvoice$ON = Identifier.fromNamespaceAndPath("labyvoice", "speaker_on");
    @Unique
    private static final Identifier labyvoice$TALKING = Identifier.fromNamespaceAndPath("labyvoice", "speaker_talking");
    @Unique
    private static final Identifier labyvoice$OFF = Identifier.fromNamespaceAndPath("labyvoice", "speaker_off");

    @Unique
    private static final Map<Mutes.By, Identifier> labyvoice$MUTED = Map.of(Mutes.By.LABYMOD, Identifier.fromNamespaceAndPath("labyvoice", "speaker_muted"),
            Mutes.By.SERVER, Identifier.fromNamespaceAndPath("labyvoice", "speaker_muted_server"));

    /** Simple Voice Chat shows nothing for quiet players. This sends them through its "off" icon, which is swapped below. */
    @Redirect(method = "onRenderName", at = @At(value = "INVOKE",
            target = "Lde/maxhenkel/voicechat/voice/client/ClientPlayerStateManager;isPlayerDisabled(Ljava/util/UUID;)Z"))
    private boolean labyvoice$alsoQuiet(ClientPlayerStateManager states, UUID player) {
        return states.isPlayerDisabled(player) || TabIcon.hasVoice(player);
    }

    @ModifyVariable(method = "renderPlayerIcon", at = @At("HEAD"), argsOnly = true)
    private Identifier labyvoice$swapIcon(Identifier icon, UUID player) {
        Mutes.By muted = Mutes.by(player);
        if (muted != null && TabIcon.hasVoice(player)) return labyvoice$MUTED.get(muted);
        if (icon == SPEAKER_ICON || icon == WHISPER_SPEAKER_ICON) return labyvoice$TALKING;
        if (icon == SPEAKER_OFF_ICON) return TabIcon.hasVoice(player) ? labyvoice$ON : labyvoice$OFF;
        return icon;
    }
}
