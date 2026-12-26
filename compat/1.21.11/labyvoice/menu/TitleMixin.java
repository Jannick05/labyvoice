package labyvoice.menu;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import labyvoice.Menu;
import de.maxhenkel.voicechat.gui.CreateGroupScreen;
import de.maxhenkel.voicechat.gui.EnterPasswordScreen;
import de.maxhenkel.voicechat.gui.VoiceChatScreen;
import de.maxhenkel.voicechat.gui.VoiceChatScreenBase;
import de.maxhenkel.voicechat.gui.audiodevice.SelectDeviceScreen;
import de.maxhenkel.voicechat.gui.group.GroupScreen;
import de.maxhenkel.voicechat.gui.group.JoinGroupScreen;
import de.maxhenkel.voicechat.gui.volume.AdjustVolumesScreen;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Constant;
import org.spongepowered.asm.mixin.injection.ModifyConstant;

@Mixin({VoiceChatScreen.class, CreateGroupScreen.class, EnterPasswordScreen.class, GroupScreen.class, JoinGroupScreen.class, AdjustVolumesScreen.class, SelectDeviceScreen.class})
abstract class TitleMixin {
    @WrapOperation(method = "renderForeground", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/GuiGraphics;drawString(Lnet/minecraft/client/gui/Font;Lnet/minecraft/network/chat/Component;IIIZ)V", ordinal = 0))
    private void labyvoice$title(GuiGraphics g, Font font, Component title, int x, int y, int color, boolean shadow, Operation<Void> original) {
        if (!Menu.title(g, (VoiceChatScreenBase) (Object) this, title.getString())) original.call(g, font, title, x, y, color, shadow);
    }

    /** Dark letters cannot be read on the dark window. */
    @ModifyConstant(method = "renderForeground", constant = @Constant(intValue = 0xFF404040))
    private int labyvoice$letters(int dark) {
        return 0xFFFFFFFF;
    }
}
