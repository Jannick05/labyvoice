package labyvoice;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.PlayerFaceRenderer;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.model.geom.ModelLayers;
import net.minecraft.client.model.player.PlayerModel;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.resources.DefaultPlayerSkin;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.util.ARGB;
import net.minecraft.world.entity.player.PlayerModelType;
import net.minecraft.world.entity.player.PlayerSkin;

import java.time.Clock;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;

/** The colors and shapes of the Smaragd mod: dark panels with stepped corners, and a pixel landscape. */
final class Look {
    static final int ACTION = 0xFF1F9A62, SKY = 0xFF6FA8FF, GREEN = 0xFF5EE9B5, GOLD = 0xFFFACC15, RED = 0xFFFF6B6E, TEXT = 0xFFFFFFFF, MUTED = 0xFF9AA2B3,
            DIM = 0xFF454D5F, OUTLINE = 0xFF04060B, PANEL = 0xFF0E111B, SIDE = 0xFF161A25, BORDER = 0xFF2F3545, FIELD = 0xFF060911, ROW = 0xFF1A1F2B,
            HOVER = 0xFF232A3A, GREY = 0xFF282D3C, STRIP = 0xFF3A74E0;
    static final int LIP = 0xFF141824;
    private static final int TITLE_EDGE = 0xFF0D2A5C;
    /** The part of the landscape that is ground, which the title stays above. */
    static final int GROUND = 8;
    private static final int[] DAY = {0xFF3B86EE, 0xFF3474E0, 0xFF3A63D0}, DUSK = {0xFFA84E80, 0xFFCF6455, 0xFFE58C48}, NIGHT = {0xFF1A2760, 0xFF151F4E, 0xFF11183F};
    /** The sky follows the time where you are. */
    static Clock clock = Clock.systemDefaultZone();
    private static final int SCENE_WIDTH = 512, SCENE_HEIGHT = 72;
    private static final Identifier SCENE = Identifier.fromNamespaceAndPath("labyvoice", "textures/gui/scene.png");
    private static final Map<UUID, CompletableFuture<PlayerSkin>> SKINS = new HashMap<>();

    private static Font font() {
        return Minecraft.getInstance().font;
    }

    /** The corners are cut in steps of one pixel: one step when small, two when r is 5 or more. */
    static void round(GuiGraphics g, int x, int y, int w, int h, int r, int color) {
        int cut = Math.min(r <= 0 ? 0 : r < 5 ? 1 : 2, Math.min(w, h) / 2);
        for (int i = 0; i < cut; i++) {
            g.fill(x + cut - i, y + i, x + w - cut + i, y + i + 1, color);
            g.fill(x + cut - i, y + h - 1 - i, x + w - cut + i, y + h - i, color);
        }
        g.fill(x, y + cut, x + w, y + h - cut, color);
    }

    static void card(GuiGraphics g, int x, int y, int w, int h, int r, int border, int fill) {
        round(g, x, y, w, h, r, border);
        round(g, x + 1, y + 1, w - 2, h - 2, Math.max(0, r - 1), fill);
    }

    /** The chosen row: colored, with slanted fields, a light top and a dark bottom. */
    static void strip(GuiGraphics g, int x, int y, int w, int h) {
        round(g, x, y, w, h, 1, OUTLINE);
        int right = x + w - 1;
        g.fill(x + 1, y + 1, right, y + h - 1, STRIP);
        for (int i = 1; i < h - 1; i++) {
            int first = Math.min(x + w * 55 / 100 + h - i, right), second = Math.min(x + w * 78 / 100 + h - i, right);
            g.fill(first, y + i, second, y + i + 1, 0x240A1230);
            g.fill(second, y + i, right, y + i + 1, 0x470A1230);
        }
        g.fill(x + 1, y + 1, right, y + 2, 0x48FFFFFF);
        g.fill(x + 1, y + h - 3, right, y + h - 1, 0x660A1230);
    }

