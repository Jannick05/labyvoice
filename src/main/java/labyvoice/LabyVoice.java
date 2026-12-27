package labyvoice;

import de.maxhenkel.voicechat.VoicechatClient;
import de.maxhenkel.voicechat.voice.client.AudioChannel;
import de.maxhenkel.voicechat.voice.client.ClientManager;
import de.maxhenkel.voicechat.voice.client.ClientVoicechat;
import de.maxhenkel.voicechat.voice.client.SoundManager;
import de.maxhenkel.voicechat.voice.common.PlayerSoundPacket;
import de.maxhenkel.voicechat.voice.common.PlayerState;
import labyvoice.mixin.ClientVoicechatAccessor;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.loader.impl.launch.FabricLauncherBase;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.multiplayer.resolver.ServerAddress;
import net.minecraft.world.entity.player.Player;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Stream;

/** The mod is called LabyLink. Its id is still labyvoice, so settings are kept and the old file is never loaded beside the new one. */
public class LabyVoice implements ClientModInitializer {
    static final Logger LOG = LoggerFactory.getLogger("labyvoice");
    private static final String VOICE_JAR = "labymod-neo/addons/bundled/voicechat.jar";
    private static final int SVC_WAIT = 60; // ticks to let the server start Simple Voice Chat first

    /** True while LabyMod's voice chat is in use instead of a Simple Voice Chat server. */
    public static volatile boolean active;
    /** The chat or other menu that is open, or null. Nobody hears you meanwhile. */
    public static volatile Screen menu;
    private static Voice voice;

    private final Map<UUID, PlayerState> listed = new HashMap<>();
    private ClientVoicechat session;
    private int ticks;

    @Override
    public void onInitializeClient() {
        Path game = FabricLoader.getInstance().getGameDir();
        Talkers.load();
        Updater.start(game.resolve("labyvoice")); // first, so a new version can repair the rest
        Compat.addFriends(); // needs other files from LabyMod, so each works without the other
        CosmeticsSetup.add();
        Path jar = Stream.of(game.resolve("labyvoice/voicechat.jar"), game.resolve(VOICE_JAR),
                        Path.of(String.valueOf(System.getenv("APPDATA")), ".minecraft", VOICE_JAR))
                .filter(Files::isRegularFile).findFirst().orElse(null);
        if (jar == null) {
            LOG.error("LabyMod's voicechat.jar was not found. Install LabyMod once, or copy the file to {}", game.resolve("labyvoice"));
            return;
        }
        // shortcut: Fabric Loader internal API, replace it if a loader update removes addToClassPath
        FabricLauncherBase.getLauncher().addToClassPath(jar, "net.labymod.voice.", "net.labymod.opus.");
        Mutes.register();
        Compat.registerHud();
        TalkersScreen.addButton();
        VolumeScreen.addClicks();
        ScreenEvents.AFTER_INIT.register((mc, screen, width, height) -> {
            if (mc.screen != screen) return; // it closed itself while opening, as the group screen does without a group
            menu = screen;
            ScreenEvents.remove(screen).register(closed -> {
                if (menu == closed) menu = null;
            });
        });
        ClientLifecycleEvents.CLIENT_STARTED.register(mc -> start(mc, game.resolve("labyvoice")));
    }

    static void join(Minecraft mc, String hash) throws Exception {
        mc.services().sessionService().joinServer(mc.getUser().getProfileId(), mc.getUser().getAccessToken(), hash);
    }

    private void start(Minecraft mc, Path dir) {
        if (voice != null) return; // crash recovery mods start the client again in the same game
        try {
            voice = new Voice(dir, mc.getUser().getName(), hash -> join(mc, hash), LabyVoice::play, LabyVoice::status);
        } catch (Exception | LinkageError e) {
            LOG.error("Could not start voice chat. LabyMod may have changed its voice library", e);
            return;
        }
        ClientTickEvents.END_CLIENT_TICK.register(this::tick);
        ClientLifecycleEvents.CLIENT_STOPPING.register(client -> voice.leave());
        LOG.info("LabyLink ready");
    }

