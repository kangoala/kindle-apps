# Börsenspiel (Android, für Kindle Fire HDX 7 / LineageOS 14.1 / Android 7.1.2)

Ein Aktien-Brettspiel für 2–6 Spieler – auf einem Tablet oder auf mehreren Tablets im selben WLAN.

## Funktionen
- Digitales Spielbrett mit vier Kursleisten (10 bis 250) auf jedem Tablet
- Eigene Handkarten nur auf dem eigenen Tablet sichtbar, zufällig verteilt
- Vorauswahl: Startkapital, Handkarten, Kartenarten, Anteil Risikokarten, Firmennamen, Spielende nach X ausgespielten Karten
- Zu Beginn jedes Zuges wird eine Karte gezogen; Risikokarten werden sofort ausgespielt
- Wer auf das Ausspielen verzichtet, darf Aktien zum aktuellen Kurs kaufen und verkaufen
- Kurs über 250: Ausschüttung an die Aktionäre; unter 10: Nachschuss von 20 pro Aktie
- Mehrspieler ohne Google-Dienste: ein Tablet ist Gastgeber (TCP-Port 47820), andere finden es automatisch (NSD) oder per IP-Adresse
- Verbindung abgerissen? „Neu verbinden“ – der Spielstand bleibt erhalten

## Bauen
Die APK wird automatisch von GitHub Actions gebaut (`.github/workflows/boersenspiel.yml`).
Lokal: `gradle -p boersenspiel assembleRelease` (Android SDK nötig).

Aufbau des Codes:
- `game/` – Spielregeln (`GameEngine`), Karten, Einstellungen
- `net/` – Netzwerk (Gastgeber/Mitspieler, automatische Suche im WLAN)
- `ui/` – Spielbrett, Spielbildschirm
