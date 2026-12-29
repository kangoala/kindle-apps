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

## Aufbau
`src/quiz` Server (reines Java, ohne Bibliotheken), `web` Seiten für Schüler, Lehrer und Beamer, `test` Prüfungen
(`TurnierTest.java` Regeln, `klasse.js` ganze Klasse im Browser). Bauen: `./bauen.sh`.
Fremde Teile: `web/qrcode.js` (Kazuhiko Arase, MIT), `web/nosleep.js` (Rich Tibbett, MIT).