    private void tick(Minecraft mc) {
        ServerData server = mc.getCurrentServer();
        ClientVoicechat client = ClientManager.getClient();
        ticks++;
        if (mc.level == null || mc.player == null || server == null || client == null || client.getConnection() != null) {
            if (active && client != null) LOG.info("This server has Simple Voice Chat, pausing LabyMod voice chat");
            deactivate(client);
            voice.leave();
            return;
        }
        if (client != session) { // joined, or moved to another server behind a proxy
            session = client;
            ticks = 0;
            deactivate(client);
            Mutes.join();
        }
        if (ticks < SVC_WAIT) return;

        if (!voice.isAuthenticated()) {
            deactivate(client);
        } else {
            active = true;
            // Also reopens it after the microphone is changed in the settings
            if (client.getMicThread() == null) ((ClientVoicechatAccessor) client).labyvoice$startMicThread(null);
        }
        if (ticks % 10 != 0) return; // LabyMod sends this at most every 500 ms

        Map<UUID, String> nearby = new HashMap<>();
        for (var player : mc.level.players()) {
            // Players blocked or hidden in Minecraft's own social screen are silent here too
            if (player != mc.player && !mc.getPlayerSocialManager().shouldHideMessageFrom(player.getUUID())) {
                nearby.put(player.getUUID(), player.getScoreboardName());
            }
        }
        Mutes.friends = FriendsSetup.online();
        ServerAddress address = ServerAddress.parseString(server.ip);
        voice.update(address.getHost(), address.getPort(), nearby.keySet());
        if (active) list(nearby);
    }

    /** Shows nearby LabyMod users in Simple Voice Chat's volume screen. */
    private void list(Map<UUID, String> nearby) {
        Map<UUID, PlayerState> states = ((PlayerStates) ClientManager.getPlayerStateManager()).labyvoice$states();
        nearby.keySet().retainAll(voice.users());
        listed.entrySet().removeIf(entry -> !nearby.containsKey(entry.getKey()) && (states.remove(entry.getKey(), entry.getValue()) || true));
        nearby.forEach((id, name) -> {
            PlayerState state = listed.computeIfAbsent(id, key -> new PlayerState(id, name, false, false));
            states.putIfAbsent(id, state);
        });
    }

    private void deactivate(ClientVoicechat client) {
        if (!active) return;
        active = false;
        list(new HashMap<>());
        // With a connection the microphone already belongs to Simple Voice Chat
        if (client != null && client.getConnection() == null) client.closeMicThread();
    }

    static void onMicrophone(short[] audio) {
        if (active && audio != null) voice.send(audio);
    }

    static void play(UUID player, short[] audio) {
        ClientVoicechat client = ClientManager.getClient();
        if (!active || client == null || ClientManager.getPlayerStateManager().isDisabled()) return;
        SoundManager sound = client.getSoundManager();
        if (sound == null) return;
        Minecraft mc = Minecraft.getInstance();
        Player speaker = mc.level == null || mc.player == null ? null : mc.level.getPlayerByUUID(player);
        if (speaker == null) return;
        float distance = Voice.fadeDistance(speaker.distanceTo(mc.player), Talkers.range);
        // Same steps as ClientVoicechat.processSoundPacket, which needs a Simple Voice Chat server
        Map<UUID, AudioChannel> channels = client.getAudioChannels();
        synchronized (channels) {
            channels.values().stream().filter(AudioChannel::canKill).forEach(AudioChannel::closeAndKill);
            channels.values().removeIf(AudioChannel::isClosed);
            AudioChannel channel = channels.get(player);
            if (channel == null) {
                // Simple Voice Chat ignores the volume of players whose name it does not know
                VoicechatClient.USERNAME_CACHE.updateUsername(player, speaker.getScoreboardName());
                channel = new AudioChannel(client, null, sound, player);
                channel.start();
                channels.put(player, channel);
            }
            channel.addToQueue(new PlayerSoundPacket(player, player, audio, false, distance, null));
        }
    }

    public static void status(String text) {
        LOG.info(text);
        Minecraft mc = Minecraft.getInstance();
        mc.execute(() -> {
            if (mc.player != null) Compat.overlay(mc.player, "LabyLink: " + text);
        });
    }
}
