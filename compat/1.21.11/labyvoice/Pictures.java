package labyvoice;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.textures.FilterMode;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.Identifier;
import org.w3c.dom.Element;

import javax.imageio.ImageIO;
import javax.imageio.ImageReadParam;
import javax.imageio.ImageReader;
import javax.imageio.metadata.IIOMetadata;
import javax.imageio.stream.ImageInputStream;
import javax.imageio.stream.MemoryCacheImageInputStream;
import java.awt.AlphaComposite;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Loads the pictures and GIFs in the chat, and makes files ready to send. Friends decide what is in them, so all sizes have a limit. */
final class Pictures {
    static final int LIMIT = 15 * 1024 * 1024; // bytes, LabyMod's own limit
    private static final long MAX_PIXELS = 200_000_000, MAX_DECODED = 16_000_000, MAX_ANIMATED = 400_000_000;
    private static final int KEPT = 24, FRAMES = 72, FRAME_SIZE = 240;

    /** All frames of a picture in one texture, in a grid. A picture that could not be shown has no texture. */
    record Picture(Identifier texture, int width, int height, int columns, int rows, int[] ends) {
        void draw(GuiGraphics g, int x, int y, int w, int h) {
            float scale = Math.min(w / (float) width, h / (float) height);
            int shownW = Math.max(1, Math.round(width * scale)), shownH = Math.max(1, Math.round(height * scale));
            int left = x + (w - shownW) / 2, top = y + (h - shownH) / 2, frame = 0;
            long time = System.currentTimeMillis() % ends[ends.length - 1];
            while (ends[frame] <= time) frame++;
            // Half a dot inside the frame, so the one beside it does not show at the edge
            float sheetW = columns * width, sheetH = rows * height, u = frame % columns * width + 0.5f, v = frame / columns * height + 0.5f;
            g.blit(texture, left, top, left + shownW, top + shownH, u / sheetW, (u + width - 1) / sheetW, v / sheetH, (v + height - 1) / sheetH);
        }
    }

    private record Decoded(BufferedImage sheet, int width, int height, int columns, int rows, int[] ends) {
    }

    record Upload(String name, byte[] data, int width, int height) {
    }

    private static final Picture FAILED = new Picture(null, 1, 1, 1, 1, new int[]{1});
    private static final ExecutorService LOADER = Executors.newFixedThreadPool(2, Thread.ofVirtual().factory());
    /** The least recently shown first. Only touched on the game thread. */
    private static final LinkedHashMap<String, CompletableFuture<Picture>> LOADED = new LinkedHashMap<>(16, 0.75f, true);
    private static int count;

    private Pictures() {
    }

    private interface Source {
        byte[] read() throws IOException;
    }

    /** Null while it loads. */
    static Picture get(String url) {
        return get(url, () -> download(url));
    }

    /** One that is not sent yet. */
    static Picture get(Upload draft) {
        return get("draft " + System.identityHashCode(draft), draft::data);
    }

    private static Picture get(String name, Source source) {
        CompletableFuture<Picture> picture = LOADED.get(name);
        if (picture == null) {
            picture = CompletableFuture.supplyAsync(() -> {
                try {
                    return pixels(decode(source.read()));
                } catch (Exception e) {
                    LabyVoice.LOG.warn("Could not show a picture from the chat: {}", e.toString());
                    return null;
                }
            }, LOADER).thenApplyAsync(Pictures::texture, Minecraft.getInstance());
            LOADED.put(name, picture);
            if (LOADED.size() > KEPT) release(LOADED.pollFirstEntry().getValue());
        }
        return picture.getNow(null);
    }

    static boolean failed(Picture picture) {
        return picture == FAILED;
    }

    static void clear() {
        LOADED.values().forEach(Pictures::release);
        LOADED.clear();
    }

    /** Also right for one that is still loading. */
    private static void release(CompletableFuture<Picture> loading) {
        loading.thenAcceptAsync(picture -> {
            if (picture != FAILED) Minecraft.getInstance().getTextureManager().release(picture.texture());
        }, Minecraft.getInstance());
    }