    static void raised(GuiGraphics g, int x, int y, int w, int h, int fill, int lip) {
        round(g, x, y, w, h, 4, OUTLINE);
        round(g, x + 1, y + 1, w - 2, h - 2, 3, lip);
        round(g, x + 1, y + 1, w - 2, h - 4, 3, fill);
        g.fill(x + 2, y + 1, x + w - 2, y + 2, 0x38FFFFFF);
    }

    /** The window: a side menu to the left and the landscape at the top. left, w and hero are the part beside the side menu. */
    static void window(GuiGraphics g, int left, int top, int w, int h, int side, int hero, int titleEnd) {
        int x = left - side, full = w + side;
        for (int i = 6; i >= 1; i--) round(g, x - i, top - i + 3, full + i * 2, h + i * 2, 5 + i, 0x14000000);
        round(g, x - 2, top - 2, full + 4, h + 4, 6, OUTLINE);
        round(g, x - 1, top - 1, full + 2, h + 2, 5, BORDER);
        round(g, x, top, full, h, 4, PANEL);
        round(g, x, top, side, h, 4, SIDE);
        g.fill(left - 4, top, left, top + h, SIDE);

        landscape(g, left, top, w, hero, titleEnd, 0);
        g.fill(left - 1, top, left, top + h, OUTLINE);
    }

    /** A small window with only the landscape. */
    static void panel(GuiGraphics g, int x, int y, int w, int h, int hero, int titleEnd) {
        for (int i = 6; i >= 1; i--) round(g, x - i, y - i + 3, w + i * 2, h + i * 2, 5 + i, 0x14000000);
        round(g, x - 2, y - 2, w + 4, h + 4, 6, OUTLINE);
        round(g, x - 1, y - 1, w + 2, h + 2, 5, BORDER);
        round(g, x, y, w, h, 4, PANEL);
        landscape(g, x, y, w, hero, titleEnd, 0);
    }

    static void panel(GuiGraphics g, int x, int y, int w, int h, int hero, String small, String title) {
        int room = w - 70;
        panel(g, x, y, w, h, hero, x + 12 + Math.min(room, Math.max(font().width(small.toUpperCase(Locale.ROOT)) + small.length(), font().width(title) * 3 / 2)));
        title(g, small, title, x + 12, y + (hero - GROUND) / 2, room, false);
    }

