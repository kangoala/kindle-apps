# Schiebe-Irrgarten

Schiebe-Spiel für 1–4 Spieler (Android 7.1, Kindle Fire HDX 7). Eigenes Spiel nach dem bekannten
Prinzip „Gänge verschieben, dann ziehen“ – eigener Name, eigene Grafik, eigene Schätze.

- An einem Tablet (auch mit Computer-Mitspielern) oder über WLAN mit mehreren Tablets
  (Port 47860, NSD `_bb6irrgarten._tcp`; jedes Tablet sieht nur die eigene Zielkarte).
- Bauen: GitHub Actions (`.github/workflows/irrgarten.yml`) → Release `irrgarten-latest` (Irrgarten.apk),
  Emulator-Bilder im Release `irrgarten-screens`.
- Signatur: `app/irrgarten.keystore`, Passwort `irrgarten`, Alias `irrgarten`.
