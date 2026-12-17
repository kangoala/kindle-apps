#!/bin/bash
# Wird in GitHub Actions im Emulator (Android 7.1, Tablet) ausgeführt.
set -x
mkdir -p shots
shot() { sleep "${2:-2}"; adb exec-out screencap -p > "shots/$1.png"; }
tap() { python3 irrgarten/tools/tap.py "$1"; }
PKG=de.bb6.irrgarten
adb install -r Irrgarten.apk
adb shell settings put global window_animation_scale 0
adb shell am start -n $PKG/.MainActivity; shot 01_start 6
tap "Neues Spiel"; shot 02_vorauswahl
tap "Mehrere Tablets"; tap "Mensch"; shot 02b_vorauswahl_wlan 1; tap "Computer";  tap "An einem Tablet"
adb shell input keyevent 4; sleep 1
tap "WLAN-Spiel beitreten"; tap "2"; shot 02c_beitreten 3; adb shell input keyevent 4; sleep 1
tap "Spielregeln"; shot 03_regeln
adb shell input keyevent 4; sleep 1
tap "Neues Spiel"; tap "3"; tap "Mensch"; shot 04_drei_spieler 1
tap "Los geht"; shot 05_spiel 3

# Testspiel: Anna, Ben und Computer
adb shell am force-stop $PKG
adb shell am start -n $PKG/.MainActivity --es demo game; shot 10_demo 5
tap "Karte zeigen"; shot 11_karte 1
tap "Drehen"; shot 12_gedreht 1
for i in 1 2 3 4 5 6; do
  tap "Karte zeigen"
  tap "Test-Zug"; shot 13_geschoben_$i 1
  tap "Test-Zug"; shot 14_gezogen_$i 1
  shot 15_computer_$i 5
done

adb shell am force-stop $PKG
adb shell am start -n $PKG/.MainActivity --es demo over; shot 20_ende 5
tap "Brett ansehen"; shot 21_brett 1

# Gemischtes WLAN-Spiel: Gastgeber im Emulator mit Anna + Ben (am selben Tablet) + Computer,
# dazu Test-Mitspieler „Robo“ auf einem zweiten „Tablet“ (vom PC aus)
adb shell am force-stop $PKG
adb shell am start -n $PKG/.MainActivity --es demo lobby; sleep 4
adb forward tcp:47860 tcp:47860
java -cp bot:json.jar JoinBot 127.0.0.1 400 > shots/bot.log 2>&1 &
shot 30_lobby 6
tap "Spiel starten"; shot 31_wlan_spiel 3
for i in 1 2 3 4 5 6 7 8; do
  tap "Karte zeigen" && shot 32_karte_$i 1
  tap "Test-Zug"; shot 33_geschoben_$i 1
  tap "Test-Zug"; shot 34_gezogen_$i 1
  shot 35_andere_$i 6
done

adb logcat -d | grep -B2 -A30 "FATAL EXCEPTION" > shots/absturz.txt || true
ls -la shots
