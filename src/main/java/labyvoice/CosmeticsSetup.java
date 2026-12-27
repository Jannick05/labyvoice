package labyvoice;

import net.fabricmc.loader.impl.launch.FabricLauncherBase;

import java.nio.file.Path;
import java.util.List;

/** Finds LabyMod's files for cosmetics. Apart from Wardrobe and CosmeticLayer, which cannot load before the files are found. */
final class CosmeticsSetup {
    static void add() {
        List<Path> jars = FriendsSetup.newest(FriendsSetup.LIBRARIES, "labylib-cosmetics", "labylib-model", "labylib-bedrock", "labylib-core", "labylib-platform", "labylib-http-validation");
        if (jars.isEmpty()) {
            LabyVoice.LOG.error("LabyMod's files for cosmetics were not found. Install LabyMod and start it once");
            return;
        }
        for (Path jar : jars) FabricLauncherBase.getLauncher().addToClassPath(jar, "net.laby.lib.");
        try {
            CosmeticLayer.register();
        } catch (LinkageError e) {
            LabyVoice.LOG.error("Could not start cosmetics. LabyMod may have changed its files", e);
        }
    }
}
