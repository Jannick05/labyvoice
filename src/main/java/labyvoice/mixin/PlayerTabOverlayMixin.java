package labyvoice.mixin;

import labyvoice.TabIcon;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.PlayerTabOverlay;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.List;

@Mixin(PlayerTabOverlay.class)
abstract class PlayerTabOverlayMixin {
    @Unique
    private boolean labyvoice$measuring;
    @Unique
    private int labyvoice$widest;
    @Unique
    private long labyvoice$measured;

    @Shadow
    public abstract Component getNameForDisplay(PlayerInfo info);

    @Shadow
    private List<PlayerInfo> getPlayerInfos() {
        throw new AssertionError();
    }

    @Inject(method = "getNameForDisplay", at = @At("RETURN"), cancellable = true)
    private void labyvoice$addIcon(PlayerInfo info, CallbackInfoReturnable<Component> name) {
        if (labyvoice$measuring) return;
        name.setReturnValue(TabIcon.add(info.getProfile().id(), name.getReturnValue(), labyvoice$widestName()));
    }

    /** The widest name without icon. Ten times a second is enough and keeps big lists fast. */
    @Unique
    private int labyvoice$widestName() {
        long now = System.currentTimeMillis();
        if (now - labyvoice$measured < 100) return labyvoice$widest;
        labyvoice$measured = now;
        labyvoice$measuring = true;
        try {
            labyvoice$widest = getPlayerInfos().stream().mapToInt(info -> Minecraft.getInstance().font.width(getNameForDisplay(info))).max().orElse(0);
        } finally {
            labyvoice$measuring = false;
        }
        return labyvoice$widest;
    }
}
