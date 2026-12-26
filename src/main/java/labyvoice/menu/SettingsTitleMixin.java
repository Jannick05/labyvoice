package labyvoice.menu;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import labyvoice.Menu;
import de.maxhenkel.voicechat.gui.VoiceChatSettingsScreen;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.util.FormattedCharSequence;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(VoiceChatSettingsScreen.class)
abstract class SettingsTitleMixin {
    @WrapOperation(method = "renderForeground", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/GuiGraphics;drawString(Lnet/minecraft/client/gui/Font;Lnet/minecraft/util/FormattedCharSequence;IIIZ)V"))
    private void labyvoice$title(GuiGraphics g, Font font, FormattedCharSequence title, int x, int y, int color, boolean shadow, Operation<Void> original) {
        var screen = (VoiceChatSettingsScreen) (Object) this;
        if (!Menu.title(g, screen, screen.getTitle().getString())) original.call(g, font, title, x, y, color, shadow);
    }
}
