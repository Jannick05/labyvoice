package labyvoice;

import de.maxhenkel.voicechat.voice.common.PlayerState;

import java.util.Map;
import java.util.UUID;

/** Added to Simple Voice Chat's player list, so LabyMod users show up in its volume screen. */
public interface PlayerStates {
    Map<UUID, PlayerState> labyvoice$states();
}
