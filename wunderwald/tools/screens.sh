#!/bin/bash
# Wird in GitHub Actions im Emulator (Android 7.1, Tablet) ausgeführt.
set -x
mkdir -p shots
shot() { sleep "${2:-2}"; adb exec-out screencap -p > "shots/$1.png"; }
tap() { python3 wunderwald/tools/tap.py "$1"; }
PKG=de.bb6.wunderwald
adb install -r Wunderwald.apk
adb shell settings put global window_animation_scale 0
adb shell am start -n $PKG/.MainActivity; shot 01_start 6
tap "Neues Spiel"; shot 02_vorauswahl
tap "Spielregeln"; adb shell input keyevent 4; sleep 1
tap "Spielregeln"; shot 03_regeln
adb shell input keyevent 4; sleep 1
tap "Neues Spiel"; tap "4"; shot 04_vier_spieler 1
tap "Los geht"; shot 05_spiel 3
tap "Würfeln"; shot 06_gewuerfelt 1

# Testspiel mit festen Würfeln
adb shell am force-stop $PKG
adb shell am start -n $PKG/.MainActivity --es demo game; shot 10_demo 5
for i in 1 2 3 4 5 6 7 8; do
  tap "Würfeln"; shot 11_wurf_$i 1
  tap "Test-Zug"; shot 12_zug_$i 1
  tap "Ansehen" && shot 13_geheim_$i 1 && tap "Wieder verdecken"
  tap "Weiter"
done

# Im Schloss raten
adb shell am force-stop $PKG
adb shell am start -n $PKG/.MainActivity --es demo castle; shot 20_schloss 5
tap "Test-Zug"; shot 21_aufgedeckt 1
tap "Weiter"; shot 22_neue_karte 1

adb logcat -d | grep -B2 -A30 "FATAL EXCEPTION" > shots/absturz.txt || true
ls -la shots
