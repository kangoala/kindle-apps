#!/bin/bash
# Wird in GitHub Actions im Emulator (Android 7.1, 7-Zoll-Tablet) ausgeführt.
set -x
mkdir -p shots
shot() { sleep "${2:-2}"; adb exec-out screencap -p > "shots/$1.png"; }
tap() { python3 minigolf/tools/tap.py "$1"; }
back() { adb shell input keyevent 4; sleep 1; }
PKG=de.bb6.minigolf
demo() { adb shell am force-stop $PKG; adb shell am start -n $PKG/.MainActivity --es demo "$1"; }
turn() { adb shell settings put system accelerometer_rotation 0; adb shell settings put system user_rotation "$1"; sleep 3; }
adb install -r Minigolf.apk
adb shell settings put global window_animation_scale 0
adb shell wm size; adb shell wm density
turn "${QUER:-1}"

# Eine echte kurze Runde: 9 Bahnen, zwei Spieler, unterwegs App beenden und weiterspielen
adb shell am start -n $PKG/.MainActivity; shot 01_start 6
tap "Neue Runde"; shot 02_neue_runde
tap "9"; tap "Los geht"; shot 03_bahn1
for h in 1 2 3 4 5 6 7 8 9; do
  tap "Spieler 1: $((h % 4 + 1))"; tap "Spieler 2: $((h % 7 + 1))"
  if [ $h = 4 ]; then
    shot 04_bahn4 1
    adb shell am force-stop $PKG; adb shell am start -n $PKG/.MainActivity; sleep 4
    tap "Weiterspielen"; shot 05_weiter
  fi
  [ $h -lt 9 ] && tap "Weiter zu Bahn"
done
shot 06_fertig 1; tap "Runde beenden"; shot 07_rangliste
tap "Zur Startseite"; tap "Frühere Runden"; shot 08_archiv; tap "Minigolf –"; shot 09_archiv_runde; back; back
tap "Regeln und Hilfe"; shot 10_regeln; back
tap "WLAN-Runde beitreten"; shot 11_beitreten; back

demo vier; shot 20_vier 5; tap "Tabelle"; shot 21_tabelle; back
tap "Spieler"; shot 22_spieler; back
demo acht; shot 23_acht 5; tap "Tabelle"; shot 24_tabelle_acht
demo ende; shot 25_ende 5

# Hochkant
turn "${HOCH:-0}"
demo vier; shot 30_hoch 5; tap "Tabelle"; shot 31_hoch_tabelle
demo ende; shot 32_hoch_ende 5

# Schmales Handy
adb shell wm size 1080x1920; adb shell wm density 480; sleep 4
demo acht; shot 40_handy 6; tap "Tabelle"; shot 41_handy_tabelle
adb shell am force-stop $PKG; adb shell am start -n $PKG/.MainActivity; sleep 4; tap "Neue Runde"; shot 42_handy_neu
adb shell wm size reset; adb shell wm density reset; sleep 3
turn "${QUER:-1}"

# WLAN: Gastgeber im Emulator, Test-Tablet mit Robo und Rita
demo wlan; sleep 4
adb forward tcp:47900 tcp:47900
java -cp bot:json.jar JoinBot 127.0.0.1 60 > shots/bot.log 2>&1 &
shot 50_wlan 14; tap "Tabelle"; shot 51_wlan_tabelle 6

adb logcat -d | grep -B2 -A30 "FATAL EXCEPTION" > shots/absturz.txt || true
cat shots/absturz.txt
ls -la shots
