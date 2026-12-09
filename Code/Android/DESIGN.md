# Moeat – Gestaltung

Diese Datei ist die einzige Quelle für Aussehen, Farben, Schrift, Formen, Bewegung und Texte. `SPEZIFIKATION.md` beschreibt nur Funktionen und verweist hierher. Bei Widerspruch gilt diese Datei. Umgesetzt ist sie unter `app/src/main/java/de/mo/moeat/`: vor allem in `ui/Theme.kt` (Farben, Schrift, Radien), `ui/Components.kt` (gemeinsame Bausteine) und `ui/WeekScreen.kt` (Sufra), dazu `ui/RecipeScreen.kt` (Rezeptkopf, Beispielbild), `ui/ShoppingScreen.kt` (Budgetfarben), `ui/ImportScreen.kt` (Kamera) und `MainActivity.kt` (Navigation).

## Ziel und Abgrenzung

Moeat ist dunkel, ruhig und arabisch-deutsch: warme Farbwelt, Serif-Titel, Kalligrafie-Schriftzug.

Ziele:
- Die App hat eine eigene, wiedererkennbare Farbwelt mit Serif-Titeln und Kalligrafie-Schriftzug.
- Die Essensfotos tragen die Farbe. Alles um sie herum bleibt zurückhaltend.
- Die App ist nur deutsch (Mo, 28.11.2026). Hinweise zu Englisch und Arabisch unten gelten nicht mehr.

Nicht gewollt:
- Hellgrün auf Weiß, Verkaufsseiten, Abo- oder Bewertungsaufrufe.
- Emojis, Glitzer, Konfetti, Farbverläufe, Leuchteffekte.
- Material-You-Farben aus dem Hintergrundbild. Jede Material-Rolle ist fest gesetzt, damit kein Standard-Lila durchrutscht.

## Die Sufra (Wochenraster)

