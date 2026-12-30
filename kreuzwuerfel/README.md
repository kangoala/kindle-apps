# Kreuzwürfel

Würfel- und Ankreuzspiel für Android-Tablets (gebaut für Kindle Fire HDX 7 mit LineageOS 14.1 / Android 7.1.2, läuft ab Android 4.4).

- Sieben Varianten: Standard, Gemischt (Farben, Zahlen), Verbunden (Treppe, Kette), Doppelt (A, B). Die Anordnung der Sonderfelder ist eine eigene.
- An einem Tablet, im WLAN mit mehreren Tablets oder gemischt (mehrere Spieler je Tablet), Computer-Mitspieler gemütlich oder schlau.
- „Punktezettel für echte Würfel“: nur das Blatt, mit Rückgängig.
- Schalter: Ende nach 3 statt 2 Reihen, letzte Zahl ab 6 statt 5 Kreuzen, dunkles Design, Punktestand verbergen.
- WLAN: Port 47890, Suche über NSD-Typ `_bb6kreuz._tcp`.

Bauen: GitHub Actions (`.github/workflows/kreuzwuerfel.yml`) → Release `kreuzwuerfel-latest` (Kreuzwuerfel.apk + version.json), Testbilder im Release `kreuzwuerfel-screens`.
Regel-Test ohne Android: `tools/Sim.java`.
