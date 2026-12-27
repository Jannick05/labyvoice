package labyvoice.test;

import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import labyvoice.Mutes;
import java.util.List;
import java.util.Arrays;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.CopyOnWriteArrayList;
import com.google.gson.JsonObject;
import de.maxhenkel.voicechat.api.Group;
import de.maxhenkel.voicechat.gui.CreateGroupScreen;
import de.maxhenkel.voicechat.gui.EnterPasswordScreen;
import de.maxhenkel.voicechat.gui.audiodevice.SelectMicrophoneScreen;
import de.maxhenkel.voicechat.gui.group.GroupScreen;
import de.maxhenkel.voicechat.gui.group.JoinGroupScreen;
import de.maxhenkel.voicechat.gui.onboarding.IntroductionOnboardingScreen;
import de.maxhenkel.voicechat.voice.common.ClientGroup;
import net.minecraft.client.gui.screens.Screen;
import java.util.function.Supplier;
import net.minecraft.client.Minecraft;
import labyvoice.LabyVoice;
import java.nio.file.Path;
import com.mojang.authlib.GameProfile;
import com.mojang.blaze3d.platform.InputConstants;
import de.maxhenkel.voicechat.VoicechatClient;
import de.maxhenkel.voicechat.gui.VoiceChatScreen;
import de.maxhenkel.voicechat.gui.VoiceChatSettingsScreen;
import de.maxhenkel.voicechat.gui.volume.AdjustVolumesScreen;
import de.maxhenkel.voicechat.voice.client.ClientManager;
import de.maxhenkel.voicechat.voice.client.ClientVoicechat;
import de.maxhenkel.voicechat.voice.client.KeyEvents;
import de.maxhenkel.voicechat.voice.client.MicThread;
import de.maxhenkel.voicechat.voice.client.MicrophoneActivationType;
import de.maxhenkel.voicechat.voice.client.microphone.Microphone;
import de.maxhenkel.voicechat.voice.client.speaker.ALSpeakerBase;
import de.maxhenkel.voicechat.voice.common.PlayerState;
import labyvoice.PlayerStates;
import labyvoice.TabIcon;
import labyvoice.Talkers;
import labyvoice.TalkersScreen;
import labyvoice.VolumeScreen;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.client.player.RemotePlayer;
import net.minecraft.network.chat.Component;

import org.lwjgl.openal.AL11;

import java.io.IOException;
import java.io.StringReader;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

public class ScreensTest implements FabricClientGameTest {
    @Override
    public void runTest(ClientGameTestContext context) {
        context.runOnClient(ScreensTest::startTwice);
        context.runOnClient(mc -> VoicechatClient.CLIENT_CONFIG.onboardingFinished.set(true));
        context.runOnClient(mc -> CosmeticsTest.serve()); // before anyone is looked up at LabyMod
        try (var world = context.worldBuilder().create()) {
            context.waitTicks(40);
            context.runOnClient(mc -> {
                dropConnection();
                if (ClientManager.getClient().getConnection() != null) throw new AssertionError("expected no Simple Voice Chat server");
                if (ClientManager.getPlayerStateManager().isDisconnected()) throw new AssertionError("shown as disconnected");
                UUID friend = UUID.randomUUID();
                ((PlayerStates) ClientManager.getPlayerStateManager()).labyvoice$states().put(friend, new PlayerState(friend, "LabyFriend", false, false));
            });
            context.waitTicks(40);
            context.runOnClient(mc -> {
                if (ClientManager.getPlayerStateManager().isDisabled()) throw new AssertionError("sound did not start");
                KeyEvents.KEY_GROUP.setKey(InputConstants.getKey("key.keyboard.j"));
                KeyMapping.resetMapping();
            });
            context.takeScreenshot("hud");
            context.getInput().pressKey(KeyEvents.KEY_GROUP); // would crash without a server connection
            context.waitTicks(5);
            context.getInput().pressKey(KeyEvents.KEY_VOICE_CHAT);
            context.waitForScreen(VoiceChatScreen.class);
            context.waitTicks(5);
            context.takeScreenshot("menu");
            context.runOnClient(mc -> VoicechatClient.CLIENT_CONFIG.microphoneActivationType.set(MicrophoneActivationType.VOICE));
            context.setScreen(() -> new VoiceChatSettingsScreen());
            context.waitTicks(10);
            context.takeScreenshot("settings");
            context.setScreen(() -> new AdjustVolumesScreen());
            context.waitTicks(10);
            context.takeScreenshot("volumes");
            ClientGroup group = new ClientGroup(new UUID(5, 5), "Friends", true, false, false, Group.Type.NORMAL);
            Map<String, Supplier<Screen>> screens = Map.of("devices", () -> new SelectMicrophoneScreen(null), "join-group", JoinGroupScreen::new, "create-group", CreateGroupScreen::new,
                    "password", () -> new EnterPasswordScreen(group), "group", () -> new GroupScreen(group), "onboarding", () -> new IntroductionOnboardingScreen(null));
            screens.forEach((name, screen) -> {
                context.setScreen(screen);
                context.waitTicks(5);
                context.takeScreenshot(name);
                context.runOnClient(mc -> {
                    if (LabyVoice.menu != mc.screen) throw new AssertionError("the microphone would stay off after " + name);
                });
            });
            context.setScreen(() -> null);
            microphone(context);
            talkers(context);
            CosmeticsTest.run(context);
            FriendsTest.run(context);
            // Silent audio through the real playback path
            UUID self = context.computeOnClient(mc -> mc.player.getUUID());
            for (int i = 0; i < 20; i++) {
                context.runOnClient(mc -> play(self));
                context.waitTick();
            }
            context.runOnClient(mc -> {
                var channel = ClientManager.getClient().getAudioChannels().get(self);
                if (channel == null || channel.isClosed() || channel.getSpeaker() == null) throw new AssertionError("voice was not played");
                System.out.println("LabyVoice test passed"); // Fabric's test tool sometimes hangs after this, while closing the world
            });
        }
    }

