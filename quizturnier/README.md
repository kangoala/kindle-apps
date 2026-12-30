# Quiz-Turnier

K.-o.-Turnier mit Auswahlfragen für eine Schulklasse. Die Schüler spielen im Browser ihres Handys, ohne Installation.

- **Windows-PC:** `Quiz-Turnier-Windows.zip` aus dem Release `quizturnier-latest` entpacken, `Quiz-Turnier.exe` starten.
- **Im Internet (für iPad):** [Bei Render einrichten](https://render.com/deploy?repo=https://github.com/kangoala/kindle-apps/tree/claude/project-thread-ql75l1), dort ein `LEHRER_PASSWORT` festlegen. Lehreransicht: `…/lehrer`.
- **Linux:** `java -jar quizturnier.jar`

## Regeln
- Alle spielen zuerst gleichzeitig paarweise. Geht die Zahl nicht auf (nicht 2, 4, 8, 16 …), ist das die Vorrunde: Die Sieger und die besten Verlierer füllen das nächste K.-o.-Feld. Bei ungerader Zahl hat einer ein Freilos.
- Beide im Duell bekommen dieselben Fragen, die Antworten sind unterschiedlich gemischt.
- Es gewinnt, wer mehr richtig hat; bei Gleichstand die kürzere Gesamtzeit, danach das Los.
- Wer länger als 20 Sekunden weg ist, während der Gegner fertig ist: offene Fragen zählen als falsch.

## Liga
Statt K.-o. eine feste Zahl Spieltage: Sieg 3, Unentschieden 1 Punkt. Bei Punktgleichheit zählt der Unterschied der richtigen Antworten,
dann die kürzere Gesamtzeit (bei ungleich vielen Spielen je Spiel gerechnet). Ungerade Spielerzahl: einer hat spielfrei. Geht ein Spieler,
gewinnen seine Gegner kampflos. Wahlweise spielen die besten vier Halbfinale (1-4, 2-3) und Finale.

## Namen
Frei oder nur aus Listen (`web/vereine.txt`, Saison 2026/27, und Vereine der Region, oder eigene Liste). Echte Vereinswappen sind nicht enthalten; der Lehrer kann Bilder ergänzen.

## Bilder
Ein Bild steht als `[bild:Kennung]` in Frage oder Antwort; beim Einlesen geht auch `[bild:dateiname.jpg]`, die Bilder einzeln oder als ZIP-Datei (gern samt Fragenliste). Der Lehrer-Browser verkleinert
die Bilder und behält eine Kopie. Die Zeit einer Frage beginnt erst, wenn das Handy ihre Bilder geladen hat.

## Aufbau
`src/quiz` Server (reines Java, ohne Bibliotheken), `web` Seiten für Schüler, Lehrer und Beamer, `test` Prüfungen
(`TurnierTest.java` Regeln, `klasse.js` ganze Klasse im Browser, `bilder.js` Bilder und Sicherung, `zip.js` ZIP-Dateien, `liga.js` Liga, Namenslisten und Einstellungen). Bauen: `./bauen.sh`.
Fremde Teile: `web/qrcode.js` (Kazuhiko Arase, MIT), `web/nosleep.js` (Rich Tibbett, MIT), `web/fflate.js` (Arjun Barrett, MIT).
