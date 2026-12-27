package labyvoice;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.netty.buffer.Unpooled;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** Who may not talk in LabyMod's voice chat. LabyMod's voice server tells about its own mutes, and the Minecraft server about the rest. */
public final class Mutes {
    public enum By {LABYMOD, SERVER}

    /** Servers only tell those who say that they use LabyMod, and may turn away a very old version. */
    private static final String LABYMOD_VERSION = "51.7";
    /** LabyMod 4, its voice chat, and LabyMod 3 for servers with an old plugin. */
    public static final CustomPacketPayload.Type<Message> LOGIN = type("labymod", "neo"), VOICE = type("labymod", "voicechat"), OLD = type("labymod3", "main");

    private static final Map<UUID, Long> labyMod = new ConcurrentHashMap<>(), server = new ConcurrentHashMap<>(); // until when
    /** Like in LabyMod, friends who are online are heard anyway. */
    static volatile Set<UUID> friends = Set.of();

    public record Message(Type<Message> type, byte[] data) implements CustomPacketPayload {
    }

    private static CustomPacketPayload.Type<Message> type(String namespace, String path) {
        return new CustomPacketPayload.Type<>(Identifier.fromNamespaceAndPath(namespace, path));
    }

    private static StreamCodec<RegistryFriendlyByteBuf, Message> codec(CustomPacketPayload.Type<Message> type) {
        return StreamCodec.of((buffer, message) -> buffer.writeBytes(message.data), buffer -> {
            byte[] data = new byte[buffer.readableBytes()];
            buffer.readBytes(data);
            return new Message(type, data);
        });
    }

    static void register() {
        for (var type : List.of(LOGIN, OLD)) PayloadTypeRegistry.playC2S().register(type, codec(type));
        for (var type : List.of(VOICE, OLD)) {
            PayloadTypeRegistry.playS2C().register(type, codec(type));
            ClientPlayNetworking.registerGlobalReceiver(type, (message, context) -> {
                try {
                    read(message);
                } catch (RuntimeException e) {
                    LabyVoice.LOG.warn("Could not read a message about mutes from the server", e);
                }
            });
        }
    }

    /** Called on every server you join, also behind a proxy. Each has its own mutes. */
    public static void join() {
        server.clear();
        FriendlyByteBuf login = new FriendlyByteBuf(Unpooled.buffer()), old = new FriendlyByteBuf(Unpooled.buffer());
        login.writeVarInt(0).writeUtf(LABYMOD_VERSION);
        old.writeUtf("INFO").writeUtf("{\"version\":\"" + LABYMOD_VERSION + "\"}");
        ClientPlayNetworking.send(new Message(LOGIN, bytes(login)));
        ClientPlayNetworking.send(new Message(OLD, bytes(old)));
    }

    private static byte[] bytes(FriendlyByteBuf buffer) {
        byte[] data = new byte[buffer.readableBytes()];
        buffer.readBytes(data);
        return data;
    }

    private static void read(Message message) {
        FriendlyByteBuf buffer = new FriendlyByteBuf(Unpooled.wrappedBuffer(message.data));
        if (message.type == OLD) {
            if (!buffer.readUtf().equals("voicechat") || !(JsonParser.parseString(buffer.readUtf()) instanceof JsonObject json) || !json.has("mute_player")) return;
            JsonElement mutes = json.get("mute_player");
            for (JsonElement each : mutes.isJsonArray() ? mutes.getAsJsonArray().asList() : List.of(mutes)) {
                JsonObject mute = each.getAsJsonObject();
                set(server, UUID.fromString(mute.get("target").getAsString()), mute.get("mute").getAsBoolean() ? Long.MAX_VALUE : 0);
            }
            return;
        }
        int kind = buffer.readVarInt();
        if (kind == 0) {
            for (int left = buffer.readVarInt(); left > 0; left--) {
                UUID player = buffer.readUUID();
                if (buffer.readBoolean()) buffer.readUtf(); // the reason
                set(server, player, buffer.readBoolean() ? buffer.readLong() : Long.MAX_VALUE);
            }
        } else if (kind == 1) {
            server.remove(buffer.readUUID());
        }
    }

    /** What LabyMod's voice server knows about a player. */
    public static void labyMod(UUID player, JsonObject meta) {
        set(labyMod, player, meta != null && meta.has("mute_time_end") ? meta.get("mute_time_end").getAsLong() : 0);
    }

    static void forget() {
        labyMod.clear();
    }

    private static void set(Map<UUID, Long> mutes, UUID player, long until) {
        if (until > System.currentTimeMillis()) mutes.put(player, until);
        else mutes.remove(player);
    }

    /** Null when the player may talk. */
    public static By by(UUID player) {
        long now = System.currentTimeMillis();
        if (!LabyVoice.active) return null;
        return labyMod.getOrDefault(player, 0L) > now ? By.LABYMOD : server.getOrDefault(player, 0L) > now ? By.SERVER : null;
    }

    public static boolean silent(UUID player) {
        return by(player) != null && !friends.contains(player);
    }

    /** The name in the list with the volumes. */
    public static String name(UUID player, String name) {
        By by = by(player);
        return by == null ? name : name + (by == By.LABYMOD ? " (muted by LabyMod)" : " (muted by the server)");
    }
}
