package labyvoice;

import de.maxhenkel.voicechat.gui.VoiceChatScreen;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

import java.util.List;

/** The settings: drag the box to where it should be, and choose how far away players can be heard and whose cosmetics are shown. */
public final class TalkersScreen extends Compat.ClearScreen {
    static boolean open;

    public TalkersScreen() {
        super(Component.literal("LabyLink"));
    }

    static void addButton() {
        ScreenEvents.AFTER_INIT.register((mc, screen, width, height) -> {
            if (!(screen instanceof VoiceChatScreen menu)) return;
            Compat.widgets(screen).add(Button.builder(Component.literal("LabyLink settings"),
                    button -> mc.setScreenAndShow(new TalkersScreen())).bounds(width / 2 - 97, height - menu.getGuiTop() + 4, 195, 20).build());
        });
    }

    @Override
    protected void init() {
        open = true;
        addRenderableWidget(new RangeSlider(width / 2 - 100, height / 2 - 12));
        addRenderableWidget(new Look.Switch(width / 2 - 100, height / 2 + 14, 200, "LabyMod cosmetics on others", Talkers.otherCosmetics, on -> Talkers.otherCosmetics = on));
        addRenderableWidget(new Look.Switch(width / 2 - 100, height / 2 + 32, 200, "LabyMod cosmetics on yourself", Talkers.ownCosmetics, on -> Talkers.ownCosmetics = on));
        addRenderableWidget(Compat.done(width / 2 - 100, height / 2 + 54, this::onClose));
        addRenderableWidget(new Example());
    }

    @Override
    public void removed() {
        open = false;
        Talkers.save();
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    private static final class RangeSlider extends Compat.Slider {
        private static final int STEPS = Talkers.MAX_RANGE - Talkers.MIN_RANGE;

        RangeSlider(int x, int y) {
            super(x, y, (Talkers.range - Talkers.MIN_RANGE) / (double) STEPS);
            updateMessage();
        }

        @Override
        protected void updateMessage() {
            setMessage(Component.literal("Hearing range: " + Talkers.range + " blocks"));
        }

        @Override
        protected void applyValue() {
            Talkers.range = Talkers.MIN_RANGE + (int) Math.round(value * STEPS);
        }
    }

    /** Shows yourself as if you were talking. */
    private static final class Example extends Compat.BoxWidget {
        private double grabX, grabY;

        Example() {
            super(Component.literal("Players talking nearby, drag to move"));
            place();
        }

        private void place() {
            box = Talkers.box(List.of(Minecraft.getInstance().player));
            setRectangle(box.width(), box.height(), box.x(), box.y());
        }

        @Override
        public void onClick(MouseButtonEvent event, boolean doubleClick) {
            grabX = event.x() - getX();
            grabY = event.y() - getY();
        }

        @Override
        protected void onDrag(MouseButtonEvent event, double dx, double dy) {
            var window = Minecraft.getInstance().getWindow();
            Talkers.x = Math.clamp((event.x() - grabX - Talkers.MARGIN) / (window.getGuiScaledWidth() - getWidth() - 2 * Talkers.MARGIN), 0, 1);
            Talkers.y = Math.clamp((event.y() - grabY - Talkers.MARGIN) / (window.getGuiScaledHeight() - getHeight() - 2 * Talkers.MARGIN), 0, 1);
            place();
        }

        @Override
        protected void updateWidgetNarration(NarrationElementOutput output) {
            defaultButtonNarrationText(output);
        }
    }
}