    /** Holding push to talk sends your voice, but not while the chat is open. */
    private static void microphone(ClientGameTestContext context) {
        MicThread mic = context.computeOnClient(mc -> {
            VoicechatClient.CLIENT_CONFIG.microphoneActivationType.set(MicrophoneActivationType.PTT);
            KeyEvents.KEY_PTT.setKey(InputConstants.getKey("key.keyboard.y"));
            KeyMapping.resetMapping();
            Object fake = Proxy.newProxyInstance(Microphone.class.getClassLoader(), new Class[]{Microphone.class}, (proxy, method, args) -> switch (method.getName()) {
                case "isStarted" -> true;
                case "available" -> 960;
                case "read" -> {
                    Thread.sleep(20);
                    yield new short[960];
                }
                default -> null;
            });
            try {
                MicThread thread = new MicThread(ClientManager.getClient(), null, error -> {
                });
                Field field = MicThread.class.getDeclaredField("mic");
                field.setAccessible(true);
                field.set(thread, fake);
                thread.start();
                return thread;
            } catch (Exception e) {
                throw new AssertionError(e);
            }
        });
        context.waitTicks(10);
        sending(mic, false, "without the key");
        context.getInput().holdKey(KeyEvents.KEY_PTT);
        context.waitTicks(10);
        context.waitFor(mc -> mic.isTalking() && sent(mic)); // the sound may be slow to start
        sending(mic, true, "with the key");
        context.getInput().pressKey(options -> options.keyChat);
        context.waitForScreen(ChatScreen.class);
        context.waitTicks(10);
        sending(mic, false, "in the chat");
        context.setScreen(() -> null);
        context.waitTicks(10);
        context.waitFor(mc -> mic.isTalking() && sent(mic)); // the sound may be slow to start
        sending(mic, true, "after the chat");
        context.getInput().releaseKey(KeyEvents.KEY_PTT);
        context.waitTicks(20);
        sending(mic, false, "after the key");
        context.runOnClient(mc -> mic.close());
    }

    private static void sending(MicThread mic, boolean expected, String when) {
        System.out.println("LabyVoice mic " + when + ": " + mic.isTalking() + ", " + sent(mic));
        if (mic.isTalking() != expected || sent(mic) != expected) throw new AssertionError("wrong microphone state " + when);
    }

