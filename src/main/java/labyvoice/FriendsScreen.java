package labyvoice;

import net.laby.labyconnect.protocol.chat.ChatAttachmentEntry;
import net.laby.labyconnect.protocol.chat.ChatMessageEntry;
import net.laby.labyconnect.protocol.chat.ChatMessageReactionEntry;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundEvents;
import org.lwjgl.PointerBuffer;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.util.tinyfd.TinyFileDialogs;

import java.io.File;
import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.stream.IntStream;
import java.util.stream.Stream;

/** LabyMod friends in the side menu, and the chat with one of them beside it. Looks like the menu of the Smaragd mod. */
public final class FriendsScreen extends Screen {
    private static final int ROW = 24, LINE = 10;
    private static final int GROUPED = 5 * 60_000; // messages closer than this share one name and time

    private static final int PICTURE_WIDTH = 200, PICTURE_HEIGHT = 100, CHIP = 13;
    /** The same six as LabyMod, in the same order as in the picture. */
    private static final List<String> REACTIONS = List.of("👍", "❤️", "😂", "😮", "😢", "🔥");
    private static final Identifier REACTION_ICONS = Identifier.fromNamespaceAndPath("labyvoice", "textures/gui/reactions.png");
    private static final int PICKER_WIDTH = REACTIONS.size() * CHIP + 4, PICKER_HEIGHT = 15;

    /** A picture and the size it is shown in. */
    private record Shown(ChatAttachmentEntry file, int width, int height) {
    }

    /** A message; y counts from the top of the conversation. The id is 0 until it is sent, and the heading is empty when the one before has the same. */
    private record Bubble(long id, boolean mine, String heading, List<String> lines, List<Shown> pictures, ChatMessageReactionEntry[] reactions, int y, int width, int height, String note) {
    }

    /** Something to click in the conversation. */
    private record Hit(int x, int y, int width, int height, Runnable action) {
        boolean at(double mouseX, double mouseY) {
            return mouseX >= x && mouseX < x + width && mouseY >= y && mouseY < y + height;
        }
    }

    private final Friends friends;
    private Friends.Friend chat;
    private EditBox input, search;
    private boolean searching; // whether the search had the focus before the widgets were replaced
    private final List<Bubble> bubbles = new ArrayList<>();
    private int content; // the height of the conversation
    private final List<Hit> hits = new ArrayList<>(); // renewed every frame, the topmost first
    private long hovered; // the message with the reactions to choose from
    private ChatAttachmentEntry large; // the picture that fills the screen
    private volatile boolean choosing;
    private Pictures.Upload draft; // a pasted picture, until you say yes to send it
    private Friends.Friend draftTo;
    private int seen, firstFriend;
    private int left, top, w, h, side, hero, titleEnd;
    private double scroll, shownScroll; // up from the newest message
    private Friends.Friend shownChat;
    private long frame = System.nanoTime();
    private double ease; // how much of the way moving things go in this frame
    private final Map<UUID, Double> rows = new HashMap<>(); // where each friend is drawn on the way to a new place
    private final Map<UUID, Look.Figure> figures = new HashMap<>();

    FriendsScreen(Friends friends) {
        super(Component.literal("LabyMod friends"));
        this.friends = friends;
        chat = friends.open;
    }

