# Grips & Glück (Android, für Kindle Fire HDX 7 / LineageOS 14.1 / Android 7.1.2)

Ein Wissens-Würfelspiel für 1–6 Spieler – an einem Tablet oder mit mehreren Tablets im selben WLAN.
Eigene Umsetzung mit eigenem Namen, eigenem Spielbrett, eigener Grafik und **selbst geschriebenen Fragen (Stand Dezember 2026)**.

## Spielidee
- Sechseck-Brett: Rundweg mit 36 Feldern, sechs Speichen zur Mitte, sechs große Wissensfelder an den Ecken
- Sechs Themenbereiche: Erde & Länder, Geschichte, Natur & Technik, Kunst & Kultur, Sport & Freizeit, Aktuelles 2026
- Würfeln, genau so weit ziehen (beliebige Richtung, kein Feld doppelt), Frage aus der Farbe des Feldes beantworten
- Richtig: nochmal würfeln (abschaltbar). Auf einem Wissensfeld richtig: Wissensstein
- Glücksfelder 🎲: sofort nochmal würfeln
- Mitte: Themenbereich frei wählen; mit genug Steinen Finalfrage (Thema wählen die Mitspieler)
- Einstellbar: 3–6 Steine, Finalfrage an/aus, 4 Antworten zur Auswahl oder offen + selbst bewerten
- Schon gestellte Fragen kommen erst wieder, wenn alle anderen des Bereichs dran waren
- Spielstand wird automatisch gespeichert (Spiel an einem Tablet)
- WLAN: ein Tablet ist Gastgeber (TCP-Port 47840), die anderen finden es automatisch (NSD) oder per IP-Adresse
- Computer-Mitspieler: jeder Platz einstellbar als Mensch oder Computer (leicht ~50 %, mittel ~70 %, schwer ~85 % richtige Antworten); im WLAN-Spiel laufen sie auf dem Gastgeber-Tablet
- Gemischt: an jedem Tablet (auch am Gastgeber) können mehrere Spieler sitzen, zusammen höchstens 6

## Fragen ändern oder ergänzen
Alle Fragen stehen in `app/src/main/assets/fragen.txt`, eine Frage pro Zeile:
`Frage|richtige Antwort|falsch|falsch|falsch`. `@0` … `@5` beginnen die Themenbereiche.

## Bauen
GitHub Actions (`.github/workflows/grips.yml`) baut die APK und testet sie im Emulator (Android 7.1).
Download: Release `grips-latest`, Testbilder: Release `grips-screens`.
