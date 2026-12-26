package labyvoice.menu;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import labyvoice.Menu;
import de.maxhenkel.voicechat.gui.audiodevice.AudioDeviceEntry;
import de.maxhenkel.voicechat.gui.group.GroupEntry;
import de.maxhenkel.voicechat.gui.group.JoinGroupEntry;
import de.maxhenkel.voicechat.gui.volume.VolumeEntry;
import net.minecraft.client.gui.GuiGraphics;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin({VolumeEntry.class, GroupEntry.class, JoinGroupEntry.class, AudioDeviceEntry.class})
abstract class RowMixin {
    @WrapOperation(method = "renderContent", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/GuiGraphics;fill(IIIII)V"))
    private void labyvoice$row(GuiGraphics g, int left, int top, int right, int bottom, int color, Operation<Void> original, GuiGraphics same, int mouseX, int mouseY, boolean hovered, float delta) {
        if (right - left > 60) Menu.row(g, left, top, right, bottom, hovered);
        else original.call(g, left, top, right, bottom, color);
    }
}
