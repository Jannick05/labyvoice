# LabyLink

An add-on for [Simple Voice Chat](https://modrinth.com/mod/simple-voice-chat) that lets you talk to LabyMod users without running LabyMod yourself. For Fabric and Minecraft 1.21.11. It was called LabyVoice up to version 1.7.0.

1. Download `labylink-mc1.21.11-<version>.jar` from [Releases](https://github.com/Jannick05/labyvoice/releases) and put it in `mods` together with Fabric API. If Simple Voice Chat is not there, LabyLink downloads version 2.6.28 from its official page on Modrinth the first time and asks you to restart the game; your own copy, 2.6 or newer, works too. Remove the old LabyVoice file; your settings are kept.
2. LabyMod has to be installed on the computer, because the mod loads `voicechat.jar` from there. Otherwise put that file at `<game folder>/labyvoice/voicechat.jar`.
3. Open Simple Voice Chat's menu (V, unless you changed the key) and finish its setup. Until then the sound is off.

## Voice chat

- Microphone, speakers, push to talk and the volume of each player are set in Simple Voice Chat's menu.
- When you or someone nearby talks, the name and head are shown with a green ring, yourself at the top. Open the chat (T) and click a player in the box to change their volume. While the chat is open, players stay in the box for 30 seconds after they have talked.
- Press `LabyLink settings` in Simple Voice Chat's menu to move the box and to choose how far away you can hear LabyMod users (8-100 blocks; full volume for the first half of the way, as in LabyMod). The range only changes what you hear, and the server still has to show you the player.
- In the player list (Tab), a speaker to the right marks those who have voice chat on: grey when quiet, green with sound waves when talking. The same icons are beside the name tags instead of Simple Voice Chat's own, with a red cross for those who have turned voice chat off. LabyMod only tells about players nearby, so other LabyMod users get no icon.
- Players who are muted have a cross over a coloured speaker: red when LabyMod has muted them everywhere, gold when the server you play on has. The list with volumes says it in words. As in LabyMod you do not hear them, unless they are your LabyMod friend and online.
- Servers only send their mutes to LabyMod users, so LabyLink tells every server you join that you use LabyMod. The server may then also send things that only LabyMod can show.
- The box and the icons are hidden together with Simple Voice Chat's own icons.
- While the chat or another menu is open, your microphone is off, also on servers with Simple Voice Chat.
- On servers with Simple Voice Chat, the voice chat in LabyLink pauses. Groups and recording do not work with LabyMod users.

## LabyMod friends

Press U (can be changed under Controls, Multiplayer) to see your LabyMod friend list. Click a friend to read and write; scroll up for older messages. New messages are shown at the top right, above the widgets of other mods. It works on all servers and in singleplayer.

- LabyMod has to be installed and started once, because the files `labyconnect-client` and `labyconnect-protocol` are loaded from `%APPDATA%/LabyMod`.
- The mod logs in with your Minecraft account when the game starts, so your friends see you as online. They also see the address of the server you play on. Turn that off with `Share server` at the bottom of the friend list.
- The server a friend plays on is below the name. Hold the mouse over the head to see whether the friend is in the client, the launcher, the app or on the web.
- Pictures and GIFs are shown in the chat; click to see them large. Send them with `+`, by dragging the file into the window or with Ctrl+V (GIFs up to 15 MB). Pictures are saved again as PNG before they are sent, so the place and camera are not included.
- `Sent` is below your newest message, and `Read` below the last one your friend has read. Your friend can see when you are typing, and the other way around.
- Search for friends at the top of the list. Enter opens the first, and Esc clears the field.
- The list starts with those you have pinned, then those who are online or wrote to you, beginning with the latest chat. Pin a friend with the pin to the right of the name or with a right click.
- The window opens on the chat you last had open. Click the name at the top left to get back to the front page.
- Hold the mouse over a message to react, and click a reaction to add or remove your own.
- You hear a sound for new messages; it follows the volume of the user interface in Minecraft.
- Groups, videos, other files and LabyMod emotes are not shown, and there is no GIF search. Friends are added in LabyMod.

Simple Voice Chat's own menu has the same look as the friend list. Only the drawing is changed; the buttons work as before.

## LabyMod cosmetics

Hats, wings, cloaks, pets and the other LabyMod cosmetics are shown on other players and on yourself. Each has its own switch under `LabyLink settings` in Simple Voice Chat's menu.

- LabyMod has to be installed and started once, because the `labylib` files are loaded from `%APPDATA%/LabyMod`.
- To find out what someone wears, the mod sends the UUID of each player within 48 blocks, and your own, to laby.net, and downloads the models and pictures from labymod.net. With a switch off, those players are not looked up.
- You see your own cosmetics in third person and in the inventory. Buy and choose them in LabyMod or on laby.net; changes are shown within five minutes.
- As in LabyMod, players far away show fewer of them: the first one on the head, body, arms and legs is always there, the second goes after 16 blocks, and the next ones sooner.
- Pets walk straight to their owner, also through walls. Name tags on pets, particles, cosmetics on your arm in first person, moving clock hands and items held by cosmetics are not shown.

## Updates

The mod updates itself from version 1.8.0. When the game starts it asks GitHub for a newer version, and when you close the game the old file in `mods` is replaced. Turn it off with `autoUpdate=false` in `config/labyvoice.properties` while the game is closed.

## Building

`gradlew build` with JDK 25 and LabyMod installed. Test in the game: `gradlew runClientGameTest`.

Unofficial and not approved by LabyMod or Simple Voice Chat. Do not share `voicechat.jar`, it belongs to LabyMod. Simple Voice Chat is made by Max Henkel and is not part of this file.
