# ⛳ Minigolf-Zettel

Punktezettel fürs Minigolf, für Android ab 4.4 (Kindle Fire HDX 7, andere Tablets und Handys, quer und hochkant).

- 1 bis 8 Spieler, 1 bis 18 Bahnen, höchste Schlagzahl 7 (üblich), 10 oder 20
- Schläge antippen, Summe und Rangliste rechnet die App
- Ganzer Zettel als Tabelle, frühere Runden im Archiv, Ergebnis verschicken
- Mehrere Tablets über WLAN: jedes trägt für seine Spieler ein. Ohne Verbindung geht es weiter, die Einträge werden nachgeschickt.

Gebaut wird automatisch über GitHub Actions (`.github/workflows/minigolf.yml`), Download im Release `minigolf-latest`.
Test ohne Android: `tools/Test.java` (json.jar nötig).
