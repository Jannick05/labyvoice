package labyvoice;

import de.maxhenkel.voicechat.VoicechatClient;
import de.maxhenkel.voicechat.voice.client.ClientManager;
import de.maxhenkel.voicechat.voice.client.ClientPlayerStateManager;
import de.maxhenkel.voicechat.voice.client.ClientVoicechat;
import de.maxhenkel.voicechat.voice.common.PlayerState;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FontDescription;
import net.minecraft.network.chat.Style;
import net.minecraft.resources.Identifier;

import java.util.Map;
import java.util.UUID;

/** The speaker at the right edge of the player list: gray with voice chat on, green with sound waves while talking. With a cross for the muted: red by LabyMod, gold by the server. */
public final class TabIcon {
    private static final Style FONT = Style.EMPTY.withItalic(false).withBold(false).withShadowColor(0)
            .withFont(new FontDescription.Resource(Identifier.fromNamespaceAndPath("labyvoice", "icons")));
    // The colors are in the picture. All are equally wide, so the list does not move when someone starts talking
    private static final Component ON = Component.literal("\ue000").setStyle(FONT.withColor(0xFFFFFF));
    static final Component TALKING = Component.literal("\ue001").setStyle(FONT.withColor(0xFFFFFF));
    private static final Map<Mutes.By, Component> MUTED = Map.of(Mutes.By.LABYMOD, Component.literal("\ue002").setStyle(FONT.withColor(0xFFFFFF)),
            Mutes.By.SERVER, Component.literal("\ue003").setStyle(FONT.withColor(0xFFFFFF)));

    /** Fills up behind the name, so the icons of all names in the list end up below each other. */
    public static Component add(UUID player, Component name, int widestName) {
        ClientVoicechat client = ClientManager.getClient();
        if (client == null || VoicechatClient.CLIENT_CONFIG.hideIcons.get() || !hasVoice(player)) return name;
        Mutes.By muted = Mutes.by(player);
        int gap = Math.clamp(widestName - Minecraft.getInstance().font.width(name), 0, 250) + 5;
        StringBuilder spaces = new StringBuilder();
        for (int bit = 0; bit < 8; bit++) {
            if ((gap >> bit & 1) == 1) spaces.append((char) (0xe010 + bit)); // a space of 2^bit pixels
        }
        return Component.empty().append(name).append(Component.literal(spaces.toString()).setStyle(FONT)).append(muted != null ? MUTED.get(muted) : client.getTalkCache().isTalking(player) ? TALKING : ON);
    }

    public static boolean hasVoice(UUID player) {
        ClientPlayerStateManager states = ClientManager.getPlayerStateManager();
        if (player.equals(states.getOwnID())) return !states.isDisconnected() && !states.isDisabled();
        PlayerState state = states.getState(player);
        return state != null && !state.isDisconnected() && !state.isDisabled();
    }
}
