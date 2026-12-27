package labyvoice;

import de.maxhenkel.voicechat.gui.VoiceChatScreenBase;
import de.maxhenkel.voicechat.gui.onboarding.OnboardingScreenBase;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;

/** The same look for Simple Voice Chat's own menu. Called by the mixins in labyvoice.menu, which only replace what is drawn. */
public final class Menu {
    private static Look.Figure figure;

    private Menu() {
    }

    /** Whether one of Simple Voice Chat's screens is open. */
    public static boolean open() {
        var screen = Minecraft.getInstance().screen;
        return screen instanceof VoiceChatScreenBase || screen instanceof OnboardingScreenBase;
    }

    /** How much of the landscape is above their window, where there is room for it. */
    private static int above(VoiceChatScreenBase screen) {
        return Math.clamp(screen.getGuiTop() - 8, 0, 36);
    }

    /** Draws a new message above everything else. */
    public static void message(GuiGraphics g) {
        MessageToast.drawLast(g);
    }

    public static void window(GuiGraphics g, VoiceChatScreenBase screen, int w, int h, int mouseX, int mouseY) {
        int above = above(screen), x = screen.getGuiLeft(), y = screen.getGuiTop() - above, hero = above + 19;
        Look.panel(g, x, y, w, h + above, hero, x + w * 55 / 100);
        var player = Minecraft.getInstance().player;
        if (player == null || above < 28) return;
        if (figure == null) figure = new Look.Figure();
        figure.draw(g, player.getSkin(), x + w - 46, y + 2, 40, hero - 6, mouseX, mouseY, false);
    }

    /** False outside of a world, where their menu has no window. */
    public static boolean title(GuiGraphics g, VoiceChatScreenBase screen, String title) {
        if (Minecraft.getInstance().level == null) return false;
        int above = above(screen), w = screen.width - 2 * screen.getGuiLeft();
        if (above < 16) g.drawCenteredString(Minecraft.getInstance().font, title, screen.width / 2, screen.getGuiTop() + 1 - above / 2, Look.TEXT);
        else Look.title(g, "Simple Voice Chat", title, screen.getGuiLeft() + 10, screen.getGuiTop() - above + (above + 19 - Look.GROUND) / 2, w - 60, false);
        return true;
    }

    public static void button(GuiGraphics g, AbstractWidget button) {
        int calm = button.getWidth() == button.getHeight() ? 0xFF667089 : Look.GREY; // their icons are dark
        Look.raised(g, button.getX(), button.getY(), button.getWidth(), button.getHeight(), !button.active ? calm == Look.GREY ? Look.FIELD : Look.DIM : button.isHoveredOrFocused() ? Look.ACTION : calm,
                button.active && button.isHoveredOrFocused() ? 0xFF0F5F3B : Look.LIP);
    }

    public static void slider(GuiGraphics g, AbstractWidget slider, double value) {
        Look.slider(g, slider, value);
    }

    public static void knob(GuiGraphics g, int x, int y, int w, int h) {
        Look.raised(g, x, y, w, h, Look.ACTION, 0xFF0F5F3B);
    }

    public static void field(GuiGraphics g, int x, int y, int w, int h) {
        Look.card(g, x, y, w, h, 4, Look.BORDER, Look.FIELD);
    }

    public static void row(GuiGraphics g, int left, int top, int right, int bottom, boolean hovered) {
        Look.card(g, left, top, right - left, bottom - top, 4, hovered ? Look.SKY : Look.BORDER, hovered ? Look.HOVER : Look.ROW);
    }
}