Farbnamen wie `Kohle`, `Fladen`, `Salbei` und `Asche` sind unter [Farben](#farben) erklärt, die Kontrastregeln ebenda. Nur ein Element darf auffallen. Die Woche ist eine **Sufra**, ein gedeckter Tisch,. Sie ist nicht einklappbar. Ihre Spalten sind die in den Einstellungen aktiven Mahlzeiten plus jede Mahlzeit, die in dieser Woche schon geplant ist. Gibt es keine solche Spalte, fehlt sie.

- **Aufbau:** Zeilen sind Tage (Mo bis So), Spalten die Mahlzeiten wie oben beschrieben. Links eine Tagesspalte mit Kürzel und Datum, 52 dp breit. Auf Arabisch ist sie 76 dp breit, weil es dort keine üblichen Kurzformen gibt und die vollen Tagesnamen stehen. Passt ein Name trotzdem nicht, endet er mit Auslassungspunkten. Andere Tage stehen in Asche. Heute steht in Leinen und fett, der gewählte Tag fett. Der gewählte Tag steht zusätzlich in `Salbei` und liegt auf einer Zeile in `Kohle` mit 12 dp Radius.
- **Wochenseite von oben:** Schriftzug, rechts „Zu heute“, sobald ein anderer Tag gewählt ist. Darunter „Als Nächstes“: das früheste ungekochte Gericht von heute, dessen übliche Uhrzeit (8, 12, 15, 18 Uhr) höchstens zwei Stunden vorbei ist, als Karte mit breitem Foto (Seitenverhältnis 2,4 : 1, ohne Foto nur Text), Mahlzeit in `Salbei`, Titel in Fraunces 22 sp, Minuten und kcal. Gibt es keins, fehlt die Karte. Dann Kalenderwoche mit Datumsbereich und den Pfeilen rechts, direkt darunter die Sufra. Danach der gewählte Tag mit Fastenfenster als Nebentext und seinen Mahlzeiten in Uhrzeit-Reihenfolge. Das Foto der Karte ist Inhalt, nicht Schmuck. Die Sufra bleibt das Element, das die Seite trägt.
- **Spaltenköpfe:** Name der Mahlzeit, höchstens zwei Zeilen mit Silbentrennung.
- **Teller:** jedes Gericht als kreisrundes Foto, höchstens 56 dp und immer quadratisch. Ist eine Spalte schmaler, wird der Teller kleiner, bleibt aber rund. Dünner Rand in `Fladen`.
- **Ohne Foto:** Teller und Vorschaubilder zeigen einen Linienteller statt eines Platzhalterbilds: zwei konzentrische Kreise, 1,5 dp, Asche mit 75 % Deckkraft. Der Rezeptkopf entfällt ohne Foto, die Seite beginnt mit dem Titel. Lädt ein vorhandenes Foto nicht, steht dort ebenfalls der Linienteller.
- **Beispielbilder:** Die Fotos von Mos Klassikern zeigen ähnliche Gerichte. Im Rezeptkopf steht unten am Ende „Beispielbild“ (12 sp, weiß auf der Foto-Abdeckung, 8 dp Radius, 16 dp vom Rand).
- **Leerer Platz:** gestrichelter Kreis in Asche mit 75 % Deckkraft und einem „+“ in `Salbei`.
- **Meal-Prep:** Eine feine Safranlinie (2 dp breit, `Safran`) verbindet einen Teller mit dem Teller derselben Mahlzeit am direkt folgenden Tag. Liegt ein Tag dazwischen, gibt es keine Linie. Der Reste-Teller zeigt dann den Ring.
- **Reste-Teller:** Ein echtes Foto wird auf 70 % Deckkraft gesetzt, ein Linienteller nicht, damit er bei 3 : 1 bleibt. Unten am Ende sitzt ein Ring (2 dp Rand in `Salbei`) auf einer kleinen Scheibe in `Kohle` (13 dp), damit er auf jedem Foto sichtbar ist.
- **Bedienung:** Antippen der Tageszeile oder der Tagesspalte wählt den Tag. Antippen eines Tellers öffnet das Rezept, langes Drücken öffnet Tauschen. Antippen eines leeren Platzes fügt ein Gericht hinzu. Weil langes Drücken schwer zu entdecken ist, hat jede Mahlzeitenkarte unter der Sufra einen Tauschen-Knopf (Icon `SwapHoriz` in `Salbei` mit der Beschriftung „Tauschen“ für Screenreader).

## Farben

Dunkel ist der Ausgangspunkt der Marke. Die App folgt der Systemeinstellung: Ist das Handy dunkel oder nicht festgelegt, ist Moeat dunkel. Steht das System auf hell, folgt Moeat. Einen Schalter in der App gibt es nicht.

| Name | Dunkel | Hell | Text darauf (dunkel / hell) | Material-Rolle | Rolle |
|---|---|---|---|---|---|
| Nacht | `#121413` | `#F4EFE6` | Leinen | `background` | Hintergrund |
| Kohle | `#1B1E1C` | `#FFFDF8` | Leinen | `surface`, `surfaceContainer` | Flächen, Karten |
| Fladen | `#2A2E2B` | `#E8E1D4` | Leinen | `surfaceVariant`, `surfaceContainerHigh`, `outlineVariant` | erhabene Flächen, Ränder, Chips |
| Leinen | `#ECE6DA` | `#1F2320` | – | `onBackground`, `onSurface` | Text |
| Asche | `#A8A69E` | `#5E625B` | – | `onSurfaceVariant`, `outline` | Nebentext |
| Salbei | `#AFC9A0` | `#3E5A3E` | `#173018` / Weiß | `primary`, `secondary` | Aktionen, „im Budget“, Daumen hoch |
| Safran | `#D9A441` | `#8F5A1E` | `#2E2008` / Weiß | `tertiary` | nur Budgetzahl (auch Status „knapp“), Favorit, Meal-Prep-Linie (im Code über `LocalSaffron`) |
| Granatapfel | `#E08A6D` | `#A23B2F` | `#33180E` / Weiß | `error` | über Budget, Fehler, Löschen, Daumen runter |

- **Auswahl:** Gewählte Chips und die Tageskreise in Einrichtung und Profil sind mit dem Salbei des aktuellen Modus gefüllt, dunkel `#AFC9A0` mit `#173018`, hell `#3E5A3E` mit Weiß. Die Füllung hebt sich so in beiden Modi deutlich ab (10,3 und 6,7 : 1 zum Hintergrund). Der gewählte Tag in der Sufra ist anders gelöst, siehe dort.
- **Kontrast:** Alle Textfarben (Leinen, Asche, Salbei, Safran, Granatapfel) wurden auf allen drei Flächen (Nacht, Kohle, Fladen) nachgerechnet. Dunkel liegt das schwächste Paar bei 5,3 : 1 (Granatapfel auf Fladen). Hell liegt alles über 4,5 : 1 bis auf Safran auf Fladen (4,4 : 1). Safran-Text steht deshalb nur auf Nacht oder Kohle.
- **Linien mit Bedeutung** (Linienteller, leerer Platz) erreichen mindestens 3 : 1 zur Fläche: Asche mit 75 % Deckkraft liegt dunkel bei 4,5 (auf Kohle) und 4,8 (auf Nacht), hell bei 3,3 (auf Nacht) und 3,5 (auf Kohle). Ränder in `Fladen` sind nur Schmuck, etwa der Rand um ein Foto oder um einen nicht gewählten Chip, dessen Text die Auswahl trägt.
- **Farbe nie allein:** „im Budget“ und „über Budget“ stehen immer auch als Text da („ca. 3,20 € unter deinem Budget“).
- **Budget hat vier Zustände**, jeweils mit Text: „Noch Luft“ und „Im Budget“ in `Salbei`, „Knapp“ in `Safran`, „Drüber“ in `Granatapfel`.
- **Navigation unten:** Fläche `Kohle`, der gewählte Eintrag liegt auf einer Pille in `Fladen`.
- **Kalorienbalken:** Füllung in `Salbei`, über dem Ziel in `Granatapfel`, Spur in `surfaceContainerHighest` (eine Stufe über Fladen).
- **Hinzufügen-Karten** („Snack hinzufügen“, „Beilage oder Extra hinzufügen“): gestrichelter Rand in Asche, „+“ in `Salbei`, Text in Leinen.
- **Weitere Farben:** Container- und Abstufungsfarben (`primaryContainer`, `surfaceContainerLow` und so weiter) sind Mischungen aus dieser Palette und stehen in `Theme.kt`. Feste Ausnahmen:
  - Chip- und Stepper-Ränder im Dunkelmodus in `#3A3F3B` (zwischen Fladen und Asche, `Components.kt`). Im Hellmodus haben Chips einen Rand in Fladen, Stepper in Asche.
  - **Foto-Abdeckung:** Text über Fotos und dem Kamerabild steht auf Schwarz mit 55 % Deckkraft, in Weiß. Fehler auf der Kamera in dunklem Granatapfel, der Auslöser ist gesperrt grau (`Color.Gray`). Das gilt in beiden Modi, weil der Untergrund ein Bild ist.

  Darüber hinaus kommen keine Farben dazu.

## Schrift

- **Fraunces** (OFL, `res/font/fraunces.ttf`, eine variable Datei) für Bildschirmtitel, Rezepttitel, Kartentitel und große Zahlen. Größen: 32, 28, 22, 18 und 16 sp, der große Schriftzug auf dem Startbildschirm 44 sp. Über 18 sp Gewicht 520 mit `opsz` 72, bis 18 sp Gewicht 480 mit `opsz` 24. Immer `SOFT` 50 und `WONK` 0, denn die Datei steht ohne Vorgabe auf Gewicht 900 und `WONK` 1. Zeilenhöhe 1,25, keine automatische Silbentrennung (sie trennte unschön, etwa „Lin-sen“), Zeilenumbruch für Überschriften (`LineBreak.Heading`).
- **Systemschrift** (`FontFamily.Default`, auf dem S24 die Samsung-Systemschrift) für alles andere: 16 sp Fließtext, 14 sp Nebentext, 12 sp Kleinst. Zeilenhöhe 1,4.
- **Arabisch:** Fraunces hat keine arabischen Zeichen. Titel und Text nutzen die arabische Systemschrift, alle Größen +1 sp. Oben in der App steht nur „Moeat“ in Fraunces (Mo, 27.11.2026). Das Arabische lebt im App-Symbol weiter: Das „م“ (Mim) von مطبخي ist dort als Löffel gezeichnet.
- **Keine** Großbuchstaben-Labels, keine Punkt-Ketten („A · B · C“), keine Pfeile in Knopftexten. Meta-Zeilen sind Aufzählungen mit Komma: „Abendessen, 25 Min, 540 kcal“. In knappen Karten steht „Min“, in Rezeptlisten mit mehr Platz „Minuten“.

## Formen und Raum

- Raster 4 dp, bevorzugt Vielfache von 8. Seitenrand 20 dp. Abschnitte einer Seite stehen 24 dp auseinander, im Rezept 20 dp, in Bottom Sheets 16 dp. Elemente in einer Karte 8 oder 12 dp, eng zusammengehörige Zeilen (Titel und Meta-Zeile) 2 dp. Feine Zeichnungen in der Sufra (Meal-Prep-Linie 2 × 6 dp) sind bewusst kleiner.
- Radien nach Hierarchie: Teller kreisrund, Rezeptkopf-Foto unten 28 dp, Bottom Sheets oben 28 dp, Karten 20 dp, Vorschaubilder und Tageszeilen 12 dp, kleine Bildbeschriftungen 8 dp, Chips und Knöpfe als Pillen. Textfelder, Menüs, Dialoge und Snackbars behalten die Material-3-Radien.
- Keine Schatten auf Karten und Flächen. Tiefe entsteht über Flächenfarben (Nacht < Kohle < Fladen). Im Hellmodus liegen Karten (Kohle) heller als der Hintergrund und Fladen dunkler als beide. Schwebende Material-Bausteine (Menüs, Snackbars) behalten ihren Standardschatten, weil sie über dem Inhalt liegen.
- Tippflächen sind mindestens 48 dp groß, auch wenn das Icon kleiner ist.
- Icons: Material Icons **Outlined** (`Icons.Outlined`, für Richtungen `Icons.AutoMirrored.Outlined`), 24 dp, in Knöpfen 18 dp, der Pfeil zum Öffnen einer Karte 20 dp. Sie haben die Farbe ihres Textes, außer Aktions-Icons wie „+“ und Tauschen in `Salbei`. Küchengeräte und Ernährungsformen als Linien-Icons, nie Emojis. Gefüllte Varianten (`Icons.Filled`) nur für einen eingeschalteten Zustand: Favorit, im Kochbuch, gekocht, Daumen hoch oder runter.

## Bewegung

Bewegung antwortet nur auf Aktionen.

- Öffnet sich ein Bildschirm (Rezept, Kochmodus, Editor), gleitet er aus der Leserichtung herein, ein Fünftel der Breite, mit Einblenden. Zurück gleitet er in die Gegenrichtung (Material „shared axis“, 280 ms, FastOutSlowIn). Auf Arabisch gespiegelt.
- Tabs wechseln mit einer Überblendung von 200 ms.

- Nach dem Planen füllen sich die Teller einmal der Reihe nach, Tag für Tag von oben, 40 ms Versatz pro Tag. Weil Tage Zeilen sind, gilt das auch auf Arabisch.
- Sonst Fade oder Slide in 200 ms. Bottom Sheets nutzen die Federung von Material 3.
- Steht im System „Animationen entfernen“ (`ValueAnimator.areAnimatorsEnabled()` ist falsch), erscheinen die Teller sofort. Die übrigen Übergänge folgen der Systemeinstellung von selbst.

## Texte

- Du-Form, kurze Verben, Satzbau statt Schlagworte.
- Knöpfe sagen, was passiert: „Woche planen“, „Auf die Liste“, „Tauschen“.
- Fehler sagen, was los ist und was hilft: „Kein Gemini-Schlüssel. Trag ihn im Profil ein.“
- Leere Bildschirme laden zum Handeln ein: „Lass Moeat deine Woche füllen.“ mit dem Knopf „Woche planen“.
- Preise sind immer als Schätzung erkennbar und haben Cent: „ca. 71,42 €“, „Schätzpreise“.

## App-Symbol

Teller von oben (Ring in Leinen, 24 % Deckkraft), darin das arabische „م“ als Löffel in `Salbei`, oben rechts ein Safranbogen wie die Meal-Prep-Linie. Hintergrund `Nacht`. Dazu eine einfarbige Ebene für die Themensymbole ab Android 13 (`res/drawable/ic_launcher_mono.xml`), die auch Benachrichtigungen nutzen.

## Darstellung

Im Profil unter „Darstellung“: „Wie das Handy“ (Standard), „Hell“ oder „Dunkel“. Statusleiste und Navigationsleiste folgen dieser Wahl.

## Zahlen und Daten

- Ziffern sind in allen drei Sprachen lateinisch (0 bis 9). Arabische Bildschirme mischen so nie zwei Ziffernsysteme.
- Deutsch: „1.800 kcal“, „71,42 €“. Englisch: „1,800 kcal“, „€71.42“. Arabisch: arabisches Zahlenformat (`ar-u-nu-latn`) mit lateinischen Ziffern, Euro hinter der Zahl.
- Aufzählungen trennt im Deutschen und Englischen ein Komma, im Arabischen „، “.
- Ein einzelnes Datum mit ausgeschriebenem Wochentag und Monat: „Mittwoch, 25. November“, „Wednesday, 25 November“, arabisch ohne Komma. Der Wochenbereich unter der Kalenderwoche nutzt den kurzen Monat: „23. Nov. – 29. Nov.“.

## Grenzen und Risiken

| Risiko | Umgang |
|---|---|
| Arabische Tagesnamen sind lang. Bei vier Mahlzeiten bleiben auf 360 dp Breite etwa 61 dp je Spalte. | Tagesspalte 76 dp, zu lange Namen enden mit Auslassungspunkten. |
| Große Schrift (130 % und mehr) oder eine vergrößerte Anzeige machen die Sufra eng. | Teller schrumpfen rund mit der Spalte, Tagesnamen kürzen sich. Spaltenköpfe sind zweizeilig. |
| Arabische Titel stehen in der Systemschrift und wirken schlichter als Fraunces. | Ausweg, falls die Samsung-Schrift auf dem S24 nicht reicht: Noto Naskh Arabic (OFL) als eigene Datei mitliefern. |
| Das Startfenster ist sichtbar, bevor Compose zeichnet. | Es nutzt `@color/launch`: hell `#F4EFE6`, im Nachtmodus `#121413` (`values-night`). Ab Android 12 gilt das auch für den System-Startbildschirm (`values-v31`). Ist der Modus gar nicht festgelegt, startet das Fenster hell, die App selbst zeichnet dunkel. |
| Safran als einziges Zeichen für Meal-Prep ist für Farbenblinde schwach. | Die Mahlzeitenkarte sagt es in Worten („Rest von Montag“). Der Ring am Reste-Teller ist ein zusätzlicher Hinweis. |
| Langes Drücken auf Teller wird übersehen. | Sichtbarer Tauschen-Knopf in jeder Mahlzeitenkarte. |
| Ein Material-Baustein, der von sich aus `tertiary` nutzt, färbt Safran an falscher Stelle. | Safran nur über `LocalSaffron` oder bewusst gesetztes `tertiary` verwenden. Bei neuen Bausteinen prüfen. |
| Fotos fehlen oder laden nicht. | Linienteller statt Platzhalterbild, siehe Sufra. |

## Verworfene Wege

| Weg | Warum nicht |
|---|---|
| Material-You-Farben aus dem Hintergrundbild | Die App sähe auf jedem Handy anders aus. Das Standard-Lila würde durchrutschen. |
| Tonpalette aus einer Grundfarbe (Material-Generator) | Ergibt kräftige, gleichförmige Töne. Die festen, warmen Neutraltöne gingen verloren. |
| Tagesstreifen mit einklappbarem Raster | Zwei Ebenen für eine Woche. Die Sufra zeigt alles auf einen Blick und ist das eine Element, das auffallen darf. |
| Karten-Liste pro Tag als Wochenansicht | Wirkt wie jede Listen-App. Die Teller tragen die Fotos als Erkennungszeichen. |
| Nur System-Sans ohne Serif | Wirkt beliebig. Fraunces gibt Ruhe und Wärme. |
| Immer dunkel, unabhängig vom System | Draußen und beim Einkaufen im hellen Laden ist ein heller Bildschirm besser lesbar. Wer das System auf hell stellt, will es meist überall hell. Ein eigener Schalter in der App wäre eine weitere Einstellung ohne Nutzen. |
| Aref Ruqaa auch für arabische Titel | Ruqaa ist eine Handschrift für kurze Wörter. Lange Rezepttitel wären darin schwer zu lesen. Sie bleibt dem Schriftzug vorbehalten. |
| Material Symbols Rounded als Icon-Satz | Bräuchte eine eigene Schriftdatei oder eine weitere Bibliothek. Die mitgelieferten Outlined-Icons haben denselben Linienstil. |
