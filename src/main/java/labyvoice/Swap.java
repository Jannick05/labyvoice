package labyvoice;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

/** Runs after the game has closed, from the new file. Only Java itself is there, not Minecraft or Fabric. */
final class Swap {
    private static final int ATTEMPTS = 180; // one a second

    /** The new file, its SHA-256, the old file in the mods folder, and where to put the new one. */
    public static void main(String[] args) throws Exception {
        Path source = Path.of(args[0]), old = Path.of(args[2]), target = Path.of(args[3]), part = Path.of(args[3] + ".part");
        for (int i = 0; i < ATTEMPTS && Files.exists(old); i++) { // gone when the player has replaced it
            try {
                if (!Files.exists(target)) {
                    Files.copy(source, part, StandardCopyOption.REPLACE_EXISTING);
                    if (!sha256(part).equals(args[1])) {
                        Files.delete(part);
                        return;
                    }
                    Files.move(part, target);
                }
                // The new one is there first. With both, Fabric chooses the newest
                Files.delete(old);
                return;
            } catch (IOException e) {
                Thread.sleep(1000);
            }
        }
    }

    static String sha256(Path file) throws IOException {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(file)));
        } catch (NoSuchAlgorithmException e) {
            throw new IOException(e);
        }
    }
}
