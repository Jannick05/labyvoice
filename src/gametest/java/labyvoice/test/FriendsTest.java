package labyvoice.test;

import com.mojang.blaze3d.platform.InputConstants;
import labyvoice.Friends;
import labyvoice.FriendsScreen;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.laby.labyconnect.protocol.packet.server.connection.authentication.PacketServerAuthenticateResult;
import net.laby.labyconnect.protocol.packet.server.friends.model.FriendEntry;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.toasts.Toast;
import net.minecraft.client.gui.components.toasts.ToastManager;
import net.minecraft.client.gui.render.state.GuiRenderState;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.input.MouseButtonInfo;

import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageTypeSpecifier;
import javax.imageio.ImageWriter;
import javax.imageio.metadata.IIOMetadata;
import javax.imageio.metadata.IIOMetadataNode;
import javax.imageio.stream.ImageOutputStream;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.stream.Stream;
import java.util.concurrent.CompletableFuture;

/** The friend list against a made-up server, called by ScreensTest. */
public final class FriendsTest {
    /** Logs in to a made-up friend server, gets a message, reads and answers it, and survives refusals and lost connections. */
    public static void run(ClientGameTestContext context) {
        FakeLaby server;
        Class<?> setup;
        try {
            server = new FakeLaby();
            setup = Class.forName("labyvoice.FriendsSetup");
            jars(setup);
            Class<?> login = Class.forName("labyvoice.Voice$Login");
            Object join = Proxy.newProxyInstance(login.getClassLoader(), new Class[]{login}, (proxy, method, args) -> {
                server.joined = (String) args[0];
                return null;
            });
            Method start = setup.getDeclaredMethod("start", String.class, int.class, login);
            start.setAccessible(true);
            context.runOnClient(mc -> {
                try {
                    start.invoke(null, "localhost", server.port, join);
                } catch (ReflectiveOperationException e) {
                    throw new AssertionError(e);
                }
            });
        } catch (Exception e) {
            throw new AssertionError(e);
        }
        Friends friends = (Friends) field(setup, null, "friends", null);
        context.waitFor(mc -> friends.list().size() == 35 && friends.list().getFirst().id.equals(FakeLaby.BO));
        context.waitTicks(10);
        String all = String.join(", ", server.log);
        if (!all.startsWith("handshake ") || !all.contains("_labyvoice-") || !all.endsWith("options true ONLINE, login true, subscribe friends, subscribe conversations, subscribe chats")) throw new AssertionError(all);
        Friends.Friend bo = context.computeOnClient(mc -> friends.list().getFirst());

        server.write(FakeLaby.BO_CHAT, FakeLaby.BO, "Hi, are you there?\nI found something", 2);
        server.write(FakeLaby.GROUP_CHAT, FakeLaby.BO, "In a group", 1);
        context.waitFor(mc -> bo.unread > 0);
        context.waitTicks(20);
        if (bo.unread != 1) throw new AssertionError("unread: " + bo.unread);
        covered(context);

        context.getInput().pressKey(InputConstants.KEY_U);
        context.waitForScreen(FriendsScreen.class);
        context.waitTicks(20); // the message in the corner slides away
        context.takeScreenshot("friends");
        double gui = context.computeOnClient(mc -> (double) mc.getWindow().getGuiScale());
        double[] head = context.computeOnClient(mc -> new double[]{widget(mc.screen, "Bo, Online in the client, example.net, 1 unread").getX() + 12, widget(mc.screen, "Eva, Away in the app").getY() + 10});
        context.getInput().setCursorPos(head[0] * gui, head[1] * gui);
        context.waitTicks(3);
        context.takeScreenshot("friend-status");

        double[] figure = context.computeOnClient(mc -> mc.screen.children().stream().filter(child -> child.getClass().getSimpleName().equals("Portrait")).map(child -> (AbstractWidget) child)
                .skip(1).findFirst().map(widget -> new double[]{widget.getX() + 40, widget.getY() + 40}).orElseThrow());
        context.getInput().setCursorPos(figure[0] * gui, figure[1] * gui);
        context.waitTicks(5);
        context.takeScreenshot("friend-figures");

        // A frame can be drawn right after the click, or right after a friend is gone, without a tick between
        context.runOnClient(mc -> {
            AbstractWidget row = widget(mc.screen, "Bo");
            mc.screen.mouseClicked(new MouseButtonEvent(row.getX() + 5, row.getY() + 5, new MouseButtonInfo(0, 0)), false);
            frame(mc);
            FriendEntry entry = bo.entry;
            bo.entry = null;
            changed(friends);
            frame(mc);
            bo.entry = entry;
            changed(friends);
            frame(mc);
        });
        click(context, "Bo");
        context.waitFor(mc -> bo.messages.size() == 51);
        context.waitTicks(3);
        if (bo.unread != 0 || !server.log.contains("read 1000")) throw new AssertionError("not read: " + server.log);
        for (String text : new String[]{"Hello Bo", "refuse", "slow"}) {
            long before = server.log.stream().filter("typing 7 false"::equals).count();
            context.getInput().typeChars(text);
            context.getInput().pressKey(InputConstants.KEY_RETURN);
            context.waitFor(mc -> server.log.stream().filter("typing 7 false"::equals).count() == before + 1);
            if (server.log.stream().filter("typing 7 true"::equals).count() != before + 1) throw new AssertionError(server.log);
            context.waitFor(mc -> server.log.contains("sent 7 null " + text));
        }
        // The history has your message 99, and "Hello Bo" came after it
        if (!notes(context).equals(List.of("Sent"))) throw new AssertionError(notes(context));
        server.read(99);
        context.waitFor(mc -> notes(mc).equals(List.of("Read", "Sent")));
        context.waitTicks(5);
        context.takeScreenshot("friend-read");
        server.read(bo.messages.lastKey());
        context.waitFor(mc -> notes(mc).equals(List.of("Read")));

        // Opens on the same chat again, and the name at the top leads back to the figures
        context.getInput().pressKey(InputConstants.KEY_ESCAPE);
        context.waitForScreen(null);
        context.getInput().pressKey(InputConstants.KEY_U);
        context.waitForScreen(FriendsScreen.class);
        context.waitTicks(3);
        if (field(FriendsScreen.class, context.computeOnClient(mc -> mc.screen), "chat", null) != bo) throw new AssertionError("not on the same chat");
        click(context, "Show the front page");
        context.waitTicks(3);
        if (context.computeOnClient(mc -> mc.screen.children().stream().noneMatch(child -> child.getClass().getSimpleName().equals("Portrait")))) throw new AssertionError("no front page");
        click(context, "Bo");
        context.waitTicks(3);

        server.typing(true);
        context.waitFor(mc -> bo.typing());
        context.waitTicks(10);
        context.takeScreenshot("friend-chat");
        server.typing(false);
        context.waitFor(mc -> !bo.typing());
        sky(context);
        List<String> waiting = bo.pending.stream().map(message -> message.text() + " " + message.status()).toList();
        if (bo.messages.size() != 52 || !waiting.equals(List.of("refuse not sent: too many at once", "slow sending..."))) throw new AssertionError(bo.messages.size() + " " + waiting);

        // Scrolling to the top loads the rest, once
        double scale = context.computeOnClient(mc -> (double) mc.getWindow().getGuiScale());
        context.getInput().setCursorPos(300 * scale, 130 * scale);
        for (int i = 0; i < 60; i++) {
            context.getInput().scroll(1);
            context.waitTick();
        }
        context.takeScreenshot("friend-history");
        if (bo.messages.size() != 102 || bo.messages.firstKey() != 1 || server.log.stream().filter(line -> line.startsWith("history")).count() != 2) throw new AssertionError(bo.messages.size() + " " + server.log);

        try {
            media(context, server, bo);
            order(context, friends, server);
        } catch (Exception e) {
            throw new AssertionError(e);
        }

        // When a friend was last online, or only that they are offline if LabyMod does not tell it
        Friends.Friend kim = friends.list().stream().filter(friend -> friend.entry.getName().equals("Kim")).findFirst().orElseThrow();
        Friends.Friend unknown = friends.list().stream().filter(friend -> friend.entry.getName().equals("Offline0")).findFirst().orElseThrow();
        if (!text("where", kim).equals("Last online 3 hours ago") || !text("where", unknown).equals("Offline")) throw new AssertionError(text("where", kim) + ", " + text("where", unknown));
        long now = 1_800_000_000_000L, minute = 60_000, day = 24 * 60 * minute;
        List<String> ago = Stream.of(-minute, minute - 1, minute, 59 * minute, 60 * minute, day - 1, day, 7 * day - 1).map(past -> text("ago", now - past, now)).toList();
        if (!ago.equals(List.of("just now", "just now", "1 minute ago", "59 minutes ago", "1 hour ago", "23 hours ago", "1 day ago", "6 days ago"))) throw new AssertionError(ago.toString());
        if (!text("ago", now - 9 * day, now).matches("\\d+ Jan 2027")) throw new AssertionError(text("ago", now - 9 * day, now));
        click(context, "Kim");
        context.waitTicks(3);
        context.takeScreenshot("friend-offline");

        // The first message to a friend without a chat names the friend instead
        click(context, "Eva");
        context.waitTicks(3);
        context.getInput().typeChars("First");
        click(context, "Send");
        context.waitFor(mc -> server.log.contains("sent 0 " + FakeLaby.EVA + " First"));

        server.drop();
        context.waitFor(mc -> !friends.isAuthenticated());
        context.waitTicks(3);
        context.takeScreenshot("friends-lost");
        if (bo.pending.stream().noneMatch(message -> message.status().equals("maybe not sent"))) throw new AssertionError(bo.pending.toString());
        field(Friends.class, friends, "next", 0L);
        context.waitFor(mc -> friends.isAuthenticated());
        click(context, "Bo");
        context.waitFor(mc -> bo.messages.size() == 50); // loaded again

        server.answer = PacketServerAuthenticateResult.Type.ACCOUNT_LOCKED;
        for (int i = 0; i < 2; i++) {
            server.drop();
            context.waitTicks(10);
            field(Friends.class, friends, "next", 0L);
            context.waitTicks(20);
        }
        long logins = server.log.stream().filter("login true"::equals).count();
        if (friends.isAuthenticated() || logins != 3 || !friends.status().contains("locked")) throw new AssertionError(logins + " logins, " + friends.status());
        context.setScreen(() -> null);
        System.out.println("LabyVoice friends passed");
    }

