#!/bin/bash
# Wird in GitHub Actions im Emulator (Android 7.1, 7-Zoll-Tablet) ausgeführt.
set -x
mkdir -p shots
shot() { sleep "${2:-2}"; adb exec-out screencap -p > "shots/$1.png"; }
tap() { python3 europafracht/tools/tap.py "$1"; }
PKG=de.bb6.europafracht
adb install -r EuropaFracht.apk
adb shell settings put global window_animation_scale 0
adb shell am start -n $PKG/.MainActivity; shot 01_start 6
tap "Neues Spiel"; shot 02_vorauswahl
adb shell input swipe 900 900 900 300; shot 02b_vorauswahl_unten 1
adb shell input keyevent 4; sleep 1
tap "Spielregeln"; shot 03_regeln
adb shell input swipe 900 900 900 200; shot 03b_regeln_unten 1
adb shell input keyevent 4; sleep 1

# Gastgeber + Test-Mitspieler über das Netzwerk
adb shell am force-stop $PKG
adb shell am start -n $PKG/.MainActivity --es demo lobby; sleep 4
adb forward tcp:47830 tcp:47830
java -cp bot:json.jar JoinBot 127.0.0.1 400 > shots/bot.log 2>&1 &
shot 05_lobby 6
tap "Spiel starten"; shot 06_spiel 3
for i in 1 2 3 4 5; do
  adb shell input swipe 1500 1050 1500 350; sleep 1
  tap "^Annehmen"; shot 07_angenommen_$i 1
  adb shell input swipe 1500 300 1500 1100; sleep 1
  tap "^🎲"; shot 08_gewuerfelt_$i 1
  tap "^Nach " || tap "^Richtung" || tap "^Stehen bleiben"
  shot 09_gefahren_$i 2
  tap "^Zug beenden"; shot 10_zug_beendet_$i 1
  sleep 10; shot 11_bot_zug_$i 1
done
tap "Anhänger kaufen"; shot 11b_anhaenger_frage 1
tap "Ja, kaufen"; shot 11c_anhaenger 2
tap "^🎲"; shot 11d_zoom 2
tap "^Nach " || tap "^Richtung" || tap "^Stehen bleiben"
shot 11e_nach_zoom 2
tap "^Zug beenden"; sleep 8
tap "Menü"; shot 12_menue 1
tap "Kartenbild"; shot 12b_schlicht 2
tap "Menü"; tap "Kartenbild"; shot 12c_relief 2
tap "Menü"; sleep 1
tap "für alle beenden"; tap "Ja, beenden"; shot 13_spielende 3
tap "Karte ansehen"; shot 14_karte_ende 2

# Mehrere Spieler an einem Tablet
adb shell am force-stop $PKG
adb shell am start -n $PKG/.MainActivity --es demo hotseat; shot 20_weitergeben 5
tap "Ich bin"; shot 21_hotseat_anna 2
tap "^🎲"; shot 22_gewuerfelt 1
tap "^Nach " || tap "^Richtung" || tap "^Stehen bleiben"
shot 23_gefahren 3
tap "^Zug beenden"; shot 24_weitergeben_ben 2
tap "Ich bin"; shot 25_ben 2
tap "^🎲"; sleep 1
# Auf der Karte tippen (erreichbares Feld wird automatisch gewählt)
adb shell input tap 500 500; shot 26_karte_getippt 2

# Gegen Computer-Mitspieler
adb shell am force-stop $PKG
adb shell am start -n $PKG/.MainActivity --es demo computer; shot 30_computer_start 5
tap "^🎲"; sleep 1
tap "^Nach " || tap "^Richtung" || tap "^Stehen bleiben"
sleep 2; tap "^Zug beenden"; shot 31_computer_faehrt 3
shot 32_computer_zug 8
shot 33_wieder_dran 8

adb logcat -d | grep -B2 -A30 "FATAL EXCEPTION" > shots/absturz.txt || true
ls -la shots
