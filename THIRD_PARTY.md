# Fremde Bausteine in Moeat

Jede neue Bibliothek, Schrift oder Datenquelle kommt hier dazu, mit Lizenz und Quelle.

## Daten und Inhalte

| Baustein | Verwendung | Lizenz / Bedingungen |
|---|---|---|
| [TheMealDB](https://www.themealdb.com) | Rund 450 Zutatenfotos in `assets/img/ing`. Die 261 früheren TheMealDB-Rezepte haben seit 09.12.2026 eigene Texte und KI-Gerichtfotos (Zutaten und Mengen sind Fakten). | API-Bedingungen von TheMealDB. Quellenhinweis in der App (Profil, Quellen und Lizenzen). |
| [Bundeslebensmittelschlüssel (BLS) 4.0](https://blsdb.de) | Lebensmittelverzeichnis mit 2.736 Grundlebensmitteln und Nährwerten in `assets/seed/directory.json` (gefiltert: keine Zubereitungen, kein Alkohol, nichts mit Schwein; `Werkzeuge/rezeptdaten/bls-verzeichnis.py`) | CC BY 4.0. Max Rubner-Institut (2025): Bundeslebensmittelschlüssel (BLS), Version 4.0, DOI 10.25826/Data20251217-134202-0. Nennung in der App unter Quellen und Lizenzen. |
| Eiweißreiche Rezepte `me_*` | 100 eigene Rezepte (Sub-Agenten nach Vorgabe, geprüft), `Werkzeuge/rezeptdaten/neu-2026-11-28/` | eigene Inhalte |
| Mos Klassiker | 25 eigene Rezepte (`mo_*`) | eigene Inhalte |
| Wikibooks-Rezepte `wb_*` | 20 Rezepte nach Wikibooks-Kochbuch, umgeschrieben, Quelle im Rezept | CC BY-SA 4.0 |
| Web-Rezepte `web_*` | 17 Gerichte nach Ideen aus dem Internet, eigene Texte, Quell-URL im Rezept | eigene Texte |
| Gerichtfotos `assets/img/meals/ki_*` | KI-erzeugt mit Google Gemini und OpenAI ImageGen | eigene Inhalte |

## Schriften

| Schrift | Datei | Lizenz |
|---|---|---|
| Fraunces | `res/font/fraunces.ttf` | SIL Open Font License 1.1 |

## Bibliotheken (`Code/Android/app/build.gradle.kts`)

| Bibliothek | Zweck | Lizenz |
|---|---|---|
| AndroidX (Core, Activity, Lifecycle, Compose, Material 3, Material Icons Extended, CameraX) | Oberfläche, Kamera | Apache 2.0 |
| Coil (`io.coil-kt:coil-compose`) | Bilder laden | Apache 2.0 |
| kotlinx.serialization | JSON speichern und lesen | Apache 2.0 |

## Externe Dienste

| Dienst | Zweck | Hinweis |
|---|---|---|
| Google Gemini API | optional: Rezeptimport aus Text oder Foto, Kühlschrank-Scan | Nur mit dem eigenen Schlüssel der Nutzerin oder des Nutzers, der nur in der App gespeichert wird. Ohne Schlüssel läuft die App ohne diese Funktionen. |

## Nur als Ideenquelle gelesen, kein Code übernommen

BudgetMeals (Apache 2.0), JFfarrell/pantry und tuyenctbk/PantryPulse (ohne Lizenz).
