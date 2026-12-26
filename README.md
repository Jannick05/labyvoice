# LabyLink

Hed LabyVoice til og med 1.7.0.

Tillæg til [Simple Voice Chat](https://modrinth.com/mod/simple-voice-chat), så du kan tale med LabyMod-brugere uden selv at køre LabyMod.

| Minecraft | Jar |
|---|---|
| 1.21.11 | `labylink-mc1.21.11-1.8.0.jar` |
| 26.1 - 26.2 | `labylink-mc26.1-1.8.0.jar` |
| 26.3 og nyere | `labylink-mc26.4.1-1.8.0.jar` |

1. Læg den rigtige jar i `mods` sammen med Fabric API og Simple Voice Chat 2.6 eller nyere. Fjern den gamle LabyVoice-fil; dine indstillinger følger med.
2. LabyMod skal være installeret på maskinen, fordi modden henter `voicechat.jar` derfra. Ellers læg filen i `<spilmappe>/labyvoice/voicechat.jar`.
3. Åbn Simple Voice Chats menu (V, hvis du ikke har ændret tasten), og gennemfør Simple Voice Chats opsætning. Før det er gjort, er lyden slået fra.

Mikrofon, højttaler, tale-tast og lydstyrke pr. spiller indstilles i Simple Voice Chats menu.
Når du selv eller nogen i nærheden taler, vises navn og hoved med en grøn ring, dig selv øverst. Åbn chatten (T), og klik på en person i boksen for at skrue op eller ned for dem; mens chatten er åben, bliver folk stående i 30 sekunder, efter de har talt. Åbn Simple Voice Chats menu, og tryk `LabyLink: widget and range` for at trække boksen på plads og vælge, hvor langt væk du kan høre LabyMod-brugere (8-100 blokke; fuld styrke den første halvdel af vejen, som i LabyMod). Rækkevidden ændrer kun, hvad du selv hører, og serveren skal stadig vise dig spilleren. I spillerlisten (Tab) står en højttaler til højre ud for dem, der har voicechat på: grå, når de er stille, og grøn med lydbølger, når de taler. De samme ikoner står ved navneskiltet over spillerne i stedet for Simple Voice Chats egne, med et rødt kryds hos dem, der har slået voicechat fra. LabyMod oplyser kun om spillere i nærheden, så andre LabyMod-brugere får intet ikon. Boksen og ikonerne skjules sammen med Simple Voice Chats egne ikoner.

Mens chatten eller en anden menu er åben, er din mikrofon slået fra, også på servere med Simple Voice Chat.

## LabyMod-venner (kun 1.21.11)

Tryk U (kan ændres under Controls, Multiplayer) for at se din venneliste fra LabyMod i et vindue i samme stil som Smaragd. Klik på en ven for at læse og skrive; rul op for ældre beskeder. Når en ven skriver, vises beskeden øverst til højre, oven på widgets fra andre mods. Det virker på alle servere og i singleplayer.

- Kræver, at LabyMod er installeret og har været startet en gang, fordi filerne `labyconnect-client` og `labyconnect-protocol` hentes fra `%APPDATA%/LabyMod`.
- Modden logger ind med din Minecraft-konto, når spillet starter, så dine venner ser dig som online. De ser også adressen på den server, du spiller på. Slå det fra med `Del server` nederst i vennelisten.
- Serveren, en ven spiller på, står under navnet. Hold musen over hovedet for at se, om vennen er i client, launcher, app eller på web.
- Billeder og GIF'er vises i chatten; klik for at se dem stort. Send dem med `+` eller ved at trække filen ind i vinduet eller med Ctrl+V (GIF'er højst 15 MB). Billeder gemmes om som PNG, før de sendes, så sted og kamera ikke følger med.
- Vennerne vises som 3D-figurer, og himlen følger klokken hos dig. Du får en lyd ved nye beskeder; den følger lydstyrken for brugerfladen i Minecraft.
- Når du skriver, kan din ven se "skriver...", ligesom i LabyMod, og omvendt.
- Søg efter venner øverst i listen. Enter åbner den første, og Esc rydder feltet.
- Listen viser først dem, du har fastgjort, så dem der er online eller har skrevet til dig, begyndende med den seneste chat. Fastgør en ven med nålen til højre for navnet eller med et højreklik.
- Under din nyeste besked står der `Sendt`, og `Læst` under den sidste, din ven har læst.
- Vinduet åbner på den chat, du sidst havde fremme. Klik på navnet øverst til venstre for at komme tilbage til forsiden.
- Hold musen over en besked for at reagere, og klik på en reaktion for at tilføje eller fjerne din egen.
- Grupper, videoer, andre filer og LabyMod-emotes vises ikke, og der er ingen GIF-søgning. Venner tilføjes i LabyMod.

## Andet

I 1.21.11 har Simple Voice Chats egen menu samme udseende som vennelisten. Kun tegningen er ændret; knapperne virker som før.

På servere med Simple Voice Chat holder stemmechatten i LabyLink pause. Grupper og optagelse virker ikke med LabyMod-brugere.

Jar-filerne ligger under [Releases](https://github.com/Jannick05/labyvoice/releases).

Modden opdaterer sig selv fra version 1.8.0: Når spillet starter, spørger den GitHub efter en nyere version, og når du lukker spillet, bliver den gamle fil i `mods` skiftet ud. Slå det fra med `autoUpdate=false` i `config/labyvoice.properties`, mens spillet er lukket.

Byg: `gradlew -Pmc=26.4.1 build` med JDK 25 (`1.21.11`, `26.1` og `26.4.1` giver de tre jar-filer).
Test i spillet: `gradlew -Pmc=26.4.1 runClientGameTest`.

Uofficiel og ikke godkendt af LabyMod eller Simple Voice Chat. Del ikke `voicechat.jar`, den tilhører LabyMod.
