# Wunderwald (Android, für Kindle Fire HDX 7 / LineageOS 14.1 / Android 7.1.2)

Ein Märchen-Such- und Merkspiel für 2–6 Spieler – an einem Tablet oder mit mehreren Tablets im selben WLAN.
Eigene Umsetzung mit eigenen Namen, eigenem Spielbrett und eigenen Grafiken.

## Spielidee
- 12 Bäume, unter jedem liegt verdeckt ein Schatz (Apfel, Frosch, Krone …)
- Zwei Würfel: Man zieht die Zahl eines Würfels oder die Summe; erreichbare Felder leuchten
- Genau auf einem Baum gelandet: heimlich nachsehen (die anderen schauen weg)
- Pasch: statt zu ziehen unter einen beliebigen Baum schauen (abschaltbar)
- Genau im Schloss angekommen: den Baum mit dem gesuchten Schatz antippen – richtig = Karte gewonnen
- Fremde Figur getroffen: zurück zum Start (abschaltbar)
- Sieg: zuerst 2/3/4/5 Karten – oder „alle“ (meiste Karten)
- Spielstand wird automatisch gespeichert („Weiterspielen“, nur Spiel an einem Tablet)
- WLAN: ein Tablet ist Gastgeber (TCP-Port 47830), die anderen finden es automatisch (NSD) oder per IP-Adresse.
  Jedes Tablet bekommt nur die Schätze geschickt, die es sehen darf. „Neu verbinden“ nach Abbruch.
- Gemischt: An jedem Tablet können mehrere Personen sitzen (auch im WLAN-Spiel).
- Computer-Mitspieler (0–4, Leicht/Mittel/Schlau): merken sich, was sie gesehen haben; „Leicht“ vergisst öfter.
  Im WLAN-Spiel rechnet der Gastgeber für die Computer.

## Bauen
Die APK wird automatisch von GitHub Actions gebaut (`.github/workflows/wunderwald.yml`),
danach im Emulator (Android 7.1) getestet. Download: Release `wunderwald-latest`.

Aufbau des Codes:
- `game/` – Spielbrett (`Board`) und Regeln (`Game`), ohne Android-Code
- `net/` – WLAN (Gastgeber/Mitspieler, automatische Suche)
- `ui/` – Zeichnung von Brett und Würfeln
- `MainActivity` – Bildschirme (Start, Vorauswahl, Spiel, Regeln)
