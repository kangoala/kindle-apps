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
tap "Mehrere Tablets"; shot 02b_vorauswahl_wlan 1; tap "An einem Tablet"
adb shell input keyevent 4; sleep 1
tap "WLAN-Spiel beitreten"; shot 02c_beitreten 3; adb shell input keyevent 4; sleep 1
tap "Spielregeln"; shot 03_regeln
adb shell input keyevent 4; sleep 1
tap "Neues Spiel"; tap "4"; shot 04_vier_spieler 1
shot 04b_computer_auswahl 1
tap "Los geht"; shot 05_spiel 3
tap "Würfeln"; shot 06_gewuerfelt 1

# Testspiel mit festen Würfeln
adb shell am force-stop $PKG
adb shell am start -n $PKG/.MainActivity --es demo game; shot 10_demo 5
for i in 1 2 3 4 5 6 7 8; do
  tap "Würfeln"; shot 11_wurf_$i 1
  tap "Test-Zug"; shot 12_zug_$i 1
  tap "=Ansehen" && shot 13_geheim_$i 1 && tap "Wieder verdecken"
  tap "Weiter"
done

# Im Schloss raten
adb shell am force-stop $PKG
adb shell am start -n $PKG/.MainActivity --es demo castle; shot 20_schloss 5
tap "Test-Zug"; shot 21_aufgedeckt 1
tap "Weiter"; shot 22_neue_karte 1

# Gegen Computer-Mitspieler
adb shell am force-stop $PKG
adb shell am start -n $PKG/.MainActivity --es demo cpu; shot 25_computer 5
for i in 1 2 3; do
  tap "Würfeln"; tap "Test-Zug"; tap "=Ansehen" && tap "Wieder verdecken"; tap "Weiter"
  shot 26_computer_zieht_$i 2
  shot 27_computer_$i 6
done

# Würfel einzeln
adb shell am force-stop $PKG
adb shell am start -n $PKG/.MainActivity --es demo split; shot 40_einzeln 5
tap "Würfeln"; shot 41_einzeln_gewuerfelt 1
tap "Erst mit"; shot 42_anderer_wuerfel 1
tap "Test-Zug"; shot 43_erster_zug 1
tap "=Ansehen" && shot 44_geheim 1 && tap "Wieder verdecken"
shot 45_zweiter_wuerfel 1
tap "Test-Zug"; shot 46_zweiter_zug 1
tap "=Ansehen" && tap "Wieder verdecken"; shot 47_fertig 1

# Pasch: tauschen oder springen
adb shell am force-stop $PKG
adb shell am start -n $PKG/.MainActivity --es demo pasch; shot 50_pasch 5
tap "Pasch: Suchkarte tauschen"; shot 51_getauscht 1
adb shell am force-stop $PKG
adb shell am start -n $PKG/.MainActivity --es demo pasch; sleep 5
tap "Pasch: zu einem"; shot 52_springen_waehlen 1
tap "Test-Zug"; shot 53_gesprungen 1

# WLAN-Spiel gemischt: Gastgeber im Emulator, Test-Mitspieler „Robo“ vom PC aus
adb shell am force-stop $PKG
adb shell am start -n $PKG/.MainActivity --es demo lobby2; sleep 4
adb forward tcp:47830 tcp:47830
java -cp bot:json.jar JoinBot 127.0.0.1 300 > shots/bot.log 2>&1 &
shot 30_lobby 6
tap "Spiel starten"; shot 31_wlan_spiel 3
for i in 1 2 3 4 5 6 7 8; do
  tap "Würfeln"; shot 32_wurf_$i 1
  tap "Test-Zug"; shot 33_zug_$i 1
  tap "=Ansehen" && tap "Wieder verdecken"
  tap "Weiter"
  shot 34_robo_$i 6
done

adb logcat -d | grep -B2 -A30 "FATAL EXCEPTION" > shots/absturz.txt || true
ls -la shots
