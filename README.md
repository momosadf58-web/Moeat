<p align="center">
  <img src="docs/moeat-symbol.svg" width="112" alt="Moeat-Symbol">
</p>

<h1 align="center">Moeat · مطبخي</h1>

<p align="center">
  <b>Dein Wochen-Essensplaner für Android. Eiweißreich, ehrlich gerechnet und ohne Konto.</b>
</p>

<p align="center">
  <a href="https://github.com/momosadf58-web/Moeat/releases/latest"><b>⬇ APK herunterladen</b></a>
  ·
  <a href="#installieren">Installieren</a>
  ·
  <a href="#funktionen">Funktionen</a>
  ·
  <a href="#selbst-bauen">Selbst bauen</a>
</p>

<p align="center">
  <img src="docs/screenshots/woche.png" width="250" alt="Wochenplan">
  &nbsp;
  <img src="docs/screenshots/rezept.png" width="250" alt="Rezept mit Eiweißquote">
  &nbsp;
  <img src="docs/screenshots/einkauf.png" width="250" alt="Einkaufsliste mit Packungen">
</p>

---

## Was Moeat macht

Moeat plant deine Woche: Frühstück, Mittag, Abend und Snack. Die Gerichte passen zu deinem Kalorienziel, deinem Eiweißziel und deinem Budget. Aus dem Plan wird eine Einkaufsliste mit Packungen und geschätzten Discounter-Preisen.

- **Kein Konto, kein Abo, kein Tracking.** Deine Daten bleiben auf dem Handy.
- **Echte Kalorien.** Moeat rechnet jeden Wert aus den Zutaten (Menge × Wert je 100 g, BLS 4.0). Nichts ist geschätzt.
- **Goldene Eiweißregel.** Höchstens 10 kcal je Gramm Eiweiß. Lieblingsgerichte dürfen bis 14.
- **Kein Schweinefleisch.** Nie, auch nicht im Import.

## Funktionen

| | |
|---|---|
| **Woche** | Plan auf Knopfdruck, Gerichte tauschen, Meal-Prep über mehrere Tage, Kalorien- und Eiweißbalken je Tag |
| **Zuhause** | Vorrat mit Mengen, Schnellwahl mit 30 Zutaten, „Was kann ich kochen?“ |
| **Einkauf** | Liste nach Gängen, Packung fett, Bedarf und Rest darunter, Preis als Schätzung, Marktvergleich |
| **Kochbuch** | 755 Rezepte mit Bild, Suche, Filter nach Küche und Ernährung, eigene Sammlungen |
| **Rezept** | Portionen umrechnen, Zutaten abhaken, Kochmodus mit großen Schritten und Timer |
| **Profil** | Körperdaten und Bedarf (Mifflin-St Jeor), Ziele in Gramm, Essensfenster, Märkte, Abneigungen |
| **KI (optional)** | Rezeptimport aus Link, Text oder Foto und Kühlschrank-Scan mit deinem eigenen Gemini-Schlüssel |

## Installieren

1. Öffne auf dem Handy die Seite [Releases](https://github.com/momosadf58-web/Moeat/releases/latest).
2. Lade die neueste `Moeat-x.y.z.apk` herunter.
3. Öffne die Datei. Android fragt einmal, ob der Browser Apps installieren darf. Erlaube das.
4. Warnt Play Protect, tippe auf „Trotzdem installieren“. Die App kommt nicht aus dem Play Store.
5. Tippe auf „Installieren“. Beim ersten Start führt dich Moeat in 10 Schritten durch die Einrichtung.

Ein Update installierst du über die alte Version. Deine Daten bleiben dabei erhalten.

Voraussetzung: Android 8.0 oder neuer.

## Selbst bauen

Du brauchst JDK 17 und das Android SDK 35. Lege in `Code/Android/` eine `local.properties` mit `sdk.dir=...` an. Dann:

```powershell
cd Code/Android
.\gradlew.bat testDebugUnitTest
.\gradlew.bat assembleDebug
```

Unter Windows baut `Werkzeuge/Build.ps1` nach `%LOCALAPPDATA%\Moeat` (`-Target Tests`, `-Target Debug` oder `-Target Release`). Ein Release wird nur signiert, wenn `%LOCALAPPDATA%\Moeat\Schluessel\signing.properties` existiert.

## Aufbau

| Was | Wo |
|---|---|
| Android-App | `Code/Android` (Kotlin, Jetpack Compose, Paket `de.mo.moeat`) |
| Gestaltung | [DESIGN.md](Code/Android/DESIGN.md) |
| Lizenzen und Quellen | [THIRD_PARTY.md](THIRD_PARTY.md) |

## Quellen

- Nährwerte: Bundeslebensmittelschlüssel (BLS) 4.0, Max Rubner-Institut, CC BY 4.0
- Gerichtfotos: KI-erzeugt (Google Gemini und OpenAI)
- Zutatenfotos: zum Teil [TheMealDB](https://www.themealdb.com)
- Wikibooks-Rezepte: CC BY-SA, Quelle im Rezept
- Schrift Fraunces: SIL Open Font License

## Lizenz

Der Code steht unter der [MIT-Lizenz](LICENSE). Daten, Bilder und Schriften von anderen behalten ihre eigene Lizenz (siehe [THIRD_PARTY.md](THIRD_PARTY.md)).

Preise sind Schätzungen. Moeat ist ein privates Projekt und nicht im App-Store.