    @Override
    protected void init() {
        seen = friends.version;
        List<Friends.Friend> list = friends.list();
        if (!list.contains(chat)) chat = null;
        friends.view(chat);
        if (search == null) {
            search = new EditBox(font, 0, 0, 0, 10, Component.literal("Search for friends"));
            search.setBordered(false);
            search.setMaxLength(32);
            search.setResponder(text -> {
                firstFriend = 0;
                seen = -1;
            });
        }
        list = found();

        int full = Math.min(600, width - 12);
        h = Math.min(350, height - 12);
        side = full < 380 ? 100 : 128;
        hero = h >= 270 ? 58 : 46;
        left = (width - full) / 2 + side;
        top = (height - h) / 2;
        w = full - side;

        var home = new Look.Clickable(left - side + 5, top + 5, side - 11, 23, "Show the front page", () -> open(null)) {
            @Override
            protected void renderWidget(GuiGraphics g, int mouseX, int mouseY, float delta) {
                if (isHoveredOrFocused()) Look.round(g, getX(), getY(), width, height, 4, 0x30FFFFFF); // the name below is part of the background
            }
        };
        home.active = chat != null;
        if (chat != null) home.setTooltip(Tooltip.create(Component.literal("Back to the front page")));
        addRenderableWidget(home);
        search.setPosition(left - side + 22, top + 39);
        search.setWidth(side - 33);
        addRenderableWidget(search);
        int rows = (h - 55 - 42) / ROW;
        firstFriend = Math.clamp(firstFriend, 0, Math.max(0, list.size() - rows));
        int y = top + 55;
        for (Friends.Friend friend : list.subList(firstFriend, Math.min(list.size(), firstFriend + rows))) {
            addRenderableWidget(new Row(friend, left - side + 5, y));
            y += ROW;
        }
        var share = new Look.Switch(left - side + 5, top + h - 39, side - 11, "Share server", Talkers.showServer, friends::showServer);
        share.setTooltip(Tooltip.create(Component.literal("Your friends can see the address of the server you play on.")));
        addRenderableWidget(share);
        layout();
        if (chat == null) {
            input = null;
            portraits(list);
        } else {
            int send = font.width("Send") + 18;
            if (input == null) {
                input = new EditBox(font, 0, 0, 0, 10, Component.literal("Message"));
                input.setBordered(false);
                input.setMaxLength(500);
                input.setResponder(text -> friends.typing(text.isBlank() ? null : chat));
            }
            input.setPosition(left + 43, top + h - 21);
            input.setWidth(w - 65 - send);
            input.setEditable(friends.isAuthenticated());
            addRenderableWidget(input);
            var button = Look.Button.primary(left + w - 12 - send, top + h - 27, send, 19, "Send", this::send);
            button.active = friends.isAuthenticated();
            addRenderableWidget(button);
            var picture = Look.Button.primary(left + 12, top + h - 27, 19, 19, "+", this::choose);
            picture.active = friends.isAuthenticated();
            picture.setTooltip(Tooltip.create(Component.literal("Send a picture or a GIF. You can also drag the file here or press Ctrl+V.")));
            addRenderableWidget(picture);
        }
        addRenderableWidget(Look.Button.close(left + w - 29, top + (hero - Look.GROUND) / 2 - 9, this::onClose));
    }

    private List<Friends.Friend> found() {
        String text = search.getValue().strip().toLowerCase(Locale.ROOT);
        return friends.list().stream().filter(friend -> friend.entry.getName().toLowerCase(Locale.ROOT).contains(text)).toList();
    }

    /** The first friends who are online, as figures in the empty chat. */
    private void portraits(List<Friends.Friend> list) {
        List<Friends.Friend> online = friends.isAuthenticated() ? list.stream().filter(Friends.Friend::online).limit(Math.min(5, (w - 10) / 82)).toList() : List.of();
        int tall = Math.min(136, listHeight() - 26);
        if (tall < 80) return;
        int x = left + (w - online.size() * 82 + 6) / 2;
        for (Friends.Friend friend : online) {
            addRenderableWidget(new Portrait(friend, x, listTop() + (listHeight() - tall) / 2 + 10, tall));
            x += 82;
        }
    }

    private Look.Figure figure(Friends.Friend friend) {
        return figures.computeIfAbsent(friend.id, id -> new Look.Figure());
    }

    private int listTop() {
        return top + hero + 8;
    }

    private int listHeight() {
        return h - hero - 8 - 32;
    }

    private void layout() {
        int before = content;
        long first = bubbles.isEmpty() ? -1 : bubbles.getFirst().id();
        bubbles.clear();
        content = 0;
        if (chat == null) return;
        UUID sender = null;
        long time = 0, sent = 0, read = 0; // your newest message, and the newest that the friend has read
        for (ChatMessageEntry message : chat.messages.values()) {
            if (message.getSender().equals(chat.id)) continue;
            sent = message.getId();
            if (sent <= chat.seen) read = sent;
        }
        for (ChatMessageEntry message : chat.messages.values()) {
            boolean same = message.getSender().equals(sender) && message.getCreatedAt() - time <= GROUPED;
            sender = message.getSender();
            time = message.getCreatedAt();
            boolean mine = !sender.equals(chat.id);
            bubble(message.getId(), mine, same ? "" : (mine ? "You" : chat.entry.getName()) + " · " + time(time), Friends.text(message, false), Friends.pictures(message), message.getReactions(),
                    message.getId() == read ? "Read" : message.getId() == sent ? "Sent" : "");
        }
        for (Friends.Pending message : chat.pending) bubble(0, true, "", message.text(), List.of(), new ChatMessageReactionEntry[0], message.status());
        if (chat.typing()) bubble(0, false, "", "......", List.of(), new ChatMessageReactionEntry[0], ""); // drawn as dots that jump
        // At the bottom, a new message pushes the others up instead of just being there
        if (chat == shownChat && scroll == 0 && !bubbles.isEmpty() && bubbles.getFirst().id() == first) shownScroll += Math.clamp(content - before, -listHeight(), listHeight());
        shownChat = chat;
        scroll = Math.clamp(scroll, 0, maxScroll());
        if (scroll == maxScroll()) friends.older(chat);
    }

