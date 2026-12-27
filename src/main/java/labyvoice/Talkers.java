package labyvoice;

import de.maxhenkel.voicechat.VoicechatClient;
import de.maxhenkel.voicechat.voice.client.ClientManager;
import de.maxhenkel.voicechat.voice.client.ClientVoicechat;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.AbstractClientPlayer;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/** The movable box with the players who are talking nearby, and the settings of the mod. */
public final class Talkers {
    static final int MIN_RANGE = 8, MAX_RANGE = 100;
    static final int HEAD = 14, ROW = 17, MARGIN = 4;
    private static final Path FILE = FabricLoader.getInstance().getConfigDir().resolve("labyvoice.properties");

    /** How far away LabyMod users can be heard, in blocks. */
    public static volatile int range = 48;
    /** 0 is the left or top edge of the screen and 1 the right or bottom edge, so it fits every window size. */
    public static double x = 0, y = 0.3;
    /** For the friend list: whether friends see your server, and those who are always at the top. */
    static boolean showServer = true, autoUpdate = true;
    /** Whether LabyMod's cosmetics are shown. */
    static boolean otherCosmetics = true, ownCosmetics = true;
    static final Set<UUID> pinned = new LinkedHashSet<>();

    /** The mouse is free, so players stay in the box for a while after talking. Otherwise they would be gone before you hit them. */
    static boolean clickable;
    private static final long STAY = 30_000; // ms
    private static final Map<UUID, Long> lastTalked = new HashMap<>();

    record Box(int x, int y, int width, int height, boolean right, List<AbstractClientPlayer> players) {
    }

    /** What to show right now, or null for nothing. */
    static Box current() {
        Minecraft mc = Minecraft.getInstance();
        // The settings screen shows its own example box, and Simple Voice Chat's "hide icons" hides this too
        if (mc.level == null || mc.player == null || TalkersScreen.open || VoicechatClient.CLIENT_CONFIG.hideIcons.get()) return null;
        List<AbstractClientPlayer> players = talking(mc);
        return players.isEmpty() ? null : box(players);
    }

    /** You and the players nearby who are talking right now, or talked recently while the box can be clicked. */
    public static List<AbstractClientPlayer> talking(Minecraft mc) {
        ClientVoicechat client = ClientManager.getClient();
        if (client == null) return List.of();
        long now = System.currentTimeMillis();
        lastTalked.values().removeIf(time -> now - time > STAY);
        for (var player : mc.level.players()) {
            if (client.getTalkCache().isTalking(player.getUUID())) lastTalked.put(player.getUUID(), now);
        }
        // A real Simple Voice Chat server decides the range itself
        return mc.level.players().stream()
                .filter(player -> clickable ? lastTalked.containsKey(player.getUUID()) : client.getTalkCache().isTalking(player.getUUID()))
                .filter(player -> !LabyVoice.active || player.distanceTo(mc.player) <= range)
                .sorted(Comparator.comparing(player -> player != mc.player)) // yourself first
                .limit(8).toList();
    }

    static Box box(List<AbstractClientPlayer> players) {
        Minecraft mc = Minecraft.getInstance();
        int width = players.stream().mapToInt(player -> mc.font.width(player.getScoreboardName())).max().orElse(0) + HEAD + 4;
        int height = players.size() * ROW - (ROW - HEAD);
        return new Box(MARGIN + (int) Math.round(x * (mc.getWindow().getGuiScaledWidth() - width - 2 * MARGIN)),
                MARGIN + (int) Math.round(y * (mc.getWindow().getGuiScaledHeight() - height - 2 * MARGIN)), width, height, x > 0.5, players);
    }

    /** The player at this place in the box, or null. */
    static AbstractClientPlayer at(double mouseX, double mouseY) {
        Box box = current();
        if (box == null || mouseX < box.x() || mouseX >= box.x() + box.width() || mouseY < box.y() || mouseY >= box.y() + box.height()) return null;
        return box.players().get((int) (mouseY - box.y()) / ROW);
    }

    /** Green around the head while talking, gray for those who only stay to be clicked. */
    static int ring(AbstractClientPlayer player) {
        ClientVoicechat client = ClientManager.getClient();
        return clickable && client != null && !client.getTalkCache().isTalking(player.getUUID()) ? 0xFF8A8F9C : 0xFF55FF55;
    }

    static void load() {
        if (!Files.exists(FILE)) return;
        try (Reader reader = Files.newBufferedReader(FILE)) {
            Properties file = new Properties();
            file.load(reader);
            range = Math.clamp(Integer.parseInt(file.getProperty("range", "48")), MIN_RANGE, MAX_RANGE);
            x = Math.clamp(Double.parseDouble(file.getProperty("x", "0")), 0, 1);
            y = Math.clamp(Double.parseDouble(file.getProperty("y", "0.3")), 0, 1);
            autoUpdate = Boolean.parseBoolean(file.getProperty("autoUpdate", "true"));
            showServer = Boolean.parseBoolean(file.getProperty("showServer", "true"));
            otherCosmetics = Boolean.parseBoolean(file.getProperty("otherCosmetics", "true"));
            ownCosmetics = Boolean.parseBoolean(file.getProperty("ownCosmetics", "true"));
            for (String id : file.getProperty("pinned", "").split(",")) if (!id.isBlank()) pinned.add(UUID.fromString(id));
        } catch (IOException | IllegalArgumentException e) {
            LabyVoice.LOG.warn("Could not read {}, using the default for the rest", FILE, e);
        }
    }

    static void save() {
        Properties file = new Properties();
        file.setProperty("range", String.valueOf(range));
        file.setProperty("x", String.valueOf(x));
        file.setProperty("y", String.valueOf(y));
        file.setProperty("autoUpdate", String.valueOf(autoUpdate));
        file.setProperty("showServer", String.valueOf(showServer));
        file.setProperty("otherCosmetics", String.valueOf(otherCosmetics));
        file.setProperty("ownCosmetics", String.valueOf(ownCosmetics));
        file.setProperty("pinned", pinned.stream().map(UUID::toString).collect(Collectors.joining(",")));
        try (Writer writer = Files.newBufferedWriter(FILE)) {
            file.store(writer, "LabyLink");
        } catch (IOException e) {
            LabyVoice.LOG.error("Could not save {}", FILE, e);
        }
    }
}