    /** Clouds, stars, the sun and the moon stay to the right of titleEnd. The shift chooses another part of the ground. */
    static void landscape(GuiGraphics g, int left, int top, int w, int hero, int titleEnd, int shift) {
        float hour = LocalTime.now(clock).toSecondOfDay() / 3600f;
        float dusk = Math.max(0, 1 - Math.min(Math.abs(hour - 6.5f), Math.abs(hour - 19.5f)) / 1.5f);
        boolean dark = hour < 6.5f || hour >= 19.5f;
        int[] skies = new int[3];
        for (int i = 0; i < 3; i++) skies[i] = ARGB.srgbLerp(dusk, dark ? NIGHT[i] : DAY[i], DUSK[i]);
        int right = left + w, low = hero - GROUND;
        for (int i = 0; i < low; i++) {
            int end = right - Math.max(0, 1 - i); // the window's own corner
            int first = Math.min(end, left + Math.round(w * 0.36f) + hero - i), second = Math.min(end, left + Math.round(w * 0.7f) + hero - i);
            g.fill(left, top + i, first, top + i + 1, skies[0]);
            g.fill(first, top + i, second, top + i + 1, skies[1]);
            g.fill(second, top + i, end, top + i + 1, skies[2]);
        }
        g.enableScissor(left, top + 1, right - 1, top + low);
        long now = System.currentTimeMillis();
        for (int i = 0; dark && i < w / 9; i++) {
            int x = left + i * 7919 % w, y = top + 2 + i * 104729 % Math.max(1, low - 16);
            float light = (0.55f + 0.45f * (float) Math.sin(now % 100_000 / 500.0 + i * 2.4)) * (1 - dusk) * Math.clamp((x - titleEnd) / 12f, 0f, 1f);
            g.fill(x, y, x + 1, y + 1, (int) (light * 255) << 24 | 0xE8EEFF);
        }
        int orb = left + w * 64 / 100;
        if (orb > titleEnd + 6) {
            round(g, orb, top + 6, 11, 11, 5, dark ? 0xFFE6ECFA : 0xFFFFE27A);
            round(g, orb + 1, top + 7, 9, 9, 5, dark ? 0xFFF7F9FF : 0xFFFFD23F);
            if (dark) {
                g.fill(orb + 3, top + 9, orb + 5, top + 11, 0xFFC9D2E8);
                g.fill(orb + 6, top + 12, orb + 8, top + 13, 0xFFC9D2E8);
            }
        }
        int cloud = dark ? 0x6F7CA8 : 0xF2F5FB;
        for (int i = 0; i < 4; i++) {
            int size = i % 2 == 0 ? 2 : 1, span = w + 60;
            int cloudX = left - 30 + (int) ((now % 100_000_000 * (0.003 + 0.0015 * size) + i * span * 0.27) % span);
            // Clouds fade before they reach the title
            cloud(g, cloudX, top + (i % 3 == 0 ? 4 : low - 4 - 5 * size), size, Math.clamp((cloudX - titleEnd) / 24f, 0f, 1f), cloud);
        }
        g.disableScissor();
        int scene = Math.min(hero + 4, SCENE_HEIGHT); // the jagged ground reaches a little below
        g.blit(RenderPipelines.GUI_TEXTURED, SCENE, left, top + hero + 4 - scene, SCENE_WIDTH - w - shift, SCENE_HEIGHT - scene, w, scene, SCENE_WIDTH, SCENE_HEIGHT,
                ARGB.srgbLerp(dusk, dark ? 0xFF6673A6 : 0xFFFFFFFF, 0xFFE3B9A8));
    }

    private static void cloud(GuiGraphics g, int x, int y, int s, float alpha, int color) {
        if (alpha <= 0) return;
        int shade = (int) (alpha * 255) << 24;
        g.fill(x + 3 * s, y, x + 11 * s, y + 2 * s, shade | color);
        g.fill(x, y + 2 * s, x + 14 * s, y + 4 * s, shade | color);
        g.fill(x, y + 4 * s, x + 14 * s, y + 5 * s, shade | (color >> 1 & 0x7F7F7F) + (color >> 2 & 0x3F3F3F));
    }

    /** A small line above or below a large title with a thick edge. Returns where the title ends. */
    static int title(GuiGraphics g, String small, String title, int x, int middle, int room, boolean below) {
        int smallY = below ? middle + 4 : middle - 12;
        String line = clip(small.toUpperCase(Locale.ROOT), room * 6 / 7);
        // Below the title it is in front of the grass, so it needs the edge too
        if (below) for (int dy = -1; dy <= 1; dy++) for (int dx = -1; dx <= 1; dx++) spaced(g, line, x + dx, smallY + dy, TITLE_EDGE);
        int at = spaced(g, line, x, smallY, 0xFFE4EEFF);
        // Only sizes where every dot in the letters fills whole pixels on the screen
        int pixel = Minecraft.getInstance().getWindow().getGuiScale();
        int size = Math.round(1.5f * pixel);
        while (size > pixel && font().width(title) * size > room * pixel) size--;
        float scale = size / (float) pixel;
        String shown = clip(title, (int) (room / scale));
        g.pose().pushMatrix();
        g.pose().translate(x, middle - (below ? 11 : 1) + Math.max(0, 1.5f - scale) * 4);
        g.pose().scale(scale, scale);
        for (int dy = -1; dy <= 2; dy++) for (int dx = -1; dx <= 1; dx++) g.drawString(font(), shown, dx, dy, TITLE_EDGE, false);
        g.drawString(font(), shown, 0, 0, TEXT, false);
        g.pose().popMatrix();
        return Math.max(at, x + Math.round(font().width(shown) * scale));
    }

