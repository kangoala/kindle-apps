# Spielesammlung

Eine App, die alle Spiele aus diesem Repository enthält – eine einzige APK fürs Tablet
(Kindle Fire HDX 7, Android 7.1.2; installierbar ab Android 4.4).

* Spiele nach Kategorien (oder A–Z) sortiert, Kategorie pro Spiel im Detailbild änderbar.
* Detailansicht: eingebaute Version, neueste fertige Version auf GitHub, Stand im Spiele-Code.
* Update: Die App liest `versions.json` aus dem Release `spielesammlung-latest` und bietet
  die neue `Spielesammlung.apk` zum Installieren an (braucht ein öffentliches Repository).

## So entsteht die APK

1. `games.txt` sagt, welches Spiel aus welchem Branch kommt.
2. `tools/fetch_games.sh` holt den Code nach `gamesrc/`.
3. `tools/sync_games.py` macht aus jedem Spiel ein Bibliotheks-Modul in `gen/<spiel>/`:
   Java-Code unverändert, Ressourcen mit Spielnamen davor (keine Überschneidungen),
   kein eigenes Startsymbol. Dazu `GameCatalog.java` und `versions.json`.
4. Gradle baut alles zusammen; der Workflow `.github/workflows/spielesammlung.yml`
   legt APK und `versions.json` im Release `spielesammlung-latest` ab.

Jedes Spiel behält Paket, Klassen, WLAN-Port, NSD-Typ und Spielstand-Datei der Einzel-App.
Ein neues Spiel kommt dazu, indem man eine Zeile in `games.txt` ergänzt.

## Neue Android-Versionen

Die Sammlung hat `targetSdk 34` (Android 14) und läuft von Android 4.4 bis 15 (getestet im Emulator: 4.4, 7.1, 14, 15).
Wo ein eingebautes Programm etwas für neue Android-Versionen braucht, das es selbst noch nicht hat,
passt `patches/<ordner>.py` die Kopie beim Bauen an (zurzeit nur das Trainingsbuch: Hintergrund-Dienst,
USB-Erlaubnis, Bluetooth-Erlaubnisse, Download-Ordner, Updates nur über die Sammlung).
