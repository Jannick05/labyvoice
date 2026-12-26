package labyvoice;

import de.maxhenkel.voicechat.gui.volume.AdjustVolumeSlider;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.screen.v1.Screens;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.PlayerFaceRenderer;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;

import java.util.List;

/** Everything that is named differently between 1.21.11 and 26.x. */
final class Compat {
    static final boolean DRAWS_TITLE = true;

    static AbstractWidget done(int x, int y, Runnable action) {
        return Look.Button.primary(x, y, 200, 20, "Done", action);
    }

    static AbstractWidget volume(int x, int y, AdjustVolumeSlider.AdjustVolumeEntry entry) {
        return new AdjustVolumeSlider(x, y, 200, 20, entry) {
            @Override
            public void renderWidget(GuiGraphics graphics, int mouseX, int mouseY, float delta) {
                Look.slider(graphics, this, value);
            }
        };
    }

    abstract static class Slider extends AbstractSliderButton {
        Slider(int x, int y, double value) {
            super(x, y, 200, 20, Component.empty(), value);
        }

        @Override
        public void renderWidget(GuiGraphics graphics, int mouseX, int mouseY, float delta) {
            Look.slider(graphics, this, value);
        }
    }

    static void addFriends() {
        FriendsSetup.add();
    }

    static void overlay(LocalPlayer player, String text) {
        player.displayClientMessage(Component.literal(text), true);
    }

    static List<AbstractWidget> widgets(Screen screen) {
        return Screens.getButtons(screen);
    }

    static void registerHud() {
        HudElementRegistry.addLast(Identifier.fromNamespaceAndPath("labyvoice", "talkers"), (graphics, delta) -> {
            Talkers.Box box = Talkers.current();
            if (box != null) draw(graphics, box);
        });
    }

    private static void draw(GuiGraphics graphics, Talkers.Box box) {
        var font = Minecraft.getInstance().font;
        int y = box.y();
        for (var player : box.players()) {
            String name = player.getScoreboardName();
            // The heads follow the nearest side of the screen
            int head = box.right() ? box.x() + box.width() - Talkers.HEAD : box.x();
            int text = box.right() ? head - 4 - font.width(name) : head + Talkers.HEAD + 4;
            graphics.fill(head, y, head + Talkers.HEAD, y + Talkers.HEAD, Talkers.ring(player));
            PlayerFaceRenderer.draw(graphics, player.getSkin(), head + 1, y + 1, Talkers.HEAD - 2);
            graphics.drawString(font, name, text, y + 3, 0xFFFFFFFF);
            y += Talkers.ROW;
        }
    }

    /** Without the usual blur, so the rest of the HUD can be seen while placing the box. */
    abstract static class ClearScreen extends Screen {
        private final Look.Figure figure = new Look.Figure();

        ClearScreen(Component title) {
            super(title);
        }

        @Override
        public void renderBackground(GuiGraphics graphics, int mouseX, int mouseY, float delta) {
            var player = this instanceof VolumeScreen screen ? screen.player : minecraft.player;
            int x = width / 2 - 112, y = height / 2 - 76;
            Look.panel(graphics, x, y, 224, 120, 56, this instanceof VolumeScreen ? "Volume" : "Widget and range", title.getString());
            figure.draw(graphics, player.getSkin(), x + 172, y + 2, 40, 50, mouseX, mouseY, false);
        }
    }

    abstract static class BoxWidget extends AbstractWidget {
        Talkers.Box box;

        BoxWidget(Component message) {
            super(0, 0, 0, 0, message);
        }

        @Override
        protected void renderWidget(GuiGraphics graphics, int mouseX, int mouseY, float delta) {
            draw(graphics, box);
            graphics.renderOutline(getX() - 2, getY() - 2, getWidth() + 4, getHeight() + 4, 0xA0FFFFFF); // shows what to drag
        }
    }
}
