package labyvoice;

import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.screen.v1.Screens;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.PlayerFaceRenderer;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;

import java.util.List;

/** Everything that is named differently between 1.21.11 and 26.x. */
final class Compat {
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
        graphics.fill(box.x(), box.y(), box.x() + box.width(), box.y() + box.height(), 0x90000000);
        int y = box.y() + 2;
        for (var player : box.players()) {
            PlayerFaceRenderer.draw(graphics, player.getSkin(), box.x() + 2, y, 8);
            graphics.drawString(Minecraft.getInstance().font, player.getScoreboardName(), box.x() + 13, y, 0xFFFFFFFF);
            y += Talkers.ROW;
        }
    }

    /** Without the usual blur, so the rest of the HUD can be seen while placing the box. */
    abstract static class ClearScreen extends Screen {
        ClearScreen(Component title) {
            super(title);
        }

        @Override
        public void renderBackground(GuiGraphics graphics, int mouseX, int mouseY, float delta) {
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
        }
    }
}
