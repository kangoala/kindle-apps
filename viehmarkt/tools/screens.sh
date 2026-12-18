#!/bin/bash
# Wird in GitHub Actions im Emulator (Android 7.1, 7-Zoll-Tablet) ausgeführt.
set -x
mkdir -p shots
shot() { sleep "${2:-2}"; adb exec-out screencap -p > "shots/$1.png"; }
tap() { python3 viehmarkt/tools/tap.py "$1"; }
drive() { python3 viehmarkt/tools/drive.py "$@"; }
PKG=de.bb6.viehmarkt
adb install -r Viehmarkt.apk
adb shell settings put global window_animation_scale 0
adb shell am start -n $PKG/.MainActivity; shot 01_start 6
tap "Neues Spiel"; shot 02_vorauswahl
tap "Mensch"; shot 02b_computer_gemuetlich 1
tap "gemütlich"; shot 02c_computer_schlau 1
tap "Mehrere Tablets"; shot 02d_vorauswahl_wlan 1
adb shell input keyevent 4; sleep 1
tap "WLAN-Spiel beitreten"; tap "2"; shot 03_beitreten 3; adb shell input keyevent 4; sleep 1
tap "Spielregeln"; shot 04_regeln
adb shell input keyevent 4; sleep 1

# Gegen zwei Computer (gemütlich + schlau)
adb shell am force-stop $PKG
adb shell am start -n $PKG/.MainActivity --es demo solo; shot 10_solo 5
for i in $(seq 1 14); do
  r=$(drive "Tier versteigern" "Countdown starten" "verkaufen" "Passend wählen")
  [ "$r" = "Countdown starten" ] && shot 12_countdown_$i 0.7
  [ "$r" = "Passend wählen" ] && { shot 13_bezahlen_$i 1; drive "Bezahlen"; }
  shot 11_solo_$i 2
done

# Tierhandel an einem Tablet (Anna und Ben teilen sich das Tablet)
adb shell am force-stop $PKG
adb shell am start -n $PKG/.MainActivity --es demo trade; shot 20_handel_auswahl 5
tap "mit Ben um 2"; shot 21_tablet_an_anna 2
tap "Ich bin Anna"; shot 22_anna_bietet 1
tap "Geldkarte 50"; tap "Geldkarte 20"; shot 23_anna_gewaehlt 1
tap "Verdeckt hinlegen"; shot 24_tablet_an_ben 2
tap "Ich bin Ben"; shot 25_ben_antwortet 1
tap "Geldkarte 20"; tap "Geldkarte 10"; shot 26_ben_gewaehlt 1
tap "Verdeckt dagegenbieten"; shot 27_ergebnis 2
shot 28_danach 5

# Spielende
adb shell am force-stop $PKG
adb shell am start -n $PKG/.MainActivity --es demo over; shot 30_ende 5
tap "Spielfeld ansehen"; shot 31_ende_spielfeld 1

# WLAN-Spiel: Gastgeber (Anna + Computer Clara) im Emulator, Test-Tablet „Robo“ vom PC aus
adb shell am force-stop $PKG
adb shell am start -n $PKG/.MainActivity --es demo lobby; sleep 4
adb forward tcp:47870 tcp:47870
java -cp bot:json.jar JoinBot 127.0.0.1 400 > shots/bot.log 2>&1 &
shot 40_lobby 8
tap "Spiel starten"; shot 41_wlan_spiel 3
for i in $(seq 1 18); do
  r=$(drive "Tier versteigern" "Countdown starten" "verkaufen" "Passend wählen")
  [ "$r" = "Countdown starten" ] && shot 44_wlan_countdown_$i 0.7
  [ "$r" = "Passend wählen" ] && { shot 43_wlan_bezahlen_$i 1; drive "Bezahlen"; }
  shot 42_wlan_$i 3
done

adb logcat -d | grep -B2 -A30 "FATAL EXCEPTION" > shots/absturz.txt || true
ls -la shots