    private static boolean sent(MicThread mic) {
        try {
            Field sent = MicThread.class.getDeclaredField("hasSentAudio");
            sent.setAccessible(true);
            return sent.getBoolean(mic);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }

    /** Friends talk 5 and 10 blocks away: the box shows them, can be moved, and follows the chosen range. */
    private static void talkers(ClientGameTestContext context) {
        UUID near = friend(context, "Bo", 5), far = friend(context, "LabyFriend", 10);
        talk(context, near, far, context.computeOnClient(mc -> mc.player.getUUID()));
        context.takeScreenshot("talking");
        context.runOnClient(mc -> {
            if (Talkers.talking(mc).size() != 3 || Talkers.talking(mc).getFirst() != mc.player) throw new AssertionError("expected yourself and two friends");
            Talkers.range = 9;
            if (Talkers.talking(mc).size() != 2) throw new AssertionError("shown outside the range");
            Talkers.range = 48;
        });
        volume(context, near);
        // Open the screen the way a player does, through the button in Simple Voice Chat's menu
        context.getInput().pressKey(KeyEvents.KEY_VOICE_CHAT);
        context.waitForScreen(VoiceChatScreen.class);
        context.takeScreenshot("menu-button");
        context.clickScreenButton("LabyLink settings");
        context.waitForScreen(TalkersScreen.class);
        double[] size = context.computeOnClient(mc -> new double[]{mc.getWindow().getGuiScale(), mc.getWindow().getGuiScaledWidth(), mc.getWindow().getGuiScaledHeight()});
        double scale = size[0], width = size[1], height = size[2];
        drag(context, 5 * scale, (0.3 * (height - 12) + 5) * scale, (width - 5) * scale, (height - 5) * scale);
        drag(context, width / 2 * scale, (height / 2 - 2) * scale, (width / 2 + 150) * scale, (height / 2 - 2) * scale);
        context.takeScreenshot("placing");
        context.setScreen(() -> null);
        context.runOnClient(mc -> {
            if (Talkers.x < 0.9 || Talkers.y < 0.9) throw new AssertionError("box was not moved: " + Talkers.x + ", " + Talkers.y);
            if (Talkers.range != 100) throw new AssertionError("range was not changed: " + Talkers.range);
            try {
                Properties file = new Properties();
                file.load(new StringReader(Files.readString(FabricLoader.getInstance().getConfigDir().resolve("labyvoice.properties"))));
                if (!"100".equals(file.getProperty("range")) || Double.parseDouble(file.getProperty("x")) != Talkers.x) throw new AssertionError("not saved: " + file);
            } catch (IOException e) {
                throw new AssertionError(e);
            }
        });
        talk(context, near, far);
        context.takeScreenshot("moved");
        tabList(context, near, far);
        nameTags(context);
        mutes(context, near, far);
    }

    /** With the chat open, quiet players stay in the box, and a click on one of them opens their volume. */
    private static void volume(ClientGameTestContext context, UUID friend) {
        context.getInput().pressKey(options -> options.keyChat);
        context.waitForScreen(ChatScreen.class);
        context.waitTicks(20);
        context.runOnClient(mc -> {
            if (ClientManager.getClient().getTalkCache().isTalking(friend)) throw new AssertionError("still talking");
            if (Talkers.talking(mc).size() != 3 || !Talkers.talking(mc).get(1).getUUID().equals(friend)) throw new AssertionError("gone from the box while the chat is open");
        });
        context.takeScreenshot("chat");
        double[] size = context.computeOnClient(mc -> new double[]{mc.getWindow().getGuiScale(), mc.getWindow().getGuiScaledWidth(), mc.getWindow().getGuiScaledHeight()});
        double scale = size[0], width = size[1], height = size[2], top = 4 + 0.3 * (height - 48 - 8);
        drag(context, 10 * scale, (top + 7) * scale, 10 * scale, (top + 7) * scale); // yourself, does nothing
        context.waitForScreen(ChatScreen.class);
        drag(context, 10 * scale, (top + 17 + 7) * scale, 10 * scale, (top + 17 + 7) * scale);
        context.waitForScreen(VolumeScreen.class);
        drag(context, (width / 2 - 50) * scale, (height / 2 - 2) * scale, (width / 2 - 75) * scale, (height / 2 - 2) * scale);
        context.takeScreenshot("volume");
        double half = context.computeOnClient(mc -> VoicechatClient.PLAYER_VOLUME_CONFIG.getVolume(friend));
        if (half < 0.3 || half > 0.7) throw new AssertionError("volume was not turned down: " + half);
        talk(context, friend);
        context.runOnClient(mc -> {
            gain(friend, half);
            VoicechatClient.PLAYER_VOLUME_CONFIG.setVolume(friend, 2);
        });
        talk(context, friend);
        context.runOnClient(mc -> gain(friend, 2)); // louder than normal
        drag(context, (width / 2 - 75) * scale, (height / 2 - 2) * scale, (width / 2 - 150) * scale, (height / 2 - 2) * scale);
        context.setScreen(() -> null);
        talk(context, friend);
        context.runOnClient(mc -> {
            if (VoicechatClient.PLAYER_VOLUME_CONFIG.getVolume(friend) != 0) throw new AssertionError("not muted");
            gain(friend, 0);
            if (Talkers.talking(mc).size() != 1) throw new AssertionError("a muted player must stay in the box, and quiet ones must leave it");
        });
    }

    /** The volume the sound card is told to play this player at. */
    private static void gain(UUID player, double expected) {
        try {
            var speaker = ClientManager.getClient().getAudioChannels().get(player).getSpeaker();
            Field source = ALSpeakerBase.class.getDeclaredField("source");
            Method run = ALSpeakerBase.class.getDeclaredMethod("runInContext", Runnable.class);
            source.setAccessible(true);
            run.setAccessible(true);
            CompletableFuture<Float> gain = new CompletableFuture<>();
            int id = source.getInt(speaker);
            run.invoke(speaker, (Runnable) () -> gain.complete(AL11.alGetSourcef(id, AL11.AL_GAIN) > AL11.alGetSourcef(id, AL11.AL_MAX_GAIN) ? -1 : AL11.alGetSourcef(id, AL11.AL_GAIN)));
            float heard = gain.get(5, java.util.concurrent.TimeUnit.SECONDS);
            System.out.println("LabyVoice gain " + heard + ", chosen " + expected);
            if (Math.abs(heard - expected) > 0.01) throw new AssertionError("played at " + heard + " instead of " + expected);
        } catch (Exception e) {
            throw new AssertionError(e);
        }
    }

    /** The player list shows who talks, who only has voice chat on, and nothing for the rest. */
    private static void tabList(ClientGameTestContext context, UUID talking, UUID quiet) {
        UUID without = UUID.randomUUID();
        context.runOnClient(mc -> {
            list(mc, talking, "Bo");
            list(mc, quiet, "LabyFriend");
            list(mc, without, "NoVoice");
            voiceOn(talking, quiet);
        });
        context.getInput().resizeWindow(1920, 1080);
        context.getInput().holdKey(options -> options.keyPlayerList);
        context.waitTicks(10);
        talk(context, talking);
        context.takeScreenshot("tab");
        talk(context, talking); // again, because the picture can take longer than the icon stays green
        context.runOnClient(mc -> {
            voiceOn(talking, quiet); // the world's own Simple Voice Chat server may have sent its list since
            Component name = Component.literal("x");
            String on = TabIcon.add(quiet, name, 0).getString(), loud = TabIcon.add(talking, name, 0).getString();
            if (!on.startsWith("x") || !on.endsWith("\ue000") || !loud.endsWith("\ue001")) throw new AssertionError("wrong icons: " + on + ", " + loud);
            if (TabIcon.add(without, name, 0) != name) throw new AssertionError("icon for a player without voice chat");
            if (mc.font.width(TabIcon.add(quiet, name, 90)) != mc.font.width(TabIcon.add(talking, Component.literal("LongerName"), 90))) throw new AssertionError("icons are not below each other");
        });
        context.getInput().releaseKey(options -> options.keyPlayerList);
    }

    /** Three players in front of you: talking, quiet with voice chat on, and with it turned off. */
    private static void nameTags(ClientGameTestContext context) {
        UUID talking = friend(context, "Talking", 21), quiet = friend(context, "Quiet", 22), off = friend(context, "Off", 23);
        context.runOnClient(mc -> {
            var look = mc.player.getLookAngle();
            int side = -1;
            for (UUID id : new UUID[]{talking, quiet, off}) {
                mc.level.getPlayerByUUID(id).setPos(mc.player.getX() + look.x * 4 + look.z * side * 2, mc.player.getY(), mc.player.getZ() + look.z * 4 - look.x * side * 2);
                side++;
            }
        });
        for (int i = 0; i < 20; i++) {
            context.runOnClient(mc -> {
                voiceOn(talking, quiet);
                ((PlayerStates) ClientManager.getPlayerStateManager()).labyvoice$states().put(off, new PlayerState(off, "Off", true, false));
                play(talking);
            });
            context.waitTick();
        }
        context.takeScreenshot("name-tags");
    }

    /** Tells the server about LabyMod, and shows the mutes it answers with and those from LabyMod's voice server. */
    private static void mutes(ClientGameTestContext context, UUID byLabyMod, UUID byServer) {
        List<String> received = new CopyOnWriteArrayList<>();
        for (var type : List.of(Mutes.LOGIN, Mutes.OLD)) {
            ServerPlayNetworking.registerGlobalReceiver(type, (message, player) -> received.add(message.type().id() + " " + new String(message.data(), StandardCharsets.ISO_8859_1)));
        }
        context.runOnClient(mc -> Mutes.join());
        context.waitFor(mc -> received.size() == 2);
        if (!received.equals(List.of("labymod:neo \0\00451.7", "labymod3:main \004INFO\022{\"version\":\"51.7\"}"))) throw new AssertionError(received.toString());

        long now = System.currentTimeMillis();
        UUID passed = UUID.randomUUID(), old = UUID.randomUUID();
        // As the server writes it: kind, how many, then player, reason if any, and the end if any
        ByteBuffer mutes = ByteBuffer.allocate(200).put((byte) 0).put((byte) 3)
                .putLong(byServer.getMostSignificantBits()).putLong(byServer.getLeastSignificantBits()).put((byte) 1).put((byte) 4).put("spam".getBytes(StandardCharsets.UTF_8)).put((byte) 0)
                .putLong(passed.getMostSignificantBits()).putLong(passed.getLeastSignificantBits()).put((byte) 0).put((byte) 1).putLong(now - 1000)
                .putLong(byLabyMod.getMostSignificantBits()).putLong(byLabyMod.getLeastSignificantBits()).put((byte) 0).put((byte) 1).putLong(now + 3_600_000);
        send(context, Mutes.VOICE, Arrays.copyOf(mutes.array(), mutes.position()));
        String json = "{\"mute_player\":{\"mute\":true,\"target\":\"" + old + "\"}}";
        send(context, Mutes.OLD, ("\011voicechat" + (char) json.length() + json).getBytes(StandardCharsets.ISO_8859_1));
        send(context, Mutes.VOICE, new byte[]{0, 5, 1}); // broken, and must do nothing
        context.waitFor(mc -> Mutes.by(old) == Mutes.By.SERVER);
        context.runOnClient(mc -> {
            if (Mutes.by(byServer) != Mutes.By.SERVER || Mutes.by(byLabyMod) != Mutes.By.SERVER || Mutes.by(passed) != null) throw new AssertionError("wrong mutes from the server");
            JsonObject meta = new JsonObject();
            meta.addProperty("mute_time_end", now + 3_600_000);
            Mutes.labyMod(byLabyMod, meta);
            if (Mutes.by(byLabyMod) != Mutes.By.LABYMOD || !Mutes.silent(byLabyMod)) throw new AssertionError("not muted by LabyMod");
            voiceOn(byLabyMod, byServer);
            Component name = Component.literal("x");
            if (!TabIcon.add(byLabyMod, name, 0).getString().endsWith("\ue002") || !TabIcon.add(byServer, name, 0).getString().endsWith("\ue003")) throw new AssertionError("wrong icons");
            if (mc.font.width(TabIcon.add(byLabyMod, name, 0)) != mc.font.width(TabIcon.add(byServer, name, 0))) throw new AssertionError("icons are not below each other");
            var look = mc.player.getLookAngle();
            int side = -1;
            for (UUID id : new UUID[]{byLabyMod, byServer}) {
                mc.level.getPlayerByUUID(id).setPos(mc.player.getX() + look.x * 3 + look.z * side, mc.player.getY(), mc.player.getZ() + look.z * 3 - look.x * side);
                side += 2;
            }
        });
        context.getInput().holdKey(options -> options.keyPlayerList);
        for (int i = 0; i < 10; i++) {
            context.runOnClient(mc -> voiceOn(byLabyMod, byServer));
            context.waitTick();
        }
        context.takeScreenshot("muted");
        context.getInput().releaseKey(options -> options.keyPlayerList);
        context.setScreen(() -> new AdjustVolumesScreen());
        context.waitTicks(5);
        context.takeScreenshot("muted-volumes");
        context.setScreen(() -> null);

        ByteBuffer unmute = ByteBuffer.allocate(17).put((byte) 1).putLong(byServer.getMostSignificantBits()).putLong(byServer.getLeastSignificantBits());
        send(context, Mutes.VOICE, unmute.array());
        context.waitFor(mc -> Mutes.by(byServer) == null);
        context.runOnClient(mc -> {
            Mutes.labyMod(byLabyMod, new JsonObject());
            if (Mutes.by(byLabyMod) != Mutes.By.SERVER) throw new AssertionError("the mute from the server is gone too");
            Mutes.join();
            if (Mutes.by(byLabyMod) != null) throw new AssertionError("still muted on the next server");
        });
    }

    private static void send(ClientGameTestContext context, CustomPacketPayload.Type<Mutes.Message> type, byte[] data) {
        context.runOnClient(mc -> mc.getSingleplayerServer().execute(() -> ServerPlayNetworking.send(mc.getSingleplayerServer().getPlayerList().getPlayers().getFirst(), new Mutes.Message(type, data))));
    }

    private static void voiceOn(UUID... players) {
        for (UUID player : players) {
            ((PlayerStates) ClientManager.getPlayerStateManager()).labyvoice$states().put(player, new PlayerState(player, "Friend", false, false));
        }
    }

    /** Adds a player to the list the way the server's packet does. */
    @SuppressWarnings("unchecked")
    private static void list(Minecraft mc, UUID id, String name) {
        try {
            PlayerInfo info = new PlayerInfo(new GameProfile(id, name), false);
            Field all = ClientPacketListener.class.getDeclaredField("playerInfoMap"), listed = ClientPacketListener.class.getDeclaredField("listedPlayers");
            all.setAccessible(true);
            listed.setAccessible(true);
            ((Map<UUID, PlayerInfo>) all.get(mc.getConnection())).put(id, info);
            ((Set<PlayerInfo>) listed.get(mc.getConnection())).add(info);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }

    private static UUID friend(ClientGameTestContext context, String name, int distance) {
        UUID id = UUID.randomUUID();
        context.runOnClient(mc -> {
            var player = new RemotePlayer(mc.level, new GameProfile(id, name));
            player.setId(1_000_000 + distance);
            player.setPos(mc.player.getX() + distance, mc.player.getY(), mc.player.getZ());
            mc.level.addEntity(player);
        });
        return id;
    }

    private static void talk(ClientGameTestContext context, UUID... players) {
        for (int i = 0; i < 20; i++) {
            context.runOnClient(mc -> {
                for (UUID player : players) play(player);
            });
            context.waitTick();
        }
    }

    private static void drag(ClientGameTestContext context, double fromX, double fromY, double toX, double toY) {
        context.getInput().setCursorPos(fromX, fromY);
        context.waitTick();
        context.getInput().holdMouse(InputConstants.MOUSE_BUTTON_LEFT);
        context.waitTick();
        context.getInput().setCursorPos(toX, toY);
        context.waitTicks(2);
        context.getInput().releaseMouse(InputConstants.MOUSE_BUTTON_LEFT);
        context.waitTick();
    }

    /** Singleplayer always has a Simple Voice Chat server, so start over the way a server without it looks. */
    private static void dropConnection() {
        try {
            ClientManager.getClient().close();
            Field client = ClientManager.class.getDeclaredField("client");
            client.setAccessible(true);
            client.set(ClientManager.instance(), new ClientVoicechat());
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }

    /** Crash recovery mods fire the start event again; a second voice connection would double the sound. */
    private static void startTwice(Minecraft mc) {
        try {
            Field voice = LabyVoice.class.getDeclaredField("voice");
            voice.setAccessible(true);
            Object first = voice.get(null);
            Method start = LabyVoice.class.getDeclaredMethod("start", Minecraft.class, Path.class);
            start.setAccessible(true);
            start.invoke(new LabyVoice(), mc, Path.of("labyvoice"));
            if (first == null || voice.get(null) != first) throw new AssertionError("LabyVoice started twice");
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }

    private static void play(UUID player) {
        try {
            Method play = Class.forName("labyvoice.LabyVoice").getDeclaredMethod("play", UUID.class, short[].class);
            play.setAccessible(true);
            play.invoke(null, player, new short[960]);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }
}
