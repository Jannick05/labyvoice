package labyvoice;

import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.loader.impl.launch.FabricLauncherBase;
import net.minecraft.client.KeyMapping;

import java.io.IOException;
import java.lang.module.ModuleDescriptor;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/** Finds LabyMod's files for the friend list and starts it. Apart from Friends, which cannot load before the files are found. */
final class FriendsSetup {
    static final Path LIBRARIES = Path.of(String.valueOf(System.getenv("APPDATA")), "LabyMod/libraries/net/laby");
    private static Friends friends;

    /** The friend list needs other files from LabyMod than the voice chat does, so each works without the other. */
    static void add() {
        KeyMapping key = KeyBindingHelper.registerKeyBinding(new KeyMapping("key.labyvoice.friends", InputConstants.KEY_U, KeyMapping.Category.MULTIPLAYER));
        List<Path> jars = newest(LIBRARIES, "labyconnect-client", "labyconnect-protocol");
        for (Path jar : jars) FabricLauncherBase.getLauncher().addToClassPath(jar, "net.laby.labyconnect.");
        if (jars.isEmpty()) {
            LabyVoice.LOG.error("LabyMod's friend list files were not found. Install LabyMod and start it once");
        } else if (!FabricLoader.getInstance().isDevelopmentEnvironment()) { // the test brings its own server
            ClientLifecycleEvents.CLIENT_STARTED.register(mc -> start("play.laby.net", 30336, hash -> LabyVoice.join(mc, hash)));
        }
        ClientTickEvents.END_CLIENT_TICK.register(mc -> {
            if (friends != null) friends.update();
            while (key.consumeClick()) {
                if (friends != null) mc.setScreenAndShow(new FriendsScreen(friends));
                else LabyVoice.status("the friend list needs LabyMod to be installed");
            }
        });
        ClientLifecycleEvents.CLIENT_STOPPING.register(mc -> {
            if (friends != null) friends.close();
        });
    }

    /** The newest version that all these files have, or nothing. LabyMod keeps the old ones when it updates. */
    static List<Path> newest(Path libraries, String... names) {
        try (Stream<Path> versions = Files.list(libraries.resolve(names[0]))) {
            return versions.map(dir -> dir.getFileName().toString())
                    .sorted(Comparator.comparing(ModuleDescriptor.Version::parse).reversed())
                    .map(version -> Stream.of(names)
                            .map(name -> libraries.resolve(name).resolve(version).resolve(name + "-" + version + ".jar")).toList())
                    .filter(jars -> jars.stream().allMatch(Files::isRegularFile)).findFirst().orElse(List.of());
        } catch (IOException | IllegalArgumentException e) {
            return List.of();
        }
    }

    static Set<UUID> online() {
        return friends == null ? Set.of() : friends.list().stream().filter(Friends.Friend::online).map(friend -> friend.id).collect(Collectors.toSet());
    }

    private static void start(String host, int port, Voice.Login login) {
        if (friends != null) return;
        String version = FabricLoader.getInstance().getModContainer("labyvoice").orElseThrow().getMetadata().getVersion().getFriendlyString();
        String minecraft = FabricLoader.getInstance().getModContainer("minecraft").orElseThrow().getMetadata().getVersion().getFriendlyString();
        try {
            friends = new Friends(host, port, minecraft + "_labyvoice-" + version, login);
        } catch (RuntimeException | LinkageError e) {
            LabyVoice.LOG.error("Could not start the friend list. LabyMod may have changed its files", e);
        }
    }
}
