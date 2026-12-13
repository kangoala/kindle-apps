# Europa-Fracht 🚚

Speditionsspiel für 2–6 Spieler (Android 7.1, z. B. Kindle Fire HDX 7 mit LineageOS 14.1).
Lkw fahren auf einer eigenen Europakarte zwischen 39 Städten, nehmen Frachtaufträge an,
laden in der Abholstadt, liefern in der Zielstadt und bekommen dafür Geld. Ereignisfelder bringen
Ereigniskarten. Wer am Ende das meiste Geld hat, gewinnt.

- Mehrere Spieler an einem Tablet (Tablet wird vor jedem Zug abgedeckt) **und** WLAN-Mehrspieler
  mit mehreren Tablets (jeder sieht seine Aufträge nur auf dem eigenen Tablet).
- Reines Java, keine AndroidX-Bibliotheken, Oberfläche im Code gebaut.
- Bauen: GitHub Actions (`.github/workflows/europafracht.yml`) → Release `europafracht-latest`
  (APK) und `europafracht-screens` (Bilder aus dem Emulator-Test).
- Fester Schlüssel `app/europafracht.keystore` (Passwort `europafracht`), damit Updates drüberinstalliert werden können.
