# LabyVoice

Tillæg til [Simple Voice Chat](https://modrinth.com/mod/simple-voice-chat), så du kan tale med LabyMod-brugere uden selv at køre LabyMod.

| Minecraft | Jar |
|---|---|
| 1.21.11 | `labyvoice-mc1.21.11-1.7.0.jar` |
| 26.1 - 26.2 | `labyvoice-mc26.1-1.7.0.jar` |
| 26.3 og nyere | `labyvoice-mc26.4.1-1.7.0.jar` |

1. Læg den rigtige jar i `mods` sammen med Fabric API og Simple Voice Chat 2.6 eller nyere. Fjern ældre LabyVoice-filer.
2. LabyMod skal være installeret på maskinen, fordi modden henter `voicechat.jar` derfra. Ellers læg filen i `<spilmappe>/labyvoice/voicechat.jar`.
3. Åbn Simple Voice Chats menu (V, hvis du ikke har ændret tasten), og gennemfør Simple Voice Chats opsætning. Før det er gjort, er lyden slået fra.

Mikrofon, højttaler, tale-tast og lydstyrke pr. spiller indstilles i Simple Voice Chats menu.
Når du selv eller nogen i nærheden taler, vises navn og hoved med en grøn ring, dig selv øverst. Åbn chatten (T), og klik på en person i boksen for at skrue op eller ned for dem; mens chatten er åben, bliver folk stående i 30 sekunder, efter de har talt. Åbn Simple Voice Chats menu, og tryk `LabyVoice: widget and range` for at trække boksen på plads og vælge, hvor langt væk du kan høre LabyMod-brugere (8-100 blokke; fuld styrke den første halvdel af vejen, som i LabyMod). Rækkevidden ændrer kun, hvad du selv hører, og serveren skal stadig vise dig spilleren. I spillerlisten (Tab) står en højttaler til højre ud for dem, der har voicechat på: grå, når de er stille, og grøn med lydbølger, når de taler. De samme ikoner står ved navneskiltet over spillerne i stedet for Simple Voice Chats egne, med et rødt kryds hos dem, der har slået voicechat fra. LabyMod oplyser kun om spillere i nærheden, så andre LabyMod-brugere får intet ikon. Boksen og ikonerne skjules sammen med Simple Voice Chats egne ikoner.

Mens chatten eller en anden menu er åben, er din mikrofon slået fra, også på servere med Simple Voice Chat.

På servere med Simple Voice Chat holder LabyVoice pause. Grupper og optagelse virker ikke med LabyMod-brugere.

Jar-filerne ligger under Releases.

Byg: `gradlew -Pmc=26.4.1 build` med JDK 25 (`1.21.11`, `26.1` og `26.4.1` giver de tre jar-filer).
Test i spillet: `gradlew -Pmc=26.4.1 runClientGameTest`.

Uofficiel og ikke godkendt af LabyMod eller Simple Voice Chat. Del ikke `voicechat.jar`, den tilhører LabyMod.
