#!/bin/bash
# Wird in GitHub Actions im Emulator (Android 7.1, Tablet) ausgeführt.
set -x
mkdir -p shots
shot() { sleep "${2:-2}"; adb exec-out screencap -p > "shots/$1.png"; }
tap() { python3 staedtereise/tools/tap.py "$1"; }
PKG=de.bb6.staedtereise
adb install -r Staedtereise.apk
adb shell settings put global window_animation_scale 0
adb shell am start -n $PKG/.MainActivity; shot 01_start 6
tap "Neues Spiel"; shot 02_vorauswahl
tap "+ 🤖 Computer"; tap "+ 🤖 Computer"; shot 02b_vorauswahl_computer 1
tap "🤖 schlau"; shot 02c_computer_umgestellt 1
tap "Spielregeln"; adb shell am force-stop $PKG
adb shell am start -n $PKG/.MainActivity; sleep 4; tap "Spielregeln"; shot 03_regeln

# Mehrere Spieler an einem Tablet
adb shell am force-stop $PKG
adb shell am start -n $PKG/.MainActivity --es demo hotseat; shot 04_hotseat_start 5
tap "Meine Ziele zeigen"; shot 05_ziele_gezeigt 2
tap "Würfeln"; shot 06_gewuerfelt 2
tap "Test-Zug"; shot 07_gezogen 3
for i in 1 2 3 4 5; do
  tap "Würfeln"; sleep 1; tap "Test-Zug"; sleep 2
  shot 07b_runde_$i 0
  sleep 5
done
shot 08_nach_zuegen 1
tap "Fliegen"; shot 09_fliegen 2
tap "Doch nicht"; sleep 1
adb shell input swipe 300 600 300 600 50; sleep 0.3; adb shell input tap 300 600; adb shell input tap 300 600; shot 10_zoom 2
tap "+"; shot 11_zoom_plus 1
tap "▣"; sleep 1
tap "Menü"; shot 12_menue 1
tap "Spiel jetzt"; tap "Ja, beenden"; shot 13_spielende 3

# Quizfrage an einer Zielstadt
adb shell am force-stop $PKG
adb shell am start -n $PKG/.MainActivity --es demo quiz; shot 13b_quizfrage 5
tap "A)"; shot 13c_quiz_antwort 2
tap "Würfeln"; sleep 1; tap "Test-Zug"; shot 13d_naechster 3

# Gastgeber + Test-Mitspieler über das Netzwerk
adb shell am force-stop $PKG
adb shell am start -n $PKG/.MainActivity --es demo lobby; sleep 4
adb forward tcp:47826 tcp:47826
java -cp bot:json.jar JoinBot 127.0.0.1 300 > shots/bot.log 2>&1 &
sleep 8; tap "Computer schlau"; shot 14_lobby 2
tap "Spiel starten"; shot 15_wlan_spiel 3
for i in 1 2 3 4 5 6; do
  tap "Würfeln"; sleep 1; tap "Test-Zug"; sleep 3
  tap "Würfeln"; sleep 1; tap "Test-Zug"; sleep 12
  shot 16_wlan_runde_$i 1
done

adb logcat -d | grep -B2 -A30 "FATAL EXCEPTION" > shots/absturz.txt || true
adb logcat -d | grep -i staedte | tail -100 > shots/logcat.txt || true
ls -la shots
