package labyvoice;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.toasts.Toast;
import net.minecraft.client.gui.components.toasts.ToastManager;
import org.joml.Matrix3x2f;

import java.util.List;
import java.util.UUID;

/** A new message in the corner of the screen. The next one takes its place, so many messages do not line up. */
final class MessageToast implements Toast {
    private static final int SHOWN = 5_000; // ms

    private static boolean last; // whether drawLast is called, which it is not if another mod is in the way
    private static MessageToast waiting;
    private static Matrix3x2f place;

    private UUID sender;
    private String name;
    private List<String> lines;
    private boolean changed;
    private long since;
    private Visibility visibility = Visibility.SHOW;

    static void show(UUID sender, String name, String text) {
        if (LabyVoice.menu instanceof FriendsScreen) return; // the number beside the friend shows it already
        ToastManager toasts = Minecraft.getInstance().getToastManager();
        MessageToast toast = toasts.getToast(MessageToast.class, NO_TOKEN);
        boolean open = toast != null;
        if (!open) toast = new MessageToast();
        toast.sender = sender;
        toast.name = name;
        List<String> lines = Look.wrap(text, toast.width() - 46);
        toast.lines = lines.size() <= 2 ? lines : List.of(lines.get(0), Look.clip(lines.get(1) + " " + lines.get(2), toast.width() - 46));
        toast.changed = true;
        if (!open) toasts.addToast(toast);
    }

    @Override
    public Visibility getWantedVisibility() {
        return visibility;
    }

    @Override
    public void update(ToastManager toasts, long time) {
        if (changed) since = time;
        changed = false;
        visibility = !(LabyVoice.menu instanceof FriendsScreen) && time - since < SHOWN * toasts.getNotificationDisplayTimeMultiplier() ? Visibility.SHOW : Visibility.HIDE;
    }

    @Override
    public int width() {
        return 200;
    }

    @Override
    public int height() {
        return 28 + 10 * lines.size();
    }

    /** Widgets of other mods can be drawn after the game's own toasts, so the toast only says where it is, and is drawn at the very end. */
    @Override
    public void render(GuiGraphics g, Font font, long time) {
        if (last) {
            waiting = this;
            place = new Matrix3x2f(g.pose());
        } else {
            draw(g, font);
        }
    }

    static void drawLast(GuiGraphics g) {
        last = true;
        if (waiting == null) return;
        g.nextStratum();
        g.pose().pushMatrix();
        g.pose().set(place);
        waiting.draw(g, Minecraft.getInstance().font);
        g.pose().popMatrix();
        waiting = null;
    }

    private void draw(GuiGraphics g, Font font) {
        int w = width() - 4, h = height() - 6;
        Look.round(g, 1, 3, w + 2, h + 2, 5, Look.OUTLINE);
        Look.card(g, 2, 4, w, h, 4, Look.BORDER, Look.PANEL);
        g.fill(3, 7, 5, h + 1, Look.SKY);
        Look.card(g, 10, 9, 22, 22, 4, Look.BORDER, Look.FIELD);
        Look.face(g, sender, 13, 12, 16);
        Look.strong(g, Look.clip(name, w - 44), 38, 9);
        for (int i = 0; i < lines.size(); i++) g.drawString(font, lines.get(i), 38, 20 + i * 10, Look.MUTED);
    }
}
