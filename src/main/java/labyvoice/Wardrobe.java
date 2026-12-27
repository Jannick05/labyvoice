package labyvoice;

import com.google.gson.JsonElement;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import com.mojang.blaze3d.platform.NativeImage;
import net.laby.lib.bedrock.animation.AnimationFile;
import net.laby.lib.bedrock.geometry.GeometryFile;
import net.laby.lib.bedrock.molang.MolangEngine;
import net.laby.lib.cosmetics.AttachmentPoint;
import net.laby.lib.cosmetics.Cosmetic;
import net.laby.lib.cosmetics.CosmeticOptions;
import net.laby.lib.cosmetics.LabyGson;
import net.laby.lib.cosmetics.TextureType;
import net.laby.lib.model.Rig;
import net.laby.lib.model.RigMesh;
import net.laby.lib.model.RigBuilder;
import net.laby.lib.model.animation.Clip;
import net.laby.lib.model.animation.ClipLoader;
import net.laby.lib.model.animation.ClipMeta;
import net.laby.lib.model.animation.ClipPlayer;
import net.laby.lib.model.animation.TriggerSet;
import net.laby.lib.platform.game.AnimationSubject;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.Identifier;
import net.minecraft.world.phys.Vec3;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.IntStream;

/** Downloads what players wear from LabyMod, as LabyMod itself does. Only used on the game thread, except for the downloads. */
final class Wardrobe {
    static String players = "https://laby.net/api/v3/user/", files = "https://dl.labymod.net/";
    private static final long REFRESH = 5 * 60_000; // ms
    private static final int LIMIT = 8 * 1024 * 1024, MAX_PIXELS = 8_000_000, MAX_SIDE = 16_384, KEPT = 256; // some pictures are made by players
    private static final HttpClient HTTP = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NORMAL).connectTimeout(Duration.ofSeconds(10)).build();
    private static final ExecutorService LOADER = Executors.newFixedThreadPool(4, Thread.ofVirtual().factory());

    /** All frames of a moving picture are below each other. */
    record Picture(Identifier texture, boolean translucent, int frames, int delay, byte[] pixels, int width) {
        private static final int SEEN = 1, SEEN_THROUGH = 2;

        /** For each pixel of a frame, whether it can be seen, and seen through, in any of the frames. Null when the frames do not fit. */
        static byte[] pixels(int[] colors, int width, int height, int frames) {
            if (height % frames != 0) return null;
            byte[] pixels = new byte[width * (height / frames)];
            for (int i = 0; i < colors.length; i++) {
                int alpha = colors[i] >>> 24;
                pixels[i % pixels.length] |= (byte) ((alpha > 20 ? SEEN : 0) | (alpha < 255 ? SEEN_THROUGH : 0)); // the game leaves out what is below 25
            }
            return pixels;
        }

        boolean empty(List<RigMesh.Vertex> face) {
            return pixels != null && (flags(face) & SEEN) == 0;
        }

        boolean solid(List<RigMesh.Vertex> face) {
            return pixels != null && (flags(face) & SEEN_THROUGH) == 0;
        }

        private int flags(List<RigMesh.Vertex> face) {
            int height = pixels.length / width;
            float left = Float.MAX_VALUE, top = Float.MAX_VALUE, right = -Float.MAX_VALUE, bottom = -Float.MAX_VALUE;
            for (RigMesh.Vertex vertex : face) {
                left = Math.min(left, vertex.u() * width);
                right = Math.max(right, vertex.u() * width);
                top = Math.min(top, vertex.v() * height);
                bottom = Math.max(bottom, vertex.v() * height);
            }
            if (left < -0.01f || top < -0.01f || right > width + 0.01f || bottom > height + 0.01f) return SEEN | SEEN_THROUGH;
            int flags = 0;
            for (int y = Math.max(0, (int) (top + 0.01f)); y < Math.min(height, Math.ceil(bottom - 0.01f)); y++) {
                for (int x = Math.max(0, (int) (left + 0.01f)); x < Math.min(width, Math.ceil(right - 0.01f)); x++) flags |= pixels[y * width + x];
                if (flags == (SEEN | SEEN_THROUGH)) break;
            }
            return flags == 0 ? SEEN | SEEN_THROUGH : flags; // smaller than a pixel
        }
    }

    record Shape(Rig rig, CosmeticLayer.Effect[] effects, List<Clip> clips) {
    }

    /** One cosmetic on one player, with its own animation. */
    static final class Worn {
        final Cosmetic cosmetic;
        final CosmeticOptions options;
        final String texture;
        /** How far away it is shown, in blocks. */
        final double reach;
        final ClipPlayer<Clip> player = new ClipPlayer<>(Clip.TIMING);
        /** For the left and the right side. */
        final CosmeticMesh[] meshes = new CosmeticMesh[2];
        TriggerSet clips;
        AnimationSubject subject;
        AvatarRenderState state;
        boolean wasMoving, wasCrouching, broken;
        long triggered, moved;
        /** For pets: where a walking one is, and how far a flying one is on its way from the shoulder, 0 to 1. */
        Vec3 position, before;
        float yaw, yawBefore, away, awayBefore;
        boolean walking;

        /** As in LabyMod, the first one on each part of the body is always shown, and the more there are before it, the sooner it is left out. */
        Worn(Cosmetic cosmetic, CosmeticOptions options, String texture, int before) {
            this.reach = before == 0 || cosmetic.hideCape() ? Double.MAX_VALUE : 4 + 3 * (5 - Math.min(5, before));
            this.cosmetic = cosmetic;
            this.options = options;
            this.texture = texture;
        }
    }

    private static final class Wearer {
        List<Worn> worn = List.of();
        long asked;
    }

    private static final Map<UUID, Wearer> WEARERS = new HashMap<>();
    private static final Map<Integer, CompletableFuture<Shape>> SHAPES = new HashMap<>();
    /** The least recently shown first. */
    private static final LinkedHashMap<String, CompletableFuture<Picture>> PICTURES = new LinkedHashMap<>(16, 0.75f, true);
    private static CompletableFuture<Map<Integer, Cosmetic>> index;
    private static final AtomicInteger COUNT = new AtomicInteger();

    private Wardrobe() {
    }

    static List<Worn> of(UUID player) {
        Wearer wearer = WEARERS.computeIfAbsent(player, id -> new Wearer());
        long now = System.currentTimeMillis();
        if (now - wearer.asked > REFRESH) {
            wearer.asked = now;
            if (index == null || index.isCompletedExceptionally()) index = load(Wardrobe::index);
            index.thenCombine(load(() -> new String(get(players + player + "/products"), StandardCharsets.UTF_8)), (all, answer) -> read(all, answer, player))
                    .whenCompleteAsync((worn, error) -> {
                        if (error != null) LabyVoice.LOG.warn("Could not get cosmetics: {}", cause(error).toString());
                        else if (!same(wearer.worn, worn)) wearer.worn = worn;
                    }, Minecraft.getInstance());
        }
        return wearer.worn;
    }

    /** The next time a player is seen, LabyMod is asked again, also for what could not be downloaded. */
    static void clear() {
        WEARERS.clear();
        SHAPES.values().removeIf(CompletableFuture::isCompletedExceptionally);
        PICTURES.values().removeIf(CompletableFuture::isCompletedExceptionally);
    }

    private static boolean same(List<Worn> a, List<Worn> b) {
        return a.size() == b.size() && IntStream.range(0, a.size()).allMatch(i -> a.get(i).cosmetic.id() == b.get(i).cosmetic.id()
                && a.get(i).options.serialize(a.get(i).cosmetic.options()).equals(b.get(i).options.serialize(b.get(i).cosmetic.options())));
    }

    static List<Worn> read(Map<Integer, Cosmetic> all, String answer, UUID player) {
        List<Worn> worn = new ArrayList<>();
        Map<AttachmentPoint, Integer> count = new HashMap<>();
        for (JsonElement entry : JsonParser.parseString(answer).getAsJsonObject().getAsJsonArray("c")) {
            Cosmetic cosmetic = all.get(entry.getAsJsonObject().get("i").getAsInt());
            // shortcut: 11 cosmetics that mix their picture with the skin are left out, draw the skin into the picture to add them
            if (cosmetic == null || cosmetic.draft() || cosmetic.textureType() == TextureType.TYPE_AND_MOJANG_BOUND) continue;
            List<String> data = new ArrayList<>();
            JsonElement values = entry.getAsJsonObject().get("d");
            if (values != null && values.isJsonArray()) for (JsonElement value : values.getAsJsonArray()) data.add(value.isJsonNull() ? null : value.getAsString());
            CosmeticOptions options = CosmeticOptions.read(cosmetic.id(), cosmetic.options(), cosmetic.defaultData(), data);
            worn.add(new Worn(cosmetic, options, address(cosmetic, options, player), count.merge(cosmetic.attachedTo(), 1, Integer::sum) - 1));
        }
        return worn;
    }

    /** Null for the skin of a player. */
    private static String address(Cosmetic cosmetic, CosmeticOptions options, UUID player) {
        if (cosmetic.textureType() == TextureType.MOJANG_BOUND) return null;
        UUID texture = cosmetic.textureType() == TextureType.USER_BOUND ? player : options.texture();
        if (texture == null) return files + "cosmetics/" + cosmetic.id() + "/texture.png";
        if (texture.getMostSignificantBits() == 0) return null;
        return cosmetic.textureDirectory() == null ? files + "cosmetics/" + cosmetic.id() + "/textures/" + texture + ".png" : files + "textures/" + cosmetic.textureDirectory() + "/" + texture;
    }

    /** Null until it is downloaded, or when it could not be. */
    static Shape shape(int id) {
        return now(SHAPES.computeIfAbsent(id, key -> logged("cosmetic " + id, load(() -> {
            GeometryFile geometry = LabyGson.gson().fromJson(text("cosmetics/" + id + "/geo.json"), GeometryFile.class);
            Rig rig = RigBuilder.fromBedrock(geometry);
            var effects = rig.nodes().stream().map(CosmeticLayer.Effect::of).toArray(CosmeticLayer.Effect[]::new);
            return new Shape(rig, effects, clips(id));
        }))));
    }

    /** A cosmetic without a working animation stands still. */
    private static List<Clip> clips(int id) throws InterruptedException {
        try {
            AnimationFile file = LabyGson.gson().fromJson(text("cosmetics/" + id + "/animation.json"), AnimationFile.class);
            return ClipLoader.load(file, ClipMeta.defaults(), new MolangEngine()).fold(clips -> clips, error -> List.of());
        } catch (IOException | RuntimeException e) {
            return List.of();
        }
    }

    static TriggerSet triggers(Shape shape) {
        return new TriggerSet(shape.clips(), new Random());
    }

    /** Null until it is downloaded, or when it could not be. */
    static Picture picture(Worn worn) {
        CompletableFuture<Picture> picture = PICTURES.computeIfAbsent(worn.texture, address -> logged("picture " + address, load(() -> {
            byte[] png = get(address);
            // The size is checked before the picture is unpacked
            if (png.length < 24 || ByteBuffer.wrap(png).getInt() != 0x89504E47) throw new IOException("not a PNG file");
            int width = ByteBuffer.wrap(png).getInt(16), height = ByteBuffer.wrap(png).getInt(20);
            if (width <= 0 || height <= 0 || width > MAX_SIDE || height > MAX_SIDE || (long) width * height > MAX_PIXELS) throw new IOException("too large");
            var ratio = worn.cosmetic.frameAspectRatio();
            int frames = ratio == null || ratio.width() <= 0 || ratio.height() <= 0 ? 1 : Math.max(1, Math.round(height * (float) ratio.width() / (width * (float) ratio.height())));
            int delay = frames == 1 ? 50 : delay(address);
            NativeImage image = NativeImage.read(png);
            boolean translucent = false;
            int[] colors = image.getPixels();
            for (int pixel : colors) translucent |= pixel >>> 24 > 25 && pixel >>> 24 < 255;
            Identifier id = Identifier.fromNamespaceAndPath("labyvoice", "cosmetic/" + COUNT.getAndIncrement());
            return Map.entry(image, new Picture(id, translucent, frames, delay, Picture.pixels(colors, width, height, frames), width));
        }).thenApplyAsync(loaded -> {
            Identifier id = loaded.getValue().texture();
            Minecraft.getInstance().getTextureManager().register(id, new DynamicTexture(id::toString, loaded.getKey()));
            return loaded.getValue();
        }, Minecraft.getInstance())));
        if (PICTURES.size() > KEPT) {
            PICTURES.pollFirstEntry().getValue().thenAcceptAsync(old -> Minecraft.getInstance().getTextureManager().release(old.texture()), Minecraft.getInstance());
        }
        return now(picture);
    }

    /** How long each frame of a moving picture is shown, in ms. */
    private static int delay(String address) throws InterruptedException {
        try {
            JsonElement delay = JsonParser.parseString(new String(get(address + ".json"), StandardCharsets.UTF_8)).getAsJsonObject().get("delay");
            return delay == null || delay.isJsonNull() ? 50 : Math.max(1, delay.getAsInt());
        } catch (IOException | RuntimeException e) {
            return 50;
        }
    }

    private static Map<Integer, Cosmetic> index() throws IOException, InterruptedException {
        Map<Integer, Cosmetic> all = new HashMap<>();
        for (var entry : JsonParser.parseString(text("cosmetics/index.json")).getAsJsonObject().getAsJsonObject("cosmetics").entrySet()) {
            try {
                Cosmetic cosmetic = LabyGson.gson().fromJson(entry.getValue(), Cosmetic.class);
                all.put(cosmetic.id(), cosmetic);
            } catch (JsonParseException e) {
                LabyVoice.LOG.warn("Could not read cosmetic {}", entry.getKey());
            }
        }
        return all;
    }

    private static String text(String path) throws IOException, InterruptedException {
        return new String(get(files + path), StandardCharsets.UTF_8);
    }

    private static byte[] get(String address) throws IOException, InterruptedException {
        HttpRequest request = HttpRequest.newBuilder(URI.create(address)).timeout(Duration.ofSeconds(20)).header("User-Agent", "LabyLink").build();
        HttpResponse<InputStream> answer = HTTP.send(request, HttpResponse.BodyHandlers.ofInputStream());
        try (InputStream body = answer.body()) {
            if (answer.statusCode() != 200) throw new IOException("LabyMod answered " + answer.statusCode());
            byte[] data = body.readNBytes(LIMIT + 1);
            if (data.length > LIMIT) throw new IOException("too large");
            return data;
        }
    }

    private static <T> CompletableFuture<T> load(Callable<T> work) {
        return CompletableFuture.supplyAsync(() -> {
            try {
                return work.call();
            } catch (Exception | LinkageError e) {
                throw new CompletionException(e);
            }
        }, LOADER);
    }

    private static <T> CompletableFuture<T> logged(String what, CompletableFuture<T> work) {
        work.whenComplete((done, error) -> {
            if (error != null) LabyVoice.LOG.warn("Could not load {}: {}", what, cause(error).toString());
        });
        return work;
    }

    private static Throwable cause(Throwable error) {
        return error instanceof CompletionException && error.getCause() != null ? error.getCause() : error;
    }

    private static <T> T now(CompletableFuture<T> work) {
        return work.isDone() && !work.isCompletedExceptionally() ? work.join() : null;
    }
}