    /** The same window in the evening and at night. */
    private static void sky(ClientGameTestContext context) {
        for (String time : new String[]{"T19:00:00Z", "T23:00:00Z"}) {
            context.runOnClient(mc -> field(look(), null, "clock", Clock.fixed(Instant.parse("2026-01-01" + time), ZoneOffset.UTC)));
            context.waitTicks(2);
            context.takeScreenshot("friend-sky-" + time.substring(1, 3));
        }
        context.runOnClient(mc -> field(look(), null, "clock", Clock.fixed(Instant.parse("2026-01-01T12:00:00Z"), ZoneOffset.UTC)));
    }

    private static String text(String method, Object... values) {
        try {
            for (Method each : Class.forName("labyvoice.FriendsScreen").getDeclaredMethods()) {
                if (!each.getName().equals(method)) continue;
                each.setAccessible(true);
                return (String) each.invoke(null, values);
            }
            throw new AssertionError("no " + method);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }

    private static Class<?> look() {
        try {
            return Class.forName("labyvoice.Look");
        } catch (ClassNotFoundException e) {
            throw new AssertionError(e);
        }
    }

    /** Shows, enlarges, reacts to and sends pictures, also ones that are broken or have an old address. */
    private static void media(ClientGameTestContext context, FakeLaby server, Friends.Friend bo) throws Exception {
        BufferedImage hill = new BufferedImage(1600, 400, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = hill.createGraphics();
        g.setPaint(new java.awt.GradientPaint(0, 0, new Color(0x3B86EE), 0, 400, new Color(0xFFD23F)));
        g.fillRect(0, 0, 1600, 400);
        g.setPaint(new Color(0x1F9A62));
        g.fillOval(-200, 250, 2000, 600);
        ByteArrayOutputStream png = new ByteArrayOutputStream();
        ImageIO.write(hill, "png", png);
        server.files.put("wide.png", png.toByteArray());
        server.files.put("ball.gif", gif(160, 120, 5, false));
        server.files.put("broken.png", "not a picture".getBytes());
        for (int i = 0; i < 40; i++) context.getInput().scroll(-10);
        server.write(FakeLaby.BO, server.picture("ball.gif", 1));
        server.write(FakeLaby.BO, server.picture("wide.png", 0));
        for (int i = 0; i < 100 && loaded() != 2; i++) context.waitTick();
        if (loaded() != 2) {
            context.takeScreenshot("friend-problem");
            throw new AssertionError(pictures() + " " + server.log);
        }
        context.waitTicks(12);
        if (!server.log.contains("url ball.gif") || server.log.contains("GET /old-ball.gif")) throw new AssertionError(server.log);
        // Every frame is made from the ones before: the red corner is only in the first
        Object ball = pictures().values().stream().map(CompletableFuture::join).filter(picture -> ((int[]) get(picture, "ends")).length == 5).findFirst().orElseThrow();
        if (!Arrays.equals((int[]) get(ball, "ends"), new int[]{200, 400, 600, 800, 1000})) throw new AssertionError(Arrays.toString((int[]) get(ball, "ends")));

        double scale = context.computeOnClient(mc -> (double) mc.getWindow().getGuiScale());
        FriendsScreen screen = context.computeOnClient(mc -> (FriendsScreen) mc.screen);
        int left = (int) field(FriendsScreen.class, screen, "left", null), bottom = (int) field(FriendsScreen.class, screen, "top", null) + (int) field(FriendsScreen.class, screen, "h", null);
        server.write(FakeLaby.BO_CHAT, FakeLaby.BO, "Nice?", 1);
        context.waitTicks(15);
        long message = bo.messages.lastKey();
        // Two messages that were not sent are below it, 60 high. Hovering shows the six, and the first is the thumb. A second click takes it back
        String[] expected = {"react " + message + " 👍 true", "react " + message + " 👍 false", "react " + message + " 👍 true"};
        for (String line : expected) {
            int at = bo.messages.get(message).getReactions().length == 0 ? 0 : 14;
            context.getInput().setCursorPos((left + 20) * scale, (bottom - 32 - 4 - 60 - 7 - at) * scale);
            context.waitTicks(3);
            if (line.equals(expected[1])) context.takeScreenshot("friend-reactions");
            Object thumb = ((List<?>) field(FriendsScreen.class, screen, "hits", null)).getFirst();
            context.getInput().setCursorPos(((int) get(thumb, "x") + 5) * scale, ((int) get(thumb, "y") + 5) * scale);
            context.waitTicks(2);
            long before = server.log.stream().filter(line::equals).count();
            context.getInput().pressMouse(InputConstants.MOUSE_BUTTON_LEFT);
            context.waitFor(mc -> server.log.stream().filter(line::equals).count() == before + 1);
            context.waitTicks(3);
        }
        if (bo.messages.get(message).getReactions().length != 3) throw new AssertionError("no reactions");

        // The picture two messages up fills the screen when clicked, until the next click
        Object picture = context.computeOnClient(mc -> ((List<?>) field(FriendsScreen.class, screen, "hits", null)).stream().filter(hit -> (int) get(hit, "width") == 200).findFirst().orElseThrow());
        context.getInput().setCursorPos(((int) get(picture, "x") + 100) * scale, ((int) get(picture, "y") + 25) * scale);
        context.waitTick();
        context.getInput().pressMouse(InputConstants.MOUSE_BUTTON_LEFT);
        context.waitTicks(3);
        context.takeScreenshot("friend-picture");
        if (field(FriendsScreen.class, screen, "large", null) == null) throw new AssertionError("not large");
        context.getInput().pressKey(InputConstants.KEY_ESCAPE);
        context.waitTicks(2);
        if (field(FriendsScreen.class, screen, "large", null) != null || context.computeOnClient(mc -> mc.screen) != screen) throw new AssertionError("still large, or the chat closed too");

        // A large picture is made smaller, a GIF is sent as it is, in many parts, and anything else is refused
        Path files = Files.createTempDirectory("labyvoice");
        Path photo = files.resolve("my name.jpg"), party = files.resolve("party.gif"), notes = files.resolve("notes.png");
        BufferedImage big = new BufferedImage(5000, 4000, BufferedImage.TYPE_INT_RGB);
        big.createGraphics().drawImage(hill, 0, 0, 5000, 4000, null);
        ImageIO.write(big, "jpg", photo.toFile());
        byte[] noise = gif(400, 300, 6, true);
        if (noise.length < 200_000) throw new AssertionError("the GIF is too small to test parts: " + noise.length);
        Files.write(party, noise);
        Files.writeString(notes, "secret");
        context.runOnClient(mc -> mc.screen.onFilesDrop(List.of(photo, party, notes)));
        context.waitFor(mc -> server.log.contains("sent picture image.gif 0") && bo.pending.getLast().status().startsWith("not sent"), 600); // making the photo smaller takes long on a busy computer
        context.waitFor(mc -> loaded() == 4);
        context.waitTicks(15);
        context.takeScreenshot("friend-sent");
        if (!server.log.contains("upload image.png 1350x1080") || !server.log.contains("upload image.gif 400x300") || !Arrays.equals(noise, server.files.get("image.gif"))) throw new AssertionError(server.log);
        if (!bo.pending.getLast().status().equals("not sent: not a picture") || bo.pending.stream().filter(waiting -> waiting.text().equals("[picture]")).count() != 1) throw new AssertionError(bo.pending);

        // A broken one asks for a new address once, and then stays broken
        server.write(FakeLaby.BO, server.picture("broken.png", 0));
        context.waitFor(mc -> server.log.contains("url broken.png"));
        context.waitTicks(10);
        if (server.log.stream().filter("url broken.png"::equals).count() != 1) throw new AssertionError(server.log);
    }

    /** The latest chat first, pinned friends above all, and the switch that hides your server. */
    private static void order(ClientGameTestContext context, Friends friends, FakeLaby server) throws Exception {
        double scale = context.computeOnClient(mc -> (double) mc.getWindow().getGuiScale());
        Friends.Friend eva = context.computeOnClient(mc -> friends.list().stream().filter(friend -> friend.id.equals(FakeLaby.EVA)).findFirst().orElseThrow());
        if (!names(context, friends).equals(List.of("Bo", "Eva", "Lea", "Max", "Kim"))) throw new AssertionError(names(context, friends));
        context.runOnClient(mc -> {
            field(Friends.Friend.class, eva, "talked", System.currentTimeMillis() + 60_000);
            changed(friends);
        });
        context.waitTicks(2);
        if (!names(context, friends).equals(List.of("Eva", "Bo", "Lea", "Max", "Kim"))) throw new AssertionError(names(context, friends));
        double[] pin = context.computeOnClient(mc -> new double[]{widget(mc.screen, "Kim").getX() + widget(mc.screen, "Kim").getWidth() - 9, widget(mc.screen, "Kim").getY() + 10});
        context.getInput().setCursorPos(pin[0] * scale, pin[1] * scale);
        context.waitTicks(2);
        context.getInput().pressMouse(InputConstants.MOUSE_BUTTON_LEFT);
        context.waitTicks(3);
        context.takeScreenshot("friend-pinned");
        if (!names(context, friends).equals(List.of("Kim", "Eva", "Bo", "Lea", "Max"))) throw new AssertionError(names(context, friends));
        String id = FakeLaby.KIM.toString();
        Path file = net.fabricmc.loader.api.FabricLoader.getInstance().getConfigDir().resolve("labyvoice.properties");
        if (!Files.readString(file).contains("pinned=" + id)) throw new AssertionError(Files.readString(file));
        context.runOnClient(mc -> {
            AbstractWidget kim = widget(mc.screen, "Kim");
            mc.screen.mouseClicked(new MouseButtonEvent(kim.getX() + 40, kim.getY() + 5, new MouseButtonInfo(1, 0)), false);
        });
        context.waitTicks(2);
        if (!names(context, friends).getLast().equals("Kim") || Files.readString(file).contains(id)) throw new AssertionError("still pinned");

        Method share = Friends.class.getDeclaredMethod("share", String.class);
        share.setAccessible(true);
        context.runOnClient(mc -> {
            try {
                for (int i = 0; i < 2; i++) share.invoke(friends, "play.example.net:25570");
            } catch (ReflectiveOperationException e) {
                throw new AssertionError(e);
            }
        });
        context.waitFor(mc -> server.log.contains("server play.example.net:25570"));
        click(context, "Share server");
        context.waitFor(mc -> server.log.contains("options false ONLINE") && server.log.contains("server :0"));
        if (!Files.readString(file).contains("showServer=false") || server.log.stream().filter("server play.example.net:25570"::equals).count() != 1) throw new AssertionError(server.log);
        click(context, "Share server");
        context.waitFor(mc -> server.log.getLast().equals("options true ONLINE"));
        paste(context, server);
        search(context, friends, eva);
    }

    /** Only the friends found are listed, also while the list changes. Escape clears the text, and Enter opens the first. */
    private static void search(ClientGameTestContext context, Friends friends, Friends.Friend eva) {
        double[] place = context.computeOnClient(mc -> new double[]{widget(mc.screen, "Search").getX() + 10, widget(mc.screen, "Search").getY() + 4, mc.getWindow().getGuiScale()});
        context.getInput().setCursorPos(place[0] * place[2], place[1] * place[2]);
        context.waitTick();
        context.getInput().pressMouse(InputConstants.MOUSE_BUTTON_LEFT);
        context.waitTicks(2);
        context.getInput().typeChars("OFF");
        context.runOnClient(mc -> changed(friends));
        context.waitTicks(2);
        context.getInput().typeChars("line2");
        context.waitTicks(5);
        context.takeScreenshot("friend-search");
        if (rows(context) != 11 && rows(context) != 6) throw new AssertionError(rows(context) + " found"); // Offline2 and Offline20 to 29, as many as there is room for
        context.getInput().typeChars("x");
        context.waitTicks(2);
        context.takeScreenshot("friend-search-none");
        if (rows(context) != 0) throw new AssertionError("found something");
        context.getInput().pressKey(InputConstants.KEY_ESCAPE);
        context.waitTicks(2);
        if (rows(context) == 0 || !context.computeOnClient(mc -> mc.screen instanceof FriendsScreen)) throw new AssertionError("not cleared");
        context.getInput().typeChars("ev");
        context.waitTicks(2);
        context.getInput().pressKey(InputConstants.KEY_RETURN);
        context.waitTicks(3);
        context.getInput().typeChars("hello");
        context.waitTicks(2);
        context.runOnClient(mc -> {
            var input = (net.minecraft.client.gui.components.EditBox) field(FriendsScreen.class, mc.screen, "input", null);
            if (field(FriendsScreen.class, mc.screen, "chat", null) != eva || !input.getValue().equals("hello")) throw new AssertionError("Eva is not open and ready for a message");
            input.setValue("");
        });
        click(context, "Bo");
        context.waitTicks(3);
    }

    private static List<String> notes(ClientGameTestContext context) {
        return context.computeOnClient(FriendsTest::notes);
    }

    /** What is below your messages that have been sent. */
    private static List<String> notes(Minecraft mc) {
        return ((List<?>) field(FriendsScreen.class, mc.screen, "bubbles", null)).stream().filter(bubble -> !field(bubble.getClass(), bubble, "id", null).equals(0L))
                .map(bubble -> (String) field(bubble.getClass(), bubble, "note", null)).filter(note -> !note.isEmpty()).toList();
    }

    /** A widget that another mod draws later, in the same place as the message, must not cover it. */
    private static void covered(ClientGameTestContext context) {
        boolean[] below = {false};
        context.runOnClient(mc -> mc.getToastManager().addToast(new Toast() {
            @Override
            public Visibility getWantedVisibility() {
                return Visibility.SHOW;
            }

            @Override
            public void update(ToastManager toasts, long time) {
            }

            @Override
            public float xPos(int width, float visible) {
                return width - 150;
            }

            @Override
            public float yPos(int slot) {
                return below[0] ? 60 : 12;
            }

            @Override
            public int width() {
                return 100;
            }

            @Override
            public int height() {
                return 20;
            }

            @Override
            public void render(GuiGraphics g, Font font, long time) {
                if (mc.level == null || mc.screen != null) return;
                g.fill(0, 0, 100, 20, 0xFFFF00FF);
                g.drawString(font, "Another mod", 4, 6, 0xFFFFFF00);
            }
        }));
        for (boolean moved : new boolean[]{false, true}) {
            below[0] = moved; // to see that it is there at all
            context.waitTicks(3);
            try {
                BufferedImage shot = ImageIO.read(context.takeScreenshot(moved ? "friend-message" : "friend-message-covered").toFile());
                int pink = 0;
                for (int x = 0; x < shot.getWidth(); x++) for (int y = 0; y < shot.getHeight(); y++) if ((shot.getRGB(x, y) & 0xFFFFFF) == 0xFF00FF) pink++;
                if (pink > 0 != moved) throw new AssertionError((moved ? "not drawn: " : "covers the message: ") + pink);
            } catch (IOException e) {
                throw new AssertionError(e);
            }
        }
        context.runOnClient(mc -> mc.getToastManager().clear());
    }

    private static long rows(ClientGameTestContext context) {
        return context.computeOnClient(mc -> mc.screen.children().stream().filter(child -> child.getClass().getSimpleName().equals("Row")).count());
    }

    /** A pasted picture waits for Enter, and Escape throws it away. The clipboard itself is yours, so the test does not touch it. */
    private static void paste(ClientGameTestContext context, FakeLaby server) throws Exception {
        Class<?> type = Class.forName("labyvoice.Pictures$Upload");
        Method prepare = Class.forName("labyvoice.Pictures").getDeclaredMethod("prepare", byte[].class), draft = FriendsScreen.class.getDeclaredMethod("draft", Friends.Friend.class, type);
        prepare.setAccessible(true);
        draft.setAccessible(true);
        Object picture = prepare.invoke(null, (Object) server.files.get("wide.png"));
        long before = server.log.stream().filter(line -> line.startsWith("upload")).count();
        for (int key : new int[]{InputConstants.KEY_ESCAPE, InputConstants.KEY_RETURN}) {
            context.runOnClient(mc -> {
                try {
                    draft.invoke(mc.screen, field(FriendsScreen.class, mc.screen, "chat", null), picture);
                } catch (ReflectiveOperationException e) {
                    throw new AssertionError(e);
                }
            });
            context.waitTicks(10);
            if (key == InputConstants.KEY_RETURN) context.takeScreenshot("friend-paste");
            context.getInput().pressKey(key);
            context.waitTicks(10);
            long sent = server.log.stream().filter(line -> line.startsWith("upload")).count() - before;
            if (sent != (key == InputConstants.KEY_RETURN ? 1 : 0) || field(FriendsScreen.class, context.computeOnClient(mc -> mc.screen), "draft", null) != null) throw new AssertionError(sent + " sent");
        }
    }

    private static List<String> names(ClientGameTestContext context, Friends friends) {
        return context.computeOnClient(mc -> friends.list().stream().limit(5).map(friend -> friend.entry.getName()).toList());
    }

    /** A yellow ball that moves over blue. Only the ball is in the later frames, or noise to make the file large. */
    private static byte[] gif(int w, int h, int frames, boolean noise) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        ImageWriter writer = ImageIO.getImageWritersByFormatName("gif").next();
        try (ImageOutputStream out = ImageIO.createImageOutputStream(bytes)) {
            writer.setOutput(out);
            writer.prepareWriteSequence(null);
            Random random = new Random(1);
            for (int i = 0; i < frames; i++) {
                BufferedImage image = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
                Graphics2D g = image.createGraphics();
                if (i == 0) {
                    g.setColor(new Color(0x3474E0));
                    g.fillRect(0, 0, w, h);
                }
                if (noise) for (int x = 0; x < w; x += 2) for (int y = 0; y < h; y += 2) {
                    g.setColor(new Color(random.nextInt(4) * 80, random.nextInt(4) * 80, 200));
                    g.fillRect(x, y, 2, 2);
                }
                g.setColor(new Color(0xFFD23F));
                g.fillOval(10 + i * w / 7, h / 3, w / 5, w / 5);
                IIOMetadata metadata = writer.getDefaultImageMetadata(ImageTypeSpecifier.createFromRenderedImage(image), null);
                IIOMetadataNode root = (IIOMetadataNode) metadata.getAsTree("javax_imageio_gif_image_1.0");
                IIOMetadataNode control = (IIOMetadataNode) root.getElementsByTagName("GraphicControlExtension").item(0);
                control.setAttribute("delayTime", "20");
                control.setAttribute("disposalMethod", "doNotDispose");
                metadata.setFromTree("javax_imageio_gif_image_1.0", root);
                writer.writeToSequence(new IIOImage(image, null, metadata), null);
            }
            writer.endWriteSequence();
        }
        return bytes.toByteArray();
    }

    @SuppressWarnings("unchecked")
    private static Map<String, CompletableFuture<Object>> pictures() {
        try {
            return (Map<String, CompletableFuture<Object>>) field(Class.forName("labyvoice.Pictures"), null, "LOADED", null);
        } catch (ClassNotFoundException e) {
            throw new AssertionError(e);
        }
    }

    private static long loaded() {
        return pictures().values().stream().filter(picture -> picture.isDone() && get(picture.join(), "texture") != null).count();
    }

    /** Reads a part of a record that is private to the mod. */
    private static Object get(Object record, String name) {
        try {
            Method method = record.getClass().getDeclaredMethod(name);
            method.setAccessible(true);
            return method.invoke(record);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }

    private static AbstractWidget widget(Screen screen, String text) {
        return screen.children().stream().filter(child -> child instanceof AbstractWidget widget && widget.getMessage().getString().startsWith(text))
                .map(child -> (AbstractWidget) child).findFirst().orElseThrow(() -> new AssertionError("no " + text));
    }

    private static void changed(Friends friends) {
        field(Friends.class, friends, "version", (int) field(Friends.class, friends, "version", null) + 1);
    }

    /** Draws the screen once, outside the game's own rhythm. */
    private static void frame(Minecraft mc) {
        mc.screen.renderWithTooltipAndSubtitles(new GuiGraphics(mc, new GuiRenderState(), 0, 0), 0, 0, 0);
    }

    /** Clicks the middle of the widget whose text starts with this, like a player does. */
    private static void click(ClientGameTestContext context, String text) {
        double[] at = context.computeOnClient(mc -> {
            AbstractWidget widget = widget(mc.screen, text);
            return new double[]{(widget.getX() + widget.getWidth() / 2.0) * mc.getWindow().getGuiScale(), (widget.getY() + widget.getHeight() / 2.0) * mc.getWindow().getGuiScale()};
        });
        context.getInput().setCursorPos(at[0], at[1]);
        context.waitTick();
        context.getInput().pressMouse(InputConstants.MOUSE_BUTTON_LEFT);
        context.waitTick();
    }

    /** Picks 1.0.29 over 1.0.9, and skips a version that is only half downloaded. */
    private static void jars(Class<?> setup) throws Exception {
        Path libraries = Files.createTempDirectory("labyvoice");
        for (String file : new String[]{"client/1.0.9", "protocol/1.0.9", "client/1.0.29", "protocol/1.0.29", "client/1.0.30"}) {
            String name = "labyconnect-" + file.split("/")[0], version = file.split("/")[1];
            Files.createFile(Files.createDirectories(libraries.resolve(name).resolve(version)).resolve(name + "-" + version + ".jar"));
        }
        Method find = setup.getDeclaredMethod("newest", Path.class, String[].class);
        find.setAccessible(true);
        String[] names = {"labyconnect-client", "labyconnect-protocol"};
        String jars = find.invoke(null, libraries, names).toString();
        if (!jars.contains("client-1.0.29.jar") || !jars.contains("protocol-1.0.29.jar") || !find.invoke(null, libraries.resolve("none"), names).equals(List.of())) throw new AssertionError(jars);
    }

    /** Reads a private field, or sets it when a value is given. */
    private static Object field(Class<?> owner, Object object, String name, Object value) {
        try {
            Field field = owner.getDeclaredField(name);
            field.setAccessible(true);
            if (value != null) field.set(object, value);
            return field.get(object);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }
}