    /** Returns where the text ends. */
    private static int spaced(GuiGraphics g, String text, int x, int y, int color) {
        for (char letter : text.toCharArray()) {
            g.drawString(font(), String.valueOf(letter), x, y, color, false);
            x += font().width(String.valueOf(letter)) + 1;
        }
        return x;
    }

    /** Bold, but only half a dot wider than normal. */
    static void strong(GuiGraphics g, String text, int x, int y) {
        g.drawString(font(), text, x, y, TEXT);
        g.pose().pushMatrix();
        g.pose().translate(0.5f, 0);
        g.drawString(font(), text, x, y, TEXT);
        g.pose().popMatrix();
    }

    static String clip(String text, int max) {
        return font().width(text) <= max ? text : font().plainSubstrByWidth(text, Math.max(0, max - font().width("..."))) + "...";
    }

    static List<String> wrap(String text, int width) {
        List<String> lines = new ArrayList<>();
        font().getSplitter().splitLines(text, width, Style.EMPTY, false, (style, start, end) -> lines.add(text.substring(start, end)));
        return lines;
    }

    static void face(GuiGraphics g, UUID player, int x, int y, int size) {
        round(g, x - 1, y - 1, size + 2, size + 2, 1, OUTLINE);
        PlayerFaceRenderer.draw(g, skin(player), x, y, size);
    }

    /** Asks Mojang the first time a player is shown, and shows the default skin until the answer comes. */
    static PlayerSkin skin(UUID player) {
        Minecraft mc = Minecraft.getInstance();
        PlayerSkin standard = DefaultPlayerSkin.get(player);
        return SKINS.computeIfAbsent(player, id -> CompletableFuture.supplyAsync(() -> mc.services().profileResolver().fetchById(id), Thread::startVirtualThread)
                .thenComposeAsync(profile -> profile.map(mc.getSkinManager()::get).orElse(CompletableFuture.completedFuture(Optional.empty())), mc)
                .thenApply(skin -> skin.orElse(standard)).exceptionally(error -> standard)).getNow(standard);
    }

