package labyvoice;

import de.maxhenkel.voicechat.gui.volume.AdjustVolumeSlider;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElement;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.screen.v1.Screens;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.PlayerFaceExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;

import java.util.List;

/** Everything that is named differently between 1.21.11 and 26.x. */
final class Compat {
    static final boolean DRAWS_TITLE = false;

    static AbstractWidget done(int x, int y, Runnable action) {
        return Button.builder(Component.literal("Done"), button -> action.run()).bounds(x, y, 200, 20).build();
    }

    static AbstractWidget volume(int x, int y, AdjustVolumeSlider.AdjustVolumeEntry entry) {
        return new AdjustVolumeSlider(x, y, 200, 20, entry);
    }

    abstract static class Slider extends AbstractSliderButton {
        Slider(int x, int y, double value) {
            super(x, y, 200, 20, Component.empty(), value);
        }
    }

    /** The friend list is only made for 1.21.11. */
    static void addFriends() {
    }

    static void overlay(LocalPlayer player, String text) {
        player.sendOverlayMessage(Component.literal(text));
    }

    static List<AbstractWidget> widgets(Screen screen) {
        return Screens.getWidgets(screen);
    }

    static void registerHud() {
        HudElementRegistry.addLast(Identifier.fromNamespaceAndPath("labyvoice", "talkers"), new Hud());
    }

    private static void draw(GuiGraphicsExtractor graphics, Talkers.Box box) {
        var font = Minecraft.getInstance().font;
        int y = box.y();
        for (var player : box.players()) {
            String name = player.getScoreboardName();
            // The heads follow the nearest side of the screen
            int head = box.right() ? box.x() + box.width() - Talkers.HEAD : box.x();
            int text = box.right() ? head - 4 - font.width(name) : head + Talkers.HEAD + 4;
            graphics.fill(head, y, head + Talkers.HEAD, y + Talkers.HEAD, Talkers.ring(player));
            PlayerFaceExtractor.extractRenderState(graphics, player.getSkin(), head + 1, y + 1, Talkers.HEAD - 2);
            graphics.text(font, name, text, y + 3, 0xFFFFFFFF);
            y += Talkers.ROW;
        }
    }

    // 26.4 removed the mouse and time arguments from these methods. One jar covers both, so both forms exist, without @Override

    private static final class Hud implements HudElement {
        public void extractRenderState(GuiGraphicsExtractor graphics) {
            Talkers.Box box = Talkers.current();
            if (box != null) draw(graphics, box);
        }

        public void extractRenderState(GuiGraphicsExtractor graphics, DeltaTracker delta) {
            extractRenderState(graphics);
        }
    }

    /** Without the usual blur, so the rest of the HUD can be seen while placing the box. */
    abstract static class ClearScreen extends Screen {
        ClearScreen(Component title) {
            super(title);
        }

        public void extractBackground(GuiGraphicsExtractor graphics) {
        }

        public void extractBackground(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta) {
        }
    }

    abstract static class BoxWidget extends AbstractWidget {
        Talkers.Box box;

        BoxWidget(Component message) {
            super(0, 0, 0, 0, message);
        }

        public void extractWidgetRenderState(GuiGraphicsExtractor graphics) {
            draw(graphics, box);
            graphics.outline(getX() - 2, getY() - 2, getWidth() + 4, getHeight() + 4, 0xA0FFFFFF); // shows what to drag
        }

        public void extractWidgetRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta) {
            draw(graphics, box);
            graphics.outline(getX() - 2, getY() - 2, getWidth() + 4, getHeight() + 4, 0xA0FFFFFF); // shows what to drag
        }
    }
}
