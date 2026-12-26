package labyvoice;

import com.sun.net.httpserver.HttpServer;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/** The update against a made-up GitHub, called by SelfTest. */
final class UpdaterTest {
    static void run() throws Exception {
        Path dir = Files.createTempDirectory("labylink æøå"), mods = Files.createDirectories(dir.resolve("mods"));
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(bytes); var swap = Swap.class.getResourceAsStream("Swap.class")) {
            zip.putNextEntry(new ZipEntry("labyvoice/Swap.class"));
            swap.transferTo(zip);
        }
        byte[] jar = bytes.toByteArray();
        String sha256 = Swap.sha256(Files.write(dir.resolve("copy"), jar));
        String[] digest = {sha256};
        HttpServer web = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
        String address = "http://localhost:" + web.getAddress().getPort();
        web.createContext("/", exchange -> {
            byte[] body = exchange.getRequestURI().getPath().equals("/file") ? jar : ("{\"tag_name\":\"v1.10.0\",\"assets\":[{\"name\":\"labylink-mc1.21.11-1.10.0.jar\",\"size\":" + jar.length
                    + ",\"digest\":\"sha256:" + digest[0] + "\",\"browser_download_url\":\"" + address + "/file\"}]}").getBytes();
            exchange.sendResponseHeaders(200, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        web.start();
        try {
            assert Updater.fetch(address, "1.21.11", "1.10.0", dir) == null : "same version";
            assert Updater.fetch(address, "1.21.11", "1.11.0", dir) == null : "older version";
            assert Updater.fetch(address, "26.1", "1.9.0", dir) == null : "another Minecraft version";
            digest[0] = "0".repeat(64);
            try {
                Updater.fetch(address, "1.21.11", "1.9.0", dir);
                throw new AssertionError("wrong file accepted");
            } catch (IOException expected) {
                assert !Files.exists(dir.resolve("update.jar")) && !Files.exists(dir.resolve("update.jar.part"));
            }
            digest[0] = sha256;
            Updater.Update update = Updater.fetch(address, "1.21.11", "1.9.0", dir);

            Path old = Files.writeString(mods.resolve("labylink old.jar"), "old");
            Process swap;
            try (var locked = new java.io.FileInputStream(old.toFile())) { // like the game does
                swap = Updater.swap(update, old).start();
                assert !swap.waitFor(1500, TimeUnit.MILLISECONDS) || !System.getProperty("os.name").startsWith("Windows") : "did not wait: " + Files.readString(dir.resolve("update.log"));
            }
            assert swap.waitFor(20, TimeUnit.SECONDS) && swap.exitValue() == 0 : Files.readString(dir.resolve("update.log"));
            try (Stream<Path> files = Files.list(mods)) {
                List<Path> left = files.toList();
                assert left.equals(List.of(mods.resolve("labylink-mc1.21.11-1.10.0.jar"))) && Arrays.equals(Files.readAllBytes(left.getFirst()), jar) : left;
            }
            // Replaced by the player meanwhile
            Files.delete(mods.resolve("labylink-mc1.21.11-1.10.0.jar"));
            assert Updater.swap(update, old).start().waitFor() == 0;
            try (Stream<Path> files = Files.list(mods)) {
                assert files.findAny().isEmpty() : "put back";
            }
        } finally {
            web.stop(0);
        }
        System.out.println("OK, update");
    }
}
