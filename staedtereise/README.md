# Städtereise (Android, für Kindle Fire HDX 7 / LineageOS 14.1 / Android 7.1.2)

Reisespiel quer durch Deutschland für 2–6 Spieler – an einem Tablet oder über WLAN mit mehreren Tablets.
Eigene Umsetzung mit eigenem Namen, eigener Karte (echte Städte, Strecken selbst erzeugt) und eigenen Grafiken.

## Spielidee
- 88 echte Städte in 6 farbigen Gebieten, verbunden über Strecken mit kleinen Zwischenfeldern
- Jeder bekommt eine Heimatstadt und 3–8 Zielstädte (möglichst aus verschiedenen Gebieten)
- Würfeln, grün markiertes Feld antippen; volle Augenzahl, nicht umkehren;
  in eigener offener Zielstadt (und am Ende zu Hause) darf man vorher anhalten
- Flughäfen (abschaltbar): statt würfeln von Flughafen zu Flughafen fliegen
- Optionen: Bei 6 nochmal, Zielkarten verdeckt, Spielende beim Ersten oder alle Plätze
- WLAN: ein Tablet eröffnet, die anderen treten bei; jeder sieht nur seine eigenen Zielkarten
- Gemischt: an jedem Tablet (Gastgeber und Beitretende) können mehrere Spieler sitzen (höchstens 6 insgesamt)
- Computer-Mitspieler wählbar („gemütlich“ oder „schlau“), auch im WLAN-Spiel (Gastgeber fügt sie hinzu)
- Spiele an einem Tablet werden automatisch gespeichert („Weiterspielen“)

## Bauen
Die APK baut GitHub Actions (`.github/workflows/staedtereise.yml`), danach Logik-Test (`tools/SimTest.java`)
und Emulator-Test (Android 7.1) mit Test-Mitspieler über das Netzwerk (`tools/JoinBot.java`).
Download: Release `staedtereise-latest`, Bildschirmfotos: Release `staedtereise-screens`.

Das Höhen-Hintergrundbild (`res/drawable-nodpi/relief.jpg`) erzeugt `python3 tools/gen_relief.py <datei.jpg>` aus freien Höhendaten (Terrarium-Kacheln, AWS Open Data); braucht numpy und Pillow.

Die Karte wird mit `python3 tools/gen_map.py app/src/main/java/de/bb6/staedtereise/game/MapData.java vorschau.png` erzeugt (braucht Pillow).

Aufbau des Codes:
- `game/` – Karte (`MapData`, `Board`), Regeln (`Engine`), Einstellungen (`Config`), ohne Android-Code
- `net/` – WLAN-Spiel (Gastgeber/Beitreten, automatische Suche)
- `ui/` – Kartenansicht mit Zoom, Würfel, Spielbildschirm
- `MainActivity` – Bildschirme (Start, Vorauswahl, Lobby, Beitreten, Spiel, Regeln)

## Quizfragen (ab 1.5)

`app/src/main/assets/fragen.txt` enthält 880 Fragen (10 je Stadt), eine pro Zeile:
`Stadt|Frage|richtige Antwort|falsch|falsch|falsch`. Die Antworten werden im Spiel gemischt.
Endet ein Zug in einer eigenen Zielstadt, kommt eine zufällige (möglichst noch nicht gestellte) Frage;
falsch = eine Runde aussetzen. SimTest prüft, dass jede Stadt genau 10 Fragen hat.
