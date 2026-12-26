package labyvoice;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.loader.api.ModContainer;
import net.fabricmc.loader.api.Version;
import net.fabricmc.loader.api.VersionParsingException;
import net.fabricmc.loader.api.metadata.ModOrigin;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Duration;

/** Gets the newest release from GitHub when the game starts, and puts it in the mods folder when the game closes. */
final class Updater {
    private static final String LATEST = "https://api.github.com/repos/Jannick05/labyvoice/releases/latest";
    private static final int MAX_BYTES = 20 * 1024 * 1024;

    /** A checked file, and the name it gets in the mods folder. */
    record Update(String version, String name, String sha256, Path file) {
    }

    private static volatile Update ready;
    private static boolean told;

    static void start(Path dir) {
        if (!Talkers.autoUpdate || FabricLoader.getInstance().isDevelopmentEnvironment()) return;
        Path jar = jar();
        if (jar == null) return;
        ModContainer mod = FabricLoader.getInstance().getModContainer("labyvoice").orElseThrow();
        String build = mod.getMetadata().getCustomValue("labyvoice:build").getAsString(), installed = mod.getMetadata().getVersion().getFriendlyString();
        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            Update update = ready;
            if (update == null) return;
            try {
                swap(update, jar).start();
            } catch (IOException e) {
                LabyVoice.LOG.warn("Could not install the update", e); // tried again the next time
            }
        }, "LabyLink update"));
        Thread.ofPlatform().daemon().name("LabyLink update").start(() -> {
            try {
                ready = fetch(LATEST, build, installed, dir);
                if (ready != null) LabyVoice.LOG.info("LabyLink {} is installed when the game closes", ready.version());
            } catch (IOException | RuntimeException | VersionParsingException e) {
                LabyVoice.LOG.info("Could not look for a new version: {}", e.toString());
            } catch (InterruptedException ignored) {
                // the game is closing
            }
        });
        ClientTickEvents.END_CLIENT_TICK.register(mc -> {
            if (told || ready == null || mc.player == null || mc.player.tickCount < 100) return;
            told = true;
            LabyVoice.status("version " + ready.version() + " is downloaded and will be used the next time you start the game");
        });
    }

    /** The file of this mod in the mods folder, or null when it does not run from there. */
    static Path jar() {
        ModOrigin origin = FabricLoader.getInstance().getModContainer("labyvoice").orElseThrow().getOrigin();
        if (origin.getKind() != ModOrigin.Kind.PATH || origin.getPaths().size() != 1) return null;
        Path jar = origin.getPaths().getFirst().toAbsolutePath();
        return Files.isRegularFile(jar) ? jar : null;
    }

    /** Puts the file in its place only when it is the right one. */
    static void download(String address, String sha256, Path file) throws IOException, InterruptedException {
        Path part = file.resolveSibling(file.getFileName() + ".part"); // the game does not load this name
        try {
            HttpResponse<Path> answer = http().send(request(address), HttpResponse.BodyHandlers.ofFile(part));
            if (answer.statusCode() != 200 || !Swap.sha256(part).equals(sha256)) throw new IOException(file.getFileName() + " was not downloaded correctly");
            Files.move(part, file, StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(part);
        }
    }

    private static HttpClient http() {
        return HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NORMAL).connectTimeout(Duration.ofSeconds(10)).build();
    }

    /** Downloads the newest release for this Minecraft version, or answers null when there is nothing newer. */
    static Update fetch(String latest, String build, String installed, Path dir) throws IOException, InterruptedException, VersionParsingException {
        HttpResponse<String> answer = http().send(request(latest), HttpResponse.BodyHandlers.ofString());
        if (answer.statusCode() != 200) throw new IOException("GitHub answered " + answer.statusCode());
        JsonObject release = JsonParser.parseString(answer.body()).getAsJsonObject();
        String version = release.get("tag_name").getAsString().replaceFirst("^v", "");
        if (!version.matches("\\d+(\\.\\d+)+") || Version.parse(version).compareTo(Version.parse(installed)) <= 0) return null;

        String name = "labylink-mc" + build + "-" + version + ".jar";
        for (JsonElement element : release.getAsJsonArray("assets")) {
            JsonObject asset = element.getAsJsonObject();
            if (!asset.get("name").getAsString().equals(name)) continue;
            if (asset.get("size").getAsLong() > MAX_BYTES) throw new IOException(name + " is too large");
            String sha256 = asset.get("digest").getAsString().replaceFirst("^sha256:", "");
            Files.createDirectories(dir);
            Path file = dir.resolve("update.jar");
            download(asset.get("browser_download_url").getAsString(), sha256, file);
            return new Update(version, name, sha256, file);
        }
        return null; // not made for this Minecraft version
    }

    private static HttpRequest request(String address) {
        return HttpRequest.newBuilder(URI.create(address)).timeout(Duration.ofMinutes(2)).header("User-Agent", "LabyLink").build();
    }

    /** A program of its own, because Windows locks the old file until the game has closed. */
    static ProcessBuilder swap(Update update, Path old) {
        Path bin = Path.of(System.getProperty("java.home"), "bin"), javaw = bin.resolve("javaw.exe"); // javaw does not open a window
        String file = update.file().toAbsolutePath().toString();
        return new ProcessBuilder((Files.exists(javaw) ? javaw : bin.resolve("java")).toString(), "-Xmx64m", "-cp", file, Swap.class.getName(),
                file, update.sha256(), old.toString(), old.resolveSibling(update.name()).toString())
                .redirectErrorStream(true).redirectOutput(update.file().resolveSibling("update.log").toFile());
    }
}
