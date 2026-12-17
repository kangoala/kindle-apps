# Budenbummel

Ein Markt-Spiel für Kinder (2–6 Spieler) für Android-Tablets: würfeln, Buden kaufen, Miete kassieren.
Eigene Spielidee mit eigenem Brett, eigenen Namen und eigenen Texten.

- Reines Java, keine Zusatzbibliotheken, Oberfläche im Code gebaut.
- Läuft ab Android 4.4 (minSdk 19), gemacht für Android 7.1 (Kindle Fire HDX 7 mit LineageOS 14.1).
- Spielen an einem Tablet, über WLAN mit mehreren Tablets oder gemischt (mehrere Kinder an einem Tablet + weitere Tablets).
- Computer-Mitspieler „gemütlich“ oder „schlau“ (laufen beim Gastgeber).
- WLAN: Port 47880, automatische Suche über NSD (`_bb6buden._tcp`), notfalls IP-Adresse eintippen.

Bauen: GitHub Actions (`.github/workflows/budenbummel.yml`) baut die APK und legt sie im Release
`budenbummel-latest` ab. Testbilder aus dem Emulator: Release `budenbummel-screens` (Android 7.1) und
`budenbummel-screens-44` (Android 4.4).
