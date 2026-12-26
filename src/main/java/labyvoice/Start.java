package labyvoice;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.gui.screens.AlertScreen;
import net.minecraft.client.gui.screens.ConfirmScreen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.network.chat.Component;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.Path;

/** Starts the mod when Simple Voice Chat is there. Otherwise it gets the file from its official page, because it may not be put inside this one. */
public final class Start implements ClientModInitializer {
    private static final Logger LOG = LoggerFactory.getLogger("labyvoice");
    // The version this mod is tested with. Change all three together
    private static final String NAME = "voicechat-fabric-1.21.11-2.6.28.jar", SHA256 = "2db3ebdac7871fff165229ba7eed0c0497791e6accae5d7c79120b410525694a",
            ADDRESS = "https://cdn.modrinth.com/data/9eGKb6K1/versions/uaXPjKjo/" + NAME;

    private enum Result {WAITING, DONE, FAILED, SHOWN}

    private volatile Result result = Result.WAITING;

    @Override
    public void onInitializeClient() {
        if (FabricLoader.getInstance().isModLoaded("voicechat")) {
            new LabyVoice().onInitializeClient();
            return;
        }
        Path jar = Updater.jar();
        if (jar == null) result = Result.FAILED;
        else Thread.ofPlatform().daemon().name("LabyLink download").start(() -> {
            try {
                Updater.download(ADDRESS, SHA256, jar.resolveSibling(NAME));
                LOG.info("Downloaded Simple Voice Chat from Modrinth, it is used the next time the game starts");
                result = Result.DONE;
            } catch (IOException e) {
                LOG.error("Could not download Simple Voice Chat", e);
                result = Result.FAILED;
            } catch (InterruptedException ignored) {
                // the game is closing
            }
        });
        ClientTickEvents.END_CLIENT_TICK.register(mc -> {
            if (result == Result.WAITING || result == Result.SHOWN || !(mc.screen instanceof TitleScreen title)) return;
            mc.setScreen(result == Result.DONE
                    ? new ConfirmScreen(close -> {
                        if (close) mc.stop();
                        else mc.setScreen(title);
                    }, Component.literal("LabyLink is almost ready"), Component.literal("LabyLink needs Simple Voice Chat, so it was downloaded from Modrinth and put in your mods folder. Restart the game to use it."),
                    Component.literal("Close the game"), Component.literal("Later"))
                    : new AlertScreen(() -> mc.setScreen(title), Component.literal("LabyLink needs Simple Voice Chat"),
                    Component.literal("It could not be downloaded. Get Simple Voice Chat for Minecraft 1.21.11 from modrinth.com and put it in your mods folder.")));
            result = Result.SHOWN;
        });
    }
}
