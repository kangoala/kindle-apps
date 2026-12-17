#!/bin/bash
# Wird in GitHub Actions im Emulator (Tablet) ausgeführt.  Aufruf: screens.sh [kurz]
set -x
mkdir -p shots
shot() { sleep "${2:-2}"; adb shell screencap -p /data/local/tmp/s.png; adb pull /data/local/tmp/s.png "shots/$1.png" 2>&1 | tail -1; }
tap() { python3 budenbummel/tools/tap.py "$1" 3; }
PKG=de.bb6.budenbummel
adb install -r Budenbummel.apk
adb shell settings put global window_animation_scale 0
adb shell am start -n $PKG/.MainActivity; shot 01_start 6
tap "Neues Spiel"; shot 02_vorauswahl
tap "Auch mit anderen"; shot 02b_vorauswahl_wlan 1; tap "Nur an diesem"
if [ "$1" != "kurz" ]; then
  adb shell input keyevent 4; sleep 1
  tap "WLAN-Spiel beitreten"; shot 02c_beitreten 3; adb shell input keyevent 4; sleep 1
  tap "Spielregeln"; shot 03_regeln
  adb shell input keyevent 4; sleep 1
  tap "Neues Spiel"
fi
tap "Los geht"; shot 04_spiel 3
for i in 1 2 3 4 5 6; do
  tap "Würfeln"; shot 05_wurf_$i 3
  tap "Karte ausführen" && shot 06_karte_$i 2
  tap "Test-Zug"
  tap "Kaufen"
  tap "Weiter"
  shot 07_nach_zug_$i 4
done
[ "$1" = "kurz" ] && { adb logcat -d | grep -B2 -A30 "FATAL EXCEPTION" > shots/absturz.txt || true; exit 0; }

# Feste Testsituationen
adb shell am force-stop $PKG
adb shell am start -n $PKG/.MainActivity --es demo card; shot 10_demo 5
tap "Würfeln"; shot 11_karte 4
tap "Karte ausführen"; shot 12_karte_ausgefuehrt 3
tap "Test-Zug"; shot 13_gewaehlt 3

adb shell am force-stop $PKG
adb shell am start -n $PKG/.MainActivity --es demo free; sleep 5
tap "Würfeln"; shot 20_kaufen 4
tap "Kaufen für"; shot 21_gekauft 2
tap "Weiter"; shot 22_computer 2; shot 23_computer_zug 6

adb shell am force-stop $PKG
adb shell am start -n $PKG/.MainActivity --es demo over; sleep 5
tap "Würfeln"; shot 30_pleite 5
tap "Brett ansehen"; shot 31_brett_ende 2

# WLAN-Spiel gemischt: Gastgeber mit Anna, Ben und Computer; Test-Tablet mit Robo und Rita
adb shell am force-stop $PKG
adb shell am start -n $PKG/.MainActivity --es demo lobby; sleep 4
adb forward tcp:47880 tcp:47880
java -cp bot:json.jar JoinBot 127.0.0.1 400 > shots/bot.log 2>&1 &
shot 40_lobby 6
tap "Spiel starten"; shot 41_wlan_spiel 3
for i in 1 2 3 4 5 6 7 8; do
  tap "Würfeln"; shot 42_wurf_$i 3
  tap "Karte ausführen"
  tap "Test-Zug"
  tap "Kaufen"
  tap "Weiter"
  shot 43_andere_$i 9
done

adb logcat -d | grep -B2 -A30 "FATAL EXCEPTION" > shots/absturz.txt || true
ls -la shots
