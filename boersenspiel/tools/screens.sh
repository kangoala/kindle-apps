#!/bin/bash
# Wird in GitHub Actions im Emulator (Android 7.1, Tablet 1200x1920) ausgeführt.
set -x
mkdir -p shots
shot() { sleep "${2:-2}"; timeout 30 adb exec-out screencap -p > "shots/$1.png"; }
tap() { python3 boersenspiel/tools/tap.py "$1"; }
PKG=de.bb6.boersenspiel
adb install -r Boersenspiel.apk
adb shell settings put global window_animation_scale 0
adb shell am start -n $PKG/.MainActivity; shot 01_start 6
tap "Neues Spiel"; shot 02_vorauswahl
tap "+ 🤖 Computer"; tap "+ 🤖 Computer"; shot 02b_vorauswahl_computer 1
tap "🤖 schlau"; shot 02c_umgeschaltet 1
adb shell input swipe 900 900 900 300; shot 03_vorauswahl_unten
tap "Spielregeln" ; adb shell am force-stop $PKG
adb shell am start -n $PKG/.MainActivity; sleep 4; tap "Spielregeln"; shot 04_regeln

# Gastgeber + Test-Mitspieler über das Netzwerk
adb shell am force-stop $PKG
adb shell am start -n $PKG/.MainActivity --es demo lobby; sleep 4
adb forward tcp:47820 tcp:47820
java -cp bot:json.jar JoinBot 127.0.0.1 400 > shots/bot.log 2>&1 &
shot 05_lobby 6
tap "Spiel starten"; shot 06_spiel 3
for i in 1 2 3; do
  tap "Karte ziehen &"; shot 07a_gezogen_$i 2
  tap "Risikokarte aufdecken"; sleep 1; tap "gelesen"; sleep 1; tap "Risikokarte aufdecken"; sleep 1; tap "gelesen"; sleep 1
  tap "Spielkarte"; shot 07_karte_gewaehlt_$i 1
  tap "Karte ausspielen" ; tap "Firma wählen"; shot 08_auswahl_$i 1
  tap "Salamander:"; tap "Commerzbank:"; shot 09_nach_zug_$i 2
  sleep 9; shot 10_bot_zug_$i 1
  tap "OK"
done
tap "Verzichten &"; shot 11_handeln 2
tap "Kaufen"; shot 12_gekauft 2
tap "Zug beenden"; shot 13_zug_beendet 9
tap "Menü"; shot 14_menue 1
tap "Spiel jetzt"; tap "Ja, beenden"; shot 15_spielende 3
tap "Auswertung"; shot 15a_auswertung_vermoegen 2
tap "Aktien von Anna"; shot 15b_aktien_anna 1
tap "Aktionäre BP"; shot 15c_aktionaere 1
tap "Kurse"; shot 15d_kurse 1

# Mehrere Spieler an einem Tablet
adb shell am force-stop $PKG
adb shell am start -n $PKG/.MainActivity --es demo hotseat; shot 16_weitergeben 5
tap "Meine Karten"; shot 17_hotseat_spiel 2
tap "Verzichten &"; shot 18_verzichtet 2
tap "Doch Karte spielen"; shot 19_zurueck 2
tap "Karte ziehen &"; shot 20_gezogen 2
tap "Risikokarte aufdecken"; shot 20b_risiko 2
tap "gelesen"; sleep 1
tap "Spielkarte Kurs"; shot 21_kurskarte 1
tap "Firma wählen"; shot 22_gegenbewegung 2
tap "Bayer:"; tap "Commerzbank:"; shot 23_gespielt 2

# Gegen Computer-Mitspieler
adb shell am force-stop $PKG
adb shell am start -n $PKG/.MainActivity --es demo bots; shot 24_computer_start 5
shot 25_computer_zug 6
tap "Verzichten &"; sleep 1; tap "Zug beenden"; sleep 1; tap "Zug beenden"; shot 26_nach_computer 9
shot 27_nach_computer 9

adb logcat -d | grep -B2 -A30 "FATAL EXCEPTION" > shots/absturz.txt || true
adb logcat -d | grep -i boersen | tail -100 > shots/logcat.txt || true
ls -la shots