    private static byte[] download(String url) throws IOException {
        URI address = URI.create(url);
        if (!"https".equals(address.getScheme()) && !FabricLoader.getInstance().isDevelopmentEnvironment()) throw new IOException("not a https address");
        HttpURLConnection connection = (HttpURLConnection) address.toURL().openConnection(Minecraft.getInstance().getProxy());
        connection.setConnectTimeout(10_000);
        connection.setReadTimeout(15_000);
        try (InputStream in = connection.getInputStream()) {
            byte[] data = in.readNBytes(LIMIT + 1);
            if (data.length > LIMIT) throw new IOException("too large");
            return data;
        } finally {
            connection.disconnect();
        }
    }

    private record Pixels(NativeImage image, Decoded from) {
    }

    private static Pixels pixels(Decoded decoded) {
        BufferedImage sheet = decoded.sheet();
        int w = sheet.getWidth(), h = sheet.getHeight();
        int[] colors = sheet.getRGB(0, 0, w, h, null, 0, w);
        NativeImage image = new NativeImage(w, h, false);
        for (int i = 0; i < colors.length; i++) image.setPixel(i % w, i / w, colors[i]);
        return new Pixels(image, decoded);
    }

    private static Picture texture(Pixels pixels) {
        if (pixels == null) return FAILED;
        Identifier id = Identifier.fromNamespaceAndPath("labyvoice", "picture/" + count++);
        Minecraft.getInstance().getTextureManager().register(id, new DynamicTexture(id::toString, pixels.image()) {
            {
                sampler = RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR);
            }
        });
        Decoded from = pixels.from();
        return new Picture(id, from.width(), from.height(), from.columns(), from.rows(), from.ends());
    }

    private static Decoded decode(byte[] data) throws IOException {
        return read(data, reader -> {
            if (reader.getFormatName().equalsIgnoreCase("gif")) return frames(reader);
            BufferedImage image = still(reader, 1280, 720);
            return new Decoded(image, image.getWidth(), image.getHeight(), 1, 1, new int[]{1});
        });
    }

    /**
     * The file as LabyMod sends it. A picture is saved again as PNG, which also removes the place and camera a photo may name.
     * shortcut: a photo that is only marked as turned is sent unturned, read the EXIF orientation if anyone minds.
     */
    static Upload prepare(Path file) throws IOException {
        if (!Files.isRegularFile(file)) throw new IllegalArgumentException("ikke et billede");
        if (Files.size(file) > 64 * 1024 * 1024) throw new IllegalArgumentException("for stort");
        return prepare(Files.readAllBytes(file));
    }

    static Upload prepare(byte[] data) throws IOException {
        return read(data, reader -> {
            if (reader.getFormatName().equalsIgnoreCase("gif")) {
                if (data.length > LIMIT) throw new IllegalArgumentException("højst 15 MB");
                return new Upload("image.gif", data, reader.getWidth(0), reader.getHeight(0));
            }
            BufferedImage image = still(reader, 1920, 1080); // LabyMod's own size, always below the limit
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            ImageIO.write(image, "png", out);
            return new Upload("image.png", out.toByteArray(), image.getWidth(), image.getHeight());
        });
    }

    private interface Reading<T> {
        T from(ImageReader reader) throws IOException;
    }

    private static <T> T read(byte[] data, Reading<T> reading) throws IOException {
        try (ImageInputStream in = new MemoryCacheImageInputStream(new ByteArrayInputStream(data))) {
            Iterator<ImageReader> readers = ImageIO.getImageReaders(in);
            if (!readers.hasNext()) throw new IllegalArgumentException("ikke et billede");
            ImageReader reader = readers.next();
            try {
                reader.setInput(in);
                return reading.from(reader);
            } finally {
                reader.dispose();
            }
        }
    }

    private static BufferedImage still(ImageReader reader, int maxW, int maxH) throws IOException {
        int w = reader.getWidth(0), h = reader.getHeight(0);
        if ((long) w * h > MAX_PIXELS) throw new IllegalArgumentException("for stort");
        // Skips dots while reading, so a huge picture never fills the memory
        int step = Math.max(1, Math.min(w / maxW, h / maxH));
        while ((long) w / step * (h / step) > MAX_DECODED) step++;
        ImageReadParam param = reader.getDefaultReadParam();
        param.setSourceSubsampling(step, step, 0, 0);
        BufferedImage image = reader.read(0, param);
        double scale = Math.min(1, Math.min(maxW / (double) image.getWidth(), maxH / (double) image.getHeight()));
        BufferedImage result = new BufferedImage(Math.max(1, (int) (image.getWidth() * scale)), Math.max(1, (int) (image.getHeight() * scale)), BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = smooth(result);
        g.drawImage(image, 0, 0, result.getWidth(), result.getHeight(), null);
        g.dispose();
        return result;
    }

    private static Graphics2D smooth(BufferedImage image) {
        Graphics2D g = image.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        return g;
    }

    /** A GIF frame often holds only what changed, so each is drawn on top of the ones before. */
    private static Decoded frames(ImageReader reader) throws IOException {
        Element screen = element(reader.getStreamMetadata(), "javax_imageio_gif_stream_1.0", "LogicalScreenDescriptor");
        int w = number(screen, "logicalScreenWidth"), h = number(screen, "logicalScreenHeight");
        if (w <= 0 || h <= 0 || (long) w * h > MAX_DECODED) throw new IOException("bad GIF size");
        int all = reader.getNumImages(true);
        if ((long) w * h * all > MAX_ANIMATED) all = 1;
        int step = Math.ceilDiv(all, FRAMES), kept = Math.ceilDiv(all, step);
        double scale = Math.min(1, FRAME_SIZE / (double) Math.max(w, h));
        int fw = Math.max(1, (int) (w * scale)), fh = Math.max(1, (int) (h * scale));
        int columns = (int) Math.ceil(Math.sqrt(kept)), rows = Math.ceilDiv(kept, columns), time = 0;
        BufferedImage sheet = new BufferedImage(columns * fw, rows * fh, BufferedImage.TYPE_INT_ARGB), canvas = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        Graphics2D on = smooth(sheet), draw = canvas.createGraphics();
        int[] ends = new int[kept];
        for (int i = 0; i < all; i++) {
            if ((long) reader.getWidth(i) * reader.getHeight(i) > MAX_DECODED) throw new IOException("bad GIF frame");
            BufferedImage frame = reader.read(i);
            IIOMetadata about = reader.getImageMetadata(i);
            Element place = element(about, "javax_imageio_gif_image_1.0", "ImageDescriptor"), control = element(about, "javax_imageio_gif_image_1.0", "GraphicControlExtension");
            int x = number(place, "imageLeftPosition"), y = number(place, "imageTopPosition"), delay = number(control, "delayTime");
            String after = control == null ? "" : control.getAttribute("disposalMethod");
            BufferedImage before = null;
            if (after.equals("restoreToPrevious")) {
                before = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
                before.createGraphics().drawImage(canvas, 0, 0, null);
            }
            draw.drawImage(frame, x, y, null);
            int at = i / step;
            if (i % step == 0) on.drawImage(canvas, at % columns * fw, at / columns * fh, fw, fh, null);
            time += (delay <= 1 ? 10 : delay) * 10; // browsers also slow down the ones without a time
            ends[at] = time;
            if (after.equals("restoreToBackgroundColor")) {
                draw.setComposite(AlphaComposite.Clear);
                draw.fillRect(x, y, frame.getWidth(), frame.getHeight());
                draw.setComposite(AlphaComposite.SrcOver);
            } else if (before != null) {
                draw.setComposite(AlphaComposite.Src);
                draw.drawImage(before, 0, 0, null);
                draw.setComposite(AlphaComposite.SrcOver);
            }
        }
        on.dispose();
        draw.dispose();
        return new Decoded(sheet, fw, fh, columns, rows, ends);
    }

    private static Element element(IIOMetadata metadata, String format, String name) {
        return (Element) ((Element) metadata.getAsTree(format)).getElementsByTagName(name).item(0);
    }

    private static int number(Element element, String name) {
        return element == null || element.getAttribute(name).isEmpty() ? 0 : Integer.parseInt(element.getAttribute(name));
    }
}
