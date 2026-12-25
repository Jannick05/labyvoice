package labyvoice;

import com.mojang.blaze3d.platform.InputConstants;
import de.maxhenkel.voicechat.gui.volume.AdjustVolumeSlider;
import de.maxhenkel.voicechat.gui.volume.PlayerVolumeEntry;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenMouseEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.StringWidget;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.network.chat.Component;

/** The volume of one player, opened by clicking them in the box while the chat is open. */
public final class VolumeScreen extends Compat.ClearScreen {
    private final AbstractClientPlayer player;

    private VolumeScreen(AbstractClientPlayer player) {
        super(Component.literal(player.getScoreboardName()));
        this.player = player;
    }

    static void addClicks() {
        ScreenEvents.AFTER_INIT.register((mc, screen, width, height) -> {
            if (!(screen instanceof ChatScreen || screen instanceof VolumeScreen)) return;
            Talkers.clickable = true;
            ScreenEvents.remove(screen).register(closed -> Talkers.clickable = false);
            ScreenMouseEvents.allowMouseClick(screen).register((clicked, event) -> {
                if (event.button() != InputConstants.MOUSE_BUTTON_LEFT || screen.getChildAt(event.x(), event.y()).isPresent()) return true;
                AbstractClientPlayer player = Talkers.at(event.x(), event.y());
                if (player == null || player == mc.player) return true;
                mc.setScreenAndShow(new VolumeScreen(player));
                return false;
            });
        });
    }

    @Override
    protected void init() {
        var font = Minecraft.getInstance().font;
        addRenderableWidget(new StringWidget((width - font.width(title)) / 2, height / 2 - 26, font.width(title), 9, title, font));
        // Simple Voice Chat's own slider, which also saves the volume
        addRenderableWidget(new AdjustVolumeSlider(width / 2 - 100, height / 2 - 12, 200, 20,
                new PlayerVolumeEntry.AdjustPlayerVolumeEntry(player.getUUID(), player.getScoreboardName())));
        addRenderableWidget(Button.builder(Component.literal("Done"), button -> onClose()).bounds(width / 2 - 100, height / 2 + 12, 200, 20).build());
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