    private void bubble(long id, boolean mine, String heading, String text, List<ChatAttachmentEntry> files, ChatMessageReactionEntry[] reactions, String note) {
        int room = (w - 28) * 3 / 4;
        List<String> lines = text.isEmpty() && !files.isEmpty() ? List.of() : Look.wrap(text, room - 12);
        int width = lines.stream().mapToInt(font::width).max().orElse(0) + 11;
        int height = lines.size() * LINE + (lines.isEmpty() ? 3 : 7);
        List<Shown> pictures = new ArrayList<>();
        for (ChatAttachmentEntry file : files) {
            boolean known = file.getWidth() > 0 && file.getHeight() > 0;
            float fileWidth = known ? file.getWidth() : PICTURE_WIDTH, fileHeight = known ? file.getHeight() : PICTURE_HEIGHT;
            float scale = Math.min(Math.min(PICTURE_WIDTH, room - 6) / fileWidth, PICTURE_HEIGHT / fileHeight);
            Shown shown = new Shown(file, Math.max(16, Math.round(fileWidth * scale)), Math.max(16, Math.round(fileHeight * scale)));
            pictures.add(shown);
            width = Math.max(width, shown.width() + 6);
            height += shown.height() + 3;
        }
        content += heading.isEmpty() ? 2 : content == 0 ? 11 : 16;
        bubbles.add(new Bubble(id, mine, heading, lines, pictures, reactions, content, width, height, note));
        content += height + (note.isEmpty() ? 0 : LINE + 1) + (reactions.length == 0 ? 0 : CHIP + 1);
    }

