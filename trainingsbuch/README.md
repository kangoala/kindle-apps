# Trainingsbuch

Eigene App für Kindle Fire HDX 7 (LineageOS 14.1 / Android 7.1.2), die Trainingswerte direkt von einer
Fitness-Konsole (z. B. Track+ an Laufband, Rad, Crosstrainer) über das USB-Kabel liest und jedes Training
auf dem Tablet speichert – ohne Internet und ohne Konto.

- Verbindung: USB-Zubehör-Modus (Android Open Accessory). Die Konsole meldet sich als Zubehör
  mit Hersteller „Life Fitness“. Das Datenprotokoll wurde zur Herstellung der Zusammenarbeit
  (Interoperabilität) nachgebildet; es wird kein Code des Herstellers verwendet.
- Live-Anzeige: Zeit, Strecke, Tempo, Puls, Kalorien, Steigung, Stufe, Watt.
- Aufzeichnung startet automatisch, sobald an der Konsole die Zeit läuft, und endet mit dem Training.
- Trainingsliste mit Verlauf (Puls/Tempo), Training von Hand eintragen, Export als CSV (Excel) in den Download-Ordner.
- Verbindungsprotokoll zum Speichern/Weitergeben, eingebauter „Probelauf“ mit nachgebauter Konsole.

Bau: GitHub Actions (`.github/workflows/trainingsbuch.yml`) → Release `trainingsbuch-latest`,
Testbilder aus dem Emulator → Release `trainingsbuch-screens`.

Protokoll (Kurzfassung): Pakete `F1 | Länge(2) | Befehl | Daten | Prüfsumme`.
Tablet sendet 17 (Hallo) und 15 (bereit), Konsole antwortet 18. Konsole fragt mit 1 nach Programmen
(Antwort 2 mit Anzahl 0), schickt 16 (Version), 19 (laufende Werte, ca. jede Sekunde),
am Ende 9 (Dateiname, Antwort 10) und 11 (Ergebnis-XML in Stücken, Antwort 12).
