# Wunderwald (Android, für Kindle Fire HDX 7 / LineageOS 14.1 / Android 7.1.2)

Ein Märchen-Such- und Merkspiel für 2–6 Spieler – an einem Tablet oder mit mehreren Tablets im selben WLAN.
Eigene Umsetzung mit eigenen Namen, eigenem Spielbrett und eigenen Grafiken.

## Spielidee
- Spielbrett ist die Wald-Karte des Users (`tools/karte/`): 15 Bäume, Start im Dorf, Ziel im Schloss
  (Eingang nur von hinten), Bergpfad, Waldweg, Insel mit zwei Brücken, Abkürzungen vom Dorf
- Unter jedem Baum liegt verdeckt ein Schatz (Apfel, Frosch, Krone …)
- Zwei Würfel: Man zieht die Zahl eines Würfels oder die Summe; erreichbare Felder leuchten
- Genau auf einem Baum gelandet: heimlich nachsehen (die anderen schauen weg)
- Pasch (Vorauswahl): nichts Besonderes / beliebigen Baum ansehen / Suchkarte tauschen oder zu einem Bäumchen springen
- Würfel einzeln (Vorauswahl): erst mit einer Zahl ziehen (frei wählbar), dann mit der anderen in jede Richtung, jedes Mal ggf. Baum ansehen
- Genau im Schloss angekommen: den Baum mit dem gesuchten Schatz antippen – richtig = Karte gewonnen
- Fremde Figur getroffen: zurück zum Start (abschaltbar)
- Sieg: zuerst 2/3/4/5 Karten – oder „alle“ (meiste Karten)
- Spielstand wird automatisch gespeichert („Weiterspielen“, nur Spiel an einem Tablet)
- WLAN: ein Tablet ist Gastgeber (TCP-Port 47830), die anderen finden es automatisch (NSD) oder per IP-Adresse.
  Jedes Tablet bekommt nur die Schätze geschickt, die es sehen darf. „Neu verbinden“ nach Abbruch.
- Gemischt: An jedem Tablet können mehrere Personen sitzen (auch im WLAN-Spiel).
- Computer-Mitspieler (0–4, Leicht/Mittel/Schlau): merken sich, was sie gesehen haben; „Leicht“ vergisst öfter.
  Im WLAN-Spiel rechnet der Gastgeber für die Computer.

## Karte ändern
`tools/karte/wege.py` enthält das Wegenetz und erzeugt `game/BoardData.java`;
`tools/karte/make_map.py` zeichnet neue Wege, Brücken und Bäumchen ins Kartenbild
(`res/drawable-nodpi/wald_karte.jpg`). Beide nach einer Änderung ausführen.

## Bauen
Die APK wird automatisch von GitHub Actions gebaut (`.github/workflows/wunderwald.yml`),
danach im Emulator (Android 7.1) getestet. Download: Release `wunderwald-latest`.

Aufbau des Codes:
- `game/` – Spielbrett (`Board`) und Regeln (`Game`), ohne Android-Code
- `net/` – WLAN (Gastgeber/Mitspieler, automatische Suche)
- `ui/` – Zeichnung von Brett und Würfeln
- `MainActivity` – Bildschirme (Start, Vorauswahl, Spiel, Regeln)