    private int maxScroll() {
        return Math.max(0, content + 4 - listHeight());
    }

    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float delta) {
        // Here and not in tick(), because many frames are drawn between two ticks, and none may show what is gone
        searching = search.isFocused();
        if (seen != friends.version) rebuildWidgets();
        long now = System.nanoTime();
        ease = 1 - Math.exp((frame - now) / 45e6);
        frame = now;
        super.renderBackground(g, mouseX, mouseY, delta);
        Look.window(g, left, top, w, h, side, hero, titleEnd);

        int x = left - side + 5, iw = side - 11;
        g.drawString(font, TabIcon.TALKING, x + 5, top + 12, Look.TEXT, false);
        Look.strong(g, side < 128 ? "FRIENDS" : "LABYLINK", x + 25, top + 12);
        g.fill(x, top + 30, x + iw, top + 31, Look.BORDER);
        Look.card(g, x, top + 35, iw, 16, 4, search.isFocused() ? Look.SKY : Look.BORDER, Look.FIELD);
        Look.round(g, x + 5, top + 39, 6, 6, 1, Look.MUTED);
        g.fill(x + 6, top + 40, x + 10, top + 44, Look.FIELD);
        g.fill(x + 10, top + 44, x + 12, top + 46, Look.MUTED);
        if (search.getValue().isEmpty()) {
            if (!search.isFocused()) g.drawString(font, "Search...", x + 17, top + 39, Look.DIM);
        } else if (found().isEmpty()) {
            g.drawCenteredString(font, "None found", x + iw / 2, top + 62, Look.MUTED);
        }
        String online = friends.isAuthenticated() ? friends.list().stream().filter(Friends.Friend::online).count() + " online" : "Not connected";
        int onlineX = x + (iw - font.width(online) - 9) / 2;
        Look.round(g, onlineX, top + h - 17, 5, 5, 2, friends.isAuthenticated() ? Look.GREEN : Look.RED);
        g.drawString(font, online, onlineX + 9, top + h - 19, Look.MUTED);

        String small = !friends.isAuthenticated() ? friends.status() : chat == null ? "LabyMod" : chat.typing() ? "typing..." : where(chat);
        int titleX = left + 12, middle = top + (hero - Look.GROUND) / 2;
        if (chat != null) {
            Look.card(g, titleX, middle - 11, 22, 22, 4, Look.OUTLINE, Look.FIELD);
            Look.face(g, chat.id, titleX + 3, middle - 8, 16);
            titleX += 30;
        }
        titleEnd = Look.title(g, small, chat == null ? "YOUR FRIENDS" : chat.entry.getName(), titleX, middle, left + w - 37 - (chat == null ? 0 : 40) - titleX, chat != null);
        if (chat != null) {
            boolean covered = covered();
            figure(chat).draw(g, Look.skin(chat.id), left + w - 74, top + 2, 40, hero - 6, covered ? left : mouseX, covered ? top + h : mouseY, chat.typing());
        }

        hits.clear();
        if (chat == null || bubbles.isEmpty()) {
            String help = !friends.isAuthenticated() ? friends.status() : chat != null ? chat.conversation == 0 ? "Write the first message to " + chat.entry.getName() : ""
                    : friends.list().isEmpty() ? "You have no friends yet. Add them in LabyMod." : "Choose a friend to read and write.";
            boolean portraits = chat == null && children().stream().anyMatch(Portrait.class::isInstance);
            int y = portraits ? listTop() + (listHeight() - Math.min(136, listHeight() - 26)) / 2 - 8 : listTop() + listHeight() / 2 - 5;
            for (String line : Look.wrap(help, w - 40)) {
                g.drawCenteredString(font, line, left + w / 2, y, Look.MUTED);
                y += LINE + 1;
            }
        } else {
            conversation(g, mouseX, mouseY);
        }
        if (chat != null) {
            int send = font.width("Send") + 18;
            Look.card(g, left + 35, top + h - 27, w - 51 - send, 19, 4, input.isFocused() ? Look.SKY : Look.BORDER, Look.FIELD);
            if (input.getValue().isEmpty()) g.drawString(font, Look.clip("Message " + chat.entry.getName(), w - 79 - send), left + 50, top + h - 21, Look.DIM);
        }
    }

    private void conversation(GuiGraphics g, int mouseX, int mouseY) {
        shownScroll += (scroll - shownScroll) * ease;
        if (Math.abs(scroll - shownScroll) < 0.5) shownScroll = scroll;
        int listTop = listTop(), view = listHeight(), max = maxScroll();
        int from = listTop + view - content - 4 + (int) Math.round(shownScroll);
        boolean mouse = !covered() && mouseX >= left && mouseX < left + w && mouseY >= listTop && mouseY < listTop + view;
        Hit picker = null;
        long under = 0;
        boolean onChoices = false;
        g.enableScissor(left, listTop, left + w, listTop + view);
        for (Bubble bubble : bubbles) {
            int y = from + bubble.y(), x = bubble.mine() ? left + w - 16 - bubble.width() : left + 12;
            if (y - 12 > listTop + view || y + bubble.height() + CHIP + LINE + 2 < listTop) continue;
            if (!bubble.heading().isEmpty()) g.drawString(font, bubble.heading(), bubble.mine() ? left + w - 16 - font.width(bubble.heading()) : x, y - 11, Look.MUTED);
            boolean failed = bubble.id() == 0 && !bubble.note().isEmpty() && !bubble.note().equals(Friends.SENDING);
            if (bubble.mine()) Look.card(g, x, y, bubble.width(), bubble.height(), 4, failed ? 0xFF6B2B34 : 0xFF1F5B4C, failed ? 0xFF2A1218 : 0xFF10261F);
            else Look.card(g, x, y, bubble.width(), bubble.height(), 4, Look.BORDER, Look.ROW);
            boolean typing = bubble.id() == 0 && !bubble.mine();
            for (int i = 0; typing && i < 3; i++) Look.round(g, x + 6 + i * 5, y + 7 - (int) Math.round(2.4 * Math.max(0, Math.sin(System.currentTimeMillis() % 100_000 / 150.0 - i * 0.9))), 3, 3, 1, Look.MUTED);
            for (int i = 0; !typing && i < bubble.lines().size(); i++) g.drawString(font, bubble.lines().get(i), x + 6, y + 4 + i * LINE, Look.TEXT);
            int pictureY = y + (bubble.lines().isEmpty() ? 3 : bubble.lines().size() * LINE + 7);
            for (Shown shown : bubble.pictures()) {
                picture(g, shown.file(), x + 3, pictureY, shown.width(), shown.height());
                hits.add(new Hit(x + 3, pictureY, shown.width(), shown.height(), () -> large = shown.file()));
                pictureY += shown.height() + 3;
            }
            chips(g, bubble, x, y + bubble.height() + 1);
            if (!bubble.note().isEmpty()) g.drawString(font, bubble.note(), left + w - 16 - font.width(bubble.note()), y + bubble.height() + (bubble.reactions().length == 0 ? 1 : CHIP + 2), failed ? Look.RED : bubble.note().equals("Read") ? Look.SKY : Look.MUTED);
            if (bubble.id() == 0) continue;
            Hit choices = new Hit(bubble.mine() ? x + bubble.width() - PICKER_WIDTH : x, Math.max(listTop, y - 11), PICKER_WIDTH, PICKER_HEIGHT, null);
            onChoices |= bubble.id() == hovered && choices.at(mouseX, mouseY); // they cover a little of the message above
            if (mouseX >= x && mouseX < x + bubble.width() && mouseY >= y && mouseY < y + bubble.height()) under = bubble.id();
            if (bubble.id() == hovered) picker = choices;
        }
        if (onChoices) under = hovered;
        if (!mouse || under != hovered) picker = null;
        hovered = mouse ? under : 0;
        if (picker != null && friends.isAuthenticated()) picker(g, picker, mouseX, mouseY);
        g.disableScissor();
        if (max == 0) return;
        if (shownScroll < max) g.fillGradient(left, listTop, left + w - 12, listTop + 10, Look.PANEL, Look.PANEL & 0xFFFFFF);
        int knob = Math.max(18, view * view / (view + max));
        Look.round(g, left + w - 9, listTop + (int) Math.round((view - knob) * (1 - Math.clamp(shownScroll / max, 0, 1))), 3, knob, 1, Look.DIM);
    }

    private void picture(GuiGraphics g, ChatAttachmentEntry file, int x, int y, int width, int height) {
        boolean expired = file.getUrl() == null || file.getUrl().isBlank() || file.getUrlExpiresAt() > 0 && file.getUrlExpiresAt() < System.currentTimeMillis();
        Pictures.Picture picture = expired ? null : Pictures.get(file.getUrl());
        if (expired || Pictures.failed(picture)) friends.renew(file.getId());
        picture(g, picture, x, y, width, height);
    }

    private void picture(GuiGraphics g, Pictures.Picture picture, int x, int y, int width, int height) {
        boolean failed = Pictures.failed(picture);
        if (picture != null && !failed) {
            picture.draw(g, x, y, width, height);
            return;
        }
        g.fill(x, y, x + width, y + height, Look.FIELD);
        g.drawCenteredString(font, Look.clip(failed ? "Cannot be shown" : "Loading...", width), x + width / 2, y + height / 2 - 4, Look.MUTED);
    }

    /** The reactions below a message. A click adds yours to it, or takes it away. */
    private void chips(GuiGraphics g, Bubble bubble, int x, int y) {
        int[] widths = Stream.of(bubble.reactions()).mapToInt(reaction -> emojiWidth(reaction.getEmoji()) + font.width(count(reaction)) + 11).toArray();
        int at = bubble.mine() ? Math.max(left + 12, x + bubble.width() - IntStream.of(widths).sum() - (widths.length - 1) * 2) : x;
        for (int i = 0; i < widths.length; i++) {
            ChatMessageReactionEntry reaction = bubble.reactions()[i];
            boolean mine = Friends.mine(chat, reaction);
            Look.card(g, at, y, widths[i], CHIP, 3, mine ? Look.SKY : Look.BORDER, mine ? 0xFF16264A : Look.ROW);
            emoji(g, reaction.getEmoji(), at + 4, y + 2);
            g.drawString(font, count(reaction), at + 7 + emojiWidth(reaction.getEmoji()), y + 3, mine ? Look.TEXT : Look.MUTED);
            hits.add(new Hit(at, y, widths[i], CHIP, () -> friends.react(chat, bubble.id(), reaction.getEmoji())));
            at += widths[i] + 2;
        }
    }

    private void picker(GuiGraphics g, Hit area, int mouseX, int mouseY) {
        long message = hovered;
        Look.card(g, area.x(), area.y(), PICKER_WIDTH, PICKER_HEIGHT, 4, Look.OUTLINE, Look.GREY);
        for (int i = 0; i < REACTIONS.size(); i++) {
            String emoji = REACTIONS.get(i);
            Hit choice = new Hit(area.x() + 2 + i * CHIP, area.y() + 1, CHIP, CHIP, () -> friends.react(chat, message, emoji));
            if (choice.at(mouseX, mouseY)) Look.round(g, choice.x(), choice.y(), CHIP, CHIP, 3, Look.STRIP);
            emoji(g, emoji, choice.x() + 2, choice.y() + 2);
            hits.add(i, choice);
        }
    }

    /** Seven dots wide. */
    private static void pin(GuiGraphics g, int x, int y, int color) {
        g.fill(x + 1, y, x + 6, y + 1, color);
        g.fill(x + 2, y + 1, x + 5, y + 3, color);
        g.fill(x + 1, y + 3, x + 6, y + 4, color);
        g.fill(x, y + 4, x + 7, y + 5, color);
        g.fill(x + 3, y + 5, x + 4, y + 8, color);
    }

    private static String count(ChatMessageReactionEntry reaction) {
        return String.valueOf(reaction.getUsers() == null ? 1 : reaction.getUsers().length);
    }

    /** Without the mark that asks for a colored version, which the font shows as a box. */
    private static String plain(String emoji) {
        return emoji.replace("\uFE0F", "");
    }

    private static int icon(String emoji) {
        return REACTIONS.stream().map(FriendsScreen::plain).toList().indexOf(plain(emoji));
    }

    private int emojiWidth(String emoji) {
        return icon(emoji) >= 0 ? 9 : font.width(plain(emoji));
    }

    private void emoji(GuiGraphics g, String emoji, int x, int y) {
        int icon = icon(emoji);
        if (icon >= 0) g.blit(RenderPipelines.GUI_TEXTURED, REACTION_ICONS, x, y, icon * 9, 0, 9, 9, REACTIONS.size() * 9, 9);
        else g.drawString(font, plain(emoji), x, y + 1, Look.TEXT);
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float delta) {
        // Nothing below a picture is under the mouse, or its help would be shown on top
        super.render(g, covered() ? -1 : mouseX, covered() ? -1 : mouseY, delta);
        if (!covered()) return;
        g.nextStratum();
        g.fill(0, 0, width, height, 0xE604060B);
        if (draft == null) {
            picture(g, large, 16, 16, width - 32, height - 32);
            return;
        }
        picture(g, Pictures.get(draft), 16, 36, width - 32, height - 72);
        g.drawCenteredString(font, "Send to " + draftTo.entry.getName() + "?", width / 2, 16, Look.TEXT);
        g.drawCenteredString(font, "Enter: send     Esc: cancel", width / 2, height - 24, Look.MUTED);
    }

    /** Whether a picture fills the screen. */
    private boolean covered() {
        return large != null || draft != null;
    }

    /** Shows the copied picture before it is sent, because you cannot see what is copied. */
    private void paste() {
        if (choosing) return;
        choosing = true;
        Friends.Friend friend = chat;
        Minecraft mc = Minecraft.getInstance();
        Thread.ofPlatform().daemon().name("LabyLink clipboard").start(() -> {
            try {
                Pictures.Upload picture = Clipboard.picture();
                if (picture != null) mc.execute(() -> draft(friend, picture));
            } catch (IllegalArgumentException e) { // shown in the chat like other files that cannot be sent
                mc.execute(() -> send(friend, () -> {
                    throw e;
                }));
            } catch (Exception | LinkageError e) {
                LabyVoice.LOG.warn("Could not paste a picture: {}", e.toString());
            } finally {
                choosing = false;
            }
        });
    }

    private void draft(Friends.Friend friend, Pictures.Upload picture) {
        if (Minecraft.getInstance().screen != this || friend.entry == null) return;
        large = null;
        draft = picture;
        draftTo = friend;
    }

    /** Opens the file window, which waits for the player, so not on the game thread. */
    private void choose() {
        if (choosing) return;
        choosing = true;
        Friends.Friend friend = chat;
        String folder = new File(Minecraft.getInstance().gameDirectory, "screenshots").getAbsolutePath() + File.separator;
        Thread.ofPlatform().daemon().name("LabyLink file window").start(() -> {
            try (MemoryStack stack = MemoryStack.stackPush()) {
                PointerBuffer types = stack.mallocPointer(5);
                for (String type : new String[]{"*.png", "*.jpg", "*.jpeg", "*.gif", "*.bmp"}) types.put(stack.UTF8(type));
                String file = TinyFileDialogs.tinyfd_openFileDialog("Send a picture or a GIF", folder, types.flip(), "Pictures", false);
                if (file != null) Minecraft.getInstance().execute(() -> picture(friend, Path.of(file)));
            } finally {
                choosing = false;
            }
        });
    }

    private void picture(Friends.Friend friend, Path file) {
        send(friend, () -> Pictures.prepare(file));
    }

    private void send(Friends.Friend friend, Callable<Pictures.Upload> picture) {
        if (!friends.isAuthenticated()) return;
        friends.sendPicture(friend, picture);
        scroll = 0;
    }

    @Override
    public void onFilesDrop(List<Path> files) {
        if (chat != null) files.forEach(file -> picture(chat, file));
    }

    /** Where the friend plays, or an empty text. */
    private static String server(Friends.Friend friend) {
        String server = friend.entry.getServerPresence().getHostname();
        return !friend.online() || server == null ? "" : server.strip();
    }

    /** What the friend does now, or when they were last online if LabyMod tells it. */
    private static String where(Friends.Friend friend) {
        if (!friend.online() && friend.entry.getLastOnline() > 0) return "Last online " + ago(friend.entry.getLastOnline(), System.currentTimeMillis());
        String server = server(friend);
        return status(friend) + (server.isEmpty() ? "" : " on " + server);
    }

    private static String status(Friends.Friend friend) {
        return !friend.online() ? "Offline" : switch (friend.entry.getStatus()) {
            case BUSY -> "Busy";
            case AWAY -> "Away";
            default -> "Online";
        };
    }

    /** What the friend is online with. Mods like this one count as the client. */
    private static String device(Friends.Friend friend) {
        return status(friend) + (!friend.online() || friend.entry.getDeviceType() == null ? "" : switch (friend.entry.getDeviceType()) {
            case CLIENT -> " in the client";
            case LAUNCHER -> " in the launcher";
            case APP -> " in the app";
            case WEB -> " on the web";
            case UNKNOWN -> "";
        });
    }

    private static int color(Friends.Friend friend) {
        return !friend.online() ? Look.DIM : switch (friend.entry.getStatus()) {
            case BUSY -> Look.RED;
            case AWAY -> Look.GOLD;
            default -> Look.GREEN;
        };
    }

    private static String ago(long then, long now) {
        long minutes = Math.max(0, now - then) / 60_000;
        if (minutes < 1) return "just now";
        if (minutes < 60) return count(minutes, "minute");
        if (minutes < 24 * 60) return count(minutes / 60, "hour");
        if (minutes < 7 * 24 * 60) return count(minutes / 60 / 24, "day");
        return Instant.ofEpochMilli(then).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH));
    }

    private static String count(long number, String unit) {
        return number + " " + unit + (number == 1 ? "" : "s") + " ago";
    }

    private static String time(long millis) {
        var time = Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault());
        return time.format(DateTimeFormatter.ofPattern(time.toLocalDate().equals(LocalDate.now()) ? "HH:mm" : "d MMM HH:mm", Locale.ENGLISH));
    }

    // The clicked widget takes the focus after these, so the widgets are not replaced until the next frame

    private void open(Friends.Friend friend) {
        if (friend == chat) return;
        friends.typing(null);
        chat = friends.open = friend;
        input = null;
        scroll = shownScroll = 0;
        seen = -1;
    }

    private void send() {
        String text = input.getValue().strip();
        if (text.isEmpty() || !friends.isAuthenticated()) return;
        friends.send(chat, text);
        Look.sound(SoundEvents.BUBBLE_POP, 1.5f, 0.4f);
        input.setValue("");
        scroll = 0;
        seen = -1;
    }

    @Override
    protected void setInitialFocus() {
        if (searching) setInitialFocus(search);
        else if (input != null) setInitialFocus(input);
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (draft != null) return true;
        if (large != null) {
            large = null;
            return true;
        }
        boolean list = event.y() >= listTop() && event.y() < listTop() + listHeight();
        Hit hit = !list || event.button() != 0 ? null : hits.stream().filter(at -> at.at(event.x(), event.y())).findFirst().orElse(null);
        if (event.button() == 1 && getChildAt(event.x(), event.y()).orElse(null) instanceof Row row) {
            friends.pin(row.friend);
            return true;
        }
        if (hit == null) return super.mouseClicked(event, doubleClick);
        hit.action().run();
        return true;
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        if (draft != null) {
            Pictures.Upload picture = draft;
            if (event.isConfirmation()) send(draftTo, () -> picture);
            if (event.isConfirmation() || event.isEscape()) draft = null;
            return true;
        }
        if (large != null) {
            large = null;
            return true;
        }
        if (search.isFocused() && event.isConfirmation()) {
            List<Friends.Friend> found = found();
            if (!search.getValue().isBlank() && !found.isEmpty()) {
                search.setValue("");
                search.setFocused(false); // on to the message
                setFocused(null);
                open(found.getFirst());
            }
            return true;
        }
        if (search.isFocused() && event.isEscape() && !search.getValue().isEmpty()) {
            search.setValue("");
            return true;
        }
        if (input != null && input.isFocused() && event.isConfirmation()) {
            send();
            return true;
        }
        // With copied text, the text is pasted as always
        if (chat != null && !search.isFocused() && event.isPaste() && friends.isAuthenticated() && Minecraft.getInstance().keyboardHandler.getClipboard().isEmpty()) {
            paste();
            return true;
        }
        return super.keyPressed(event);
    }

    @Override
    public boolean charTyped(CharacterEvent event) {
        return covered() || super.charTyped(event);
    }

    @Override
    public boolean mouseScrolled(double x, double y, double horizontal, double vertical) {
        if (x < left) {
            firstFriend -= (int) Math.signum(vertical);
            seen = -1;
        } else if (chat != null) {
            scroll = Math.clamp(scroll + vertical * 27, 0, maxScroll());
            if (scroll == maxScroll()) friends.older(chat);
        }
        return true;
    }

    @Override
    public void removed() {
        friends.typing(null);
        friends.view(null);
        Pictures.clear();
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    private final class Row extends Look.Clickable {
        private final Friends.Friend friend;

        Row(Friends.Friend friend, int x, int y) {
            super(x, y, side - 11, ROW - 2, friend.entry.getName() + ", " + device(friend) + (server(friend).isEmpty() ? "" : ", " + server(friend)) + (friend.unread > 0 ? ", " + friend.unread + " unread" : ""), () -> open(friend));
            this.friend = friend;
        }

        /** Shaped like what the friend is online with, in the color of the status. */
        private void deviceIcon(GuiGraphics g, int x, int y) {
            String dots = !friend.online() || friend.entry.getDeviceType() == null ? "" : switch (friend.entry.getDeviceType()) {
                case CLIENT -> "...#....#####.#.###.###.#.#####.###.##.##....#..."; // a block
                case LAUNCHER -> ".#......###....#####..######.#####..###....#....."; // play
                case APP -> ".#####..#...#..#...#..#...#..#...#..#####..##.##."; // a phone
                case WEB -> "..###...#.#.#.#..#..#########..#..#.#.#.#...###.."; // a globe
                case UNKNOWN -> "";
            };
            if (dots.isEmpty()) Look.round(g, x + 1, y + 1, 5, 5, 2, color(friend));
            for (int i = 0; i < dots.length(); i++) if (dots.charAt(i) == '#') g.fill(x + i % 7, y + i / 7, x + i % 7 + 1, y + i / 7 + 1, color(friend));
        }

        private int badge() {
            return friend.unread > 0 ? font.width(friend.unread > 99 ? "99+" : String.valueOf(friend.unread)) + 10 : 0;
        }

        /** The pin, which is only there for pinned friends and under the mouse. */
        private boolean onPin(double mouseX) {
            int right = getX() + width - 5 - badge();
            return mouseX >= right - 10 && mouseX < right + 3;
        }

        @Override
        public void onClick(MouseButtonEvent event, boolean doubleClick) {
            if (onPin(event.x())) friends.pin(friend);
            else super.onClick(event, doubleClick);
        }

        @Override
        protected void renderWidget(GuiGraphics g, int mouseX, int mouseY, float delta) {
            double shown = rows.getOrDefault(friend.id, (double) getY());
            shown = Math.abs(getY() - shown) < 0.5 ? getY() : shown + (getY() - shown) * ease;
            rows.put(friend.id, shown);
            g.pose().pushMatrix();
            g.pose().translate(0, (float) (shown - getY()));
            boolean here = friend == chat, bright = here || isHoveredOrFocused() || friend.unread > 0;
            if (here) Look.strip(g, getX(), getY(), width, height);
            else if (isHoveredOrFocused()) Look.round(g, getX(), getY(), width, height, 4, Look.GREY);
            Look.face(g, friend.id, getX() + 5, getY() + 4, 14);
            Look.round(g, getX() + 13, getY() + 11, 9, 9, 2, here ? Look.STRIP : isHoveredOrFocused() ? Look.GREY : Look.SIDE);
            deviceIcon(g, getX() + 14, getY() + 12);
            // The whole head, because the dot alone is hard to hit
            if (!covered() && new Hit(getX() + 5, getY() + 4, 16, 16, null).at(mouseX, mouseY)) g.setTooltipForNextFrame(font, Component.literal(device(friend)), mouseX, mouseY);
            int right = getX() + width - 5;
            if (friend.unread > 0) {
                String count = friend.unread > 99 ? "99+" : String.valueOf(friend.unread);
                right -= font.width(count) + 7;
                Look.card(g, right, getY() + 5, font.width(count) + 7, 12, 3, 0xFF1F5B4C, 0xFF10261F);
                g.drawString(font, count, right + 4, getY() + 7, Look.GREEN, false);
                right -= 3;
            }
            boolean pinned = Talkers.pinned.contains(friend.id);
            if (pinned || isHovered()) {
                boolean over = isHovered() && !covered() && onPin(mouseX);
                pin(g, right - 7, getY() + 7, pinned ? Look.GOLD : over ? Look.TEXT : Look.MUTED);
                if (over) g.setTooltipForNextFrame(font, Component.literal(pinned ? "Unpin" : "Pin to the top"), mouseX, mouseY);
                right -= 10;
            }
            String server = friend.typing() ? "typing..." : server(friend);
            g.drawString(font, Look.clip(friend.entry.getName(), right - getX() - 26), getX() + 26, getY() + (server.isEmpty() ? 7 : 2), bright || !server.isEmpty() ? Look.TEXT : Look.MUTED);
            if (!server.isEmpty()) g.drawString(font, Look.clip(server, right - getX() - 26), getX() + 26, getY() + 12, here ? 0xFFE4EEFF : friend.typing() ? Look.GREEN : Look.MUTED);
            g.pose().popMatrix();
        }
    }

    /** A friend standing in the landscape. Waves when the mouse comes near. */
    private final class Portrait extends Look.Clickable {
        private final Friends.Friend friend;

        Portrait(Friends.Friend friend, int x, int y, int h) {
            super(x, y, 76, h, friend.entry.getName() + ", " + device(friend), () -> open(friend));
            this.friend = friend;
        }

        @Override
        protected void renderWidget(GuiGraphics g, int mouseX, int mouseY, float delta) {
            boolean over = isHoveredOrFocused();
            int x = getX(), y = getY() - (over ? 2 : 0), ground = height - 28;
            Look.round(g, x - 1, getY() + 3, width + 2, height, 5, 0x50000000);
            Look.card(g, x, y, width, height, 4, over ? Look.SKY : Look.BORDER, over ? Look.GREY : Look.ROW);
            Look.landscape(g, x + 2, y + 2, width - 4, ground, x + width, (int) (friend.id.getLeastSignificantBits() & 0xFF));
            figure(friend).draw(g, Look.skin(friend.id), x + 6, y + 8, width - 12, ground - 10, mouseX, mouseY, over);
            String name = Look.clip(friend.entry.getName(), width - 10), status = Look.clip(server(friend).isEmpty() ? status(friend) : server(friend), width - 10);
            g.drawCenteredString(font, name, x + width / 2, y + height - 21, Look.TEXT);
            g.drawCenteredString(font, status, x + width / 2, y + height - 11, color(friend));
        }
    }
}
