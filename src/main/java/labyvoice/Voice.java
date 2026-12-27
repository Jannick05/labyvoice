package labyvoice;

import com.google.gson.JsonObject;
import net.labymod.opus.OpusCodec;
import net.labymod.voice.client.VoiceClient;
import net.labymod.voice.client.auth.AuthenticationResponse;
import net.labymod.voice.client.listener.VoiceClientListenerAdapter;
import net.labymod.voice.protocol.type.AuthenticationMethod;
import net.labymod.voice.protocol.type.DisconnectType;

import java.net.InetSocketAddress;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

/** The connection to LabyMod's voice server. Audio is 20 ms of 48 kHz mono, like in Simple Voice Chat. */
final class Voice extends VoiceClientListenerAdapter {
    static final int FRAME = 960;

    interface Login {
        void join(String hash) throws Exception;
    }

    private final VoiceClient client = new VoiceClient();
    private final BiConsumer<UUID, short[]> speaker;
    private final Consumer<String> status;
    private final OpusCodec encoder;
    private final Map<UUID, OpusCodec> decoders = new HashMap<>();
    private final Set<UUID> users = ConcurrentHashMap.newKeySet();
    private volatile Set<UUID> nearby = Set.of();
    private volatile boolean authenticated;
    private volatile boolean kicked;
    private volatile boolean sent;
    private long nextConnect;
    private long sequence;
    private String server;

    Voice(Path dir, String username, Login login, BiConsumer<UUID, short[]> speaker, Consumer<String> status) throws Exception {
        this.speaker = speaker;
        this.status = status;
        Files.createDirectories(dir);
        OpusCodec.loadNative(dir.toFile());
        encoder = codec();
        client.setListener(this);
        client.setAuthenticator(AuthenticationMethod.MOJANG, hash -> {
            try {
                login.join(hash);
                return AuthenticationResponse.createMojang(username);
            } catch (Exception e) {
                LabyVoice.LOG.error("Minecraft login for voice chat failed", e);
                status.accept("Minecraft login failed, restart the game");
                return null;
            }
        });
    }

    static OpusCodec codec() {
        return OpusCodec.newBuilder().withFrameSize(FRAME).withSampleRate(48000).withChannels(1)
                .withBitrate(48000).withMaxFrameSize(FRAME).withMaxPacketSize(38280).build();
    }

    /** LabyMod puts an 8 byte sequence number in front of every Opus frame, in both directions. */
    static byte[] encode(OpusCodec codec, long sequence, short[] audio) {
        ByteBuffer pcm = ByteBuffer.allocate(audio.length * 2).order(ByteOrder.LITTLE_ENDIAN);
        pcm.asShortBuffer().put(audio);
        byte[] opus = codec.encodeFrame(pcm.array());
        return ByteBuffer.allocate(Long.BYTES + opus.length).putLong(sequence).put(opus).array();
    }

    static short[] decode(OpusCodec codec, byte[] packet) {
        byte[] pcm = codec.decodeFrame(Arrays.copyOfRange(packet, Long.BYTES, packet.length));
        short[] audio = new short[pcm.length / 2];
        ByteBuffer.wrap(pcm).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(audio);
        return audio;
    }

    /**
     * Like in LabyMod, a voice keeps its full volume for the first half of the range. Simple Voice Chat fades it from
     * the first block to the distance it is given, so this returns the distance that gives the wanted volume.
     */
    static float fadeDistance(double distance, int range) {
        double volume = Math.clamp(2 - 2 * distance / range, 0, 1);
        if (volume == 0) return range;
        return volume == 1 ? 1_000_000 : (float) (distance / (1 - volume));
    }

    boolean isAuthenticated() {
        return authenticated;
    }

    /** Players who use LabyMod's voice chat, as reported by the server. */
    Set<UUID> users() {
        return users;
    }

    /** Called twice a second while on a server: connects when needed and reports who is nearby. */
    void update(String host, int port, Set<UUID> players) {
        nearby = Set.copyOf(players);
        if (!client.isConnected()) {
            if (kicked || System.currentTimeMillis() < nextConnect) return;
            nextConnect = System.currentTimeMillis() + 30_000;
            server = null;
            LabyVoice.LOG.info("Connecting to LabyMod voice chat");
            // Off the game thread, because the address lookup can block
            Thread.startVirtualThread(() -> client.connect(new InetSocketAddress("voice.labymod.net", 8066), AuthenticationMethod.MOJANG));
        } else if (authenticated) {
            String address = host + ":" + port;
            if (!address.equals(server)) {
                client.sendSwitchServer(host, port);
                server = address;
            }
            client.sendVisiblePlayers(nearby.toArray(UUID[]::new));
        }
    }

    void leave() {
        nearby = Set.of();
        nextConnect = 0;
        if (client.isConnected()) client.stop("Left server");
    }

    synchronized void send(short[] audio) {
        if (!authenticated || audio.length != FRAME) return;
        client.sendAudioChunk(encode(encoder, sequence++, audio));
        if (!sent) LabyVoice.LOG.info("Sent the first voice packet");
        sent = true;
    }

    @Override
    public void onAuthenticated(boolean staff) {
        sent = false;
        authenticated = true;
        status.accept("connected to LabyMod voice chat");
    }

    @Override
    public void onDisconnected(DisconnectType type, String reason) {
        authenticated = false;
        users.clear();
        Mutes.forget();
        synchronized (decoders) {
            decoders.values().forEach(OpusCodec::destroy);
            decoders.clear();
        }
        if (type == DisconnectType.DISCONNECT) return;
        if (type == DisconnectType.KICK) kicked = true; // respect it: no reconnect until the game restarts
        // A kick is reported twice, first without its reason
        if (type != DisconnectType.KICK || !"Disconnected".equals(reason)) status.accept(type + " (" + reason + ")");
    }

    @Override
    public void onWarn(String message) {
        status.accept("warning: " + message);
    }

    @Override
    public void onPlayerDiscovered(UUID player, JsonObject meta) {
        users.add(player);
        Mutes.labyMod(player, meta);
        LabyVoice.LOG.info("{} nearby players use LabyMod voice chat", users.size());
    }

    @Override
    public void onUpdateMeta(UUID player, JsonObject meta) {
        Mutes.labyMod(player, meta);
    }

    @Override
    public void onPlayerDisappeared(UUID player) {
        users.remove(player);
        synchronized (decoders) {
            OpusCodec decoder = decoders.remove(player);
            if (decoder != null) decoder.destroy();
        }
    }

    @Override
    public void onAudioReceived(UUID player, byte[] packet) {
        if (packet.length <= Long.BYTES || !nearby.contains(player) || Mutes.silent(player)) return;
        short[] audio;
        synchronized (decoders) {
            OpusCodec decoder = decoders.get(player);
            if (decoder == null) {
                decoders.put(player, decoder = codec());
                LabyVoice.LOG.info("Receiving voice from {}", player);
            }
            audio = decode(decoder, packet);
        }
        speaker.accept(player, audio);
    }
}