    static void sound(SoundEvent sound, float pitch, float volume) {
        Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(sound, pitch, volume));
    }

    /** A player who looks at the mouse. Each needs its own model, because the game draws them after all of them are placed. */
    static final class Figure {
        private final PlayerModel wide, slim;

        Figure() {
            var models = Minecraft.getInstance().getEntityModels();
            wide = new PlayerModel(models.bakeLayer(ModelLayers.PLAYER), false);
            slim = new PlayerModel(models.bakeLayer(ModelLayers.PLAYER_SLIM), true);
        }

        void draw(GuiGraphics g, PlayerSkin skin, int x, int y, int w, int h, int mouseX, int mouseY, boolean wave) {
            PlayerModel model = skin.model() == PlayerModelType.SLIM ? slim : wide;
            double time = System.currentTimeMillis() % 1_000_000 / 1000.0;
            float turn = (float) Math.atan((mouseX - x - w / 2.0) / 80), nod = (float) Math.atan((mouseY - y - h / 5.0) / 80);
            model.head.yRot = -turn * 0.5f;
            model.head.xRot = nod * 0.4f;
            float breath = 0.06f + 0.03f * (float) Math.sin(time * 2);
            model.rightArm.zRot = wave ? 2.5f + 0.35f * (float) Math.sin(time * 12) : breath;
            model.leftArm.zRot = -breath;
            g.submitSkinRenderState(model, skin.body().texturePath(), 0.97f * h / 2.125f, -4, turn * 25, -1.0625f, x, y, x + w, y + h);
        }
    }

    /** The bar of a slider, with its text on top. */
    static void slider(GuiGraphics g, AbstractWidget slider, double value) {
        int x = slider.getX(), y = slider.getY(), w = slider.getWidth(), h = slider.getHeight(), knob = x + (int) Math.round(value * (w - 10));
        boolean over = slider.isHoveredOrFocused();
        card(g, x, y, w, h, 4, over ? SKY : BORDER, FIELD);
        if (knob > x + 1) strip(g, x + 1, y + 1, knob - x + 4, h - 2);
        raised(g, knob, y, 10, h, over ? 0xFF2DB878 : ACTION, 0xFF0F5F3B);
        g.drawCenteredString(font(), slider.getMessage(), x + w / 2, y + (h - 8) / 2, TEXT);
    }

    /** A real widget, so the keyboard and the narrator work too. */
    abstract static class Clickable extends AbstractWidget {
        private final Runnable action;

        Clickable(int x, int y, int w, int h, String message, Runnable action) {
            super(x, y, w, h, Component.literal(message));
            this.action = action;
        }

        void run() {
            action.run();
        }

        @Override
        public void onClick(MouseButtonEvent event, boolean doubleClick) {
            run();
        }

        @Override
        public boolean keyPressed(KeyEvent event) {
            if (!active || !visible || !event.isSelection()) return false;
            playDownSound(Minecraft.getInstance().getSoundManager());
            run();
            return true;
        }

        @Override
        protected void updateWidgetNarration(NarrationElementOutput output) {
            defaultButtonNarrationText(output);
        }
    }

    /** A line of text with a switch at the end. */
    static final class Switch extends Clickable {
        private final String label;
        private final Consumer<Boolean> changed;
        private boolean on;

        Switch(int x, int y, int w, String label, boolean on, Consumer<Boolean> changed) {
            super(x, y, w, 16, label, null);
            this.label = label;
            this.on = on;
            this.changed = changed;
            setMessage(Component.literal(label + (on ? ", on" : ", off")));
        }

        @Override
        void run() {
            on = !on;
            setMessage(Component.literal(label + (on ? ", on" : ", off")));
            changed.accept(on);
        }

        @Override
        protected void renderWidget(GuiGraphics g, int mouseX, int mouseY, float delta) {
            if (isHoveredOrFocused()) round(g, getX(), getY(), width, height, 4, GREY);
            g.drawString(font(), clip(label, width - 32), getX() + 5, getY() + 4, isHoveredOrFocused() ? TEXT : MUTED);
            int x = getX() + width - 23, y = getY() + 3;
            card(g, x, y, 18, 10, 3, OUTLINE, on ? ACTION : DIM);
            round(g, on ? x + 9 : x + 1, y + 1, 8, 8, 2, TEXT);
        }
    }

    static final class Button extends Clickable {
        private final int fill, over, lip;

        private Button(int x, int y, int w, int h, String label, int fill, int over, int lip, Runnable action) {
            super(x, y, w, h, label, action);
            this.fill = fill;
            this.over = over;
            this.lip = lip;
        }

        static Button primary(int x, int y, int w, int h, String label, Runnable action) {
            return new Button(x, y, w, h, label, ACTION, 0xFF2DB878, 0xFF0F5F3B, action);
        }

        static Button close(int x, int y, Runnable action) {
            return new Button(x, y, 19, 19, "x", GREY, 0xFFD73431, LIP, action);
        }

        @Override
        protected void renderWidget(GuiGraphics g, int mouseX, int mouseY, float delta) {
            raised(g, getX(), getY(), width, height, !active ? GREY : isHoveredOrFocused() ? over : fill, active ? lip : LIP);
            String label = getMessage().getString();
            g.drawString(font(), label, getX() + (width - font().width(label) + 1) / 2, getY() + (height - 9) / 2, active ? TEXT : MUTED);
        }
    }
}
