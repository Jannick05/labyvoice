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
import de.maxhenkel.voicechat.gui.VoiceChatSettingsScreen;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Their windows are one picture, or three for those with a list. Icons beside the edge are kept. */
@Mixin({VoiceChatScreen.class, VoiceChatSettingsScreen.class, CreateGroupScreen.class, EnterPasswordScreen.class, GroupScreen.class, JoinGroupScreen.class, AdjustVolumesScreen.class, SelectDeviceScreen.class})
abstract class WindowMixin extends VoiceChatScreenBase {
    private WindowMixin(Component title, int width, int height) {
        super(title, width, height);
    }

    @WrapOperation(method = "renderBackground", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/GuiGraphics;blit(Lcom/mojang/blaze3d/pipeline/RenderPipeline;Lnet/minecraft/resources/Identifier;IIFFIIII)V"))
    private void labyvoice$window(GuiGraphics g, RenderPipeline pipeline, Identifier picture, int x, int y, float u, float v, int w, int h, int pictureWidth, int pictureHeight, Operation<Void> original,
                                  GuiGraphics same, int mouseX, int mouseY, float delta) {
        if (x != guiLeft) original.call(g, pipeline, picture, x, y, u, v, w, h, pictureWidth, pictureHeight);
        else if (y == guiTop) Menu.window(g, this, xSize, ySize, mouseX, mouseY);
    }
}
