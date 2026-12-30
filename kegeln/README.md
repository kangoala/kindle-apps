# 🎳 Kegel-Zettel

Punktezettel fürs Kegeln (neun Kegel), für Android ab 4.4 (Kindle Fire HDX 7, andere Tablets und Handys, quer und hochkant).

- 18 Spielvarianten und ein freier Zettel („Eigenes Spiel“), Regeln stehen in der App
- 1 bis 16 Spieler, einzeln oder in 2 bis 4 Teams
- Jeder Wurf lässt sich nachträglich verbessern, frühere Spiele im Archiv, Ergebnis verschicken
- Mehrere Geräte über WLAN: Alle sehen denselben Stand und dürfen eintragen

Aufbau: `game/Game.java` speichert nur die Wurfliste, `game/Rules.java` und Unterklassen rechnen daraus alles neu aus.
Neue Variante: Eintrag in `game/Variant.java`, Regeln in `RoundRules` (jeder für sich) oder `TurnRules` (reihum).

Gebaut wird automatisch über GitHub Actions (`.github/workflows/kegeln.yml`), Download im Release `kegeln-latest`.
Test ohne Android: `tools/Test.java` (json.jar nötig).
