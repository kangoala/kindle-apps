#!/bin/bash
# Wird in GitHub Actions im Emulator (Android 7.1, Tablet) ausgeführt.
set -x
mkdir -p shots
shot() { sleep "${2:-2}"; adb exec-out screencap -p > "shots/$1.png"; }
tap() { python3 grips/tools/tap.py "$1"; }
PKG=de.bb6.grips
adb install -r Grips.apk
adb shell settings put global window_animation_scale 0
adb shell am start -n $PKG/.MainActivity; shot 01_start 6
tap "Neues Spiel"; shot 02_vorauswahl
tap "Mehrere Tablets"; shot 02b_vorauswahl_wlan 1; tap "An einem Tablet"
adb shell input keyevent 4; sleep 1
tap "WLAN-Spiel beitreten"; tap "2"; shot 02c_beitreten 3; adb shell input keyevent 4; sleep 1
tap "Spielregeln"; shot 03_regeln
adb shell input keyevent 4; sleep 1
tap "Neues Spiel"; tap "4"; tap "Mensch"; tap "Mensch"; shot 04_vier_spieler_computer 1
tap "Los geht"; shot 05_spiel 3
tap "Würfeln"; shot 06_gewuerfelt 1

# Testspiel: um einen Wissensstein spielen (4 Antworten)
adb shell am force-stop $PKG
adb shell am start -n $PKG/.MainActivity --es demo stone; shot 10_demo 5
for i in 1 2 3 4 5 6; do
  tap "Test-Zug"; shot 11_frage_$i 1
  tap "Test-Antwort"; shot 12_ergebnis_$i 1
  tap "Weiter"; shot 13_weiter_$i 1
  tap "Würfeln"; shot 14_wurf_$i 1
done
# Eine Frage falsch beantworten (Antwort A, B oder C – eine davon ist falsch)
tap "Test-Zug"; shot 15_frage 1
tap "A)"; shot 16_antwort_A 1

# Gegen den Computer
adb shell am force-stop $PKG
adb shell am start -n $PKG/.MainActivity --es demo bots; sleep 5
tap "Würfeln"; tap "Test-Zug"; shot 17_mensch_frage 1
tap "Test-Antwort"; tap "Weiter"; sleep 1
tap "Würfeln"; tap "Test-Zug"; tap "Test-Antwort"; tap "Weiter"
for i in 1 2 3 4 5 6 7 8; do shot 18_computer_$i 3; done

# Offene Antworten
adb shell am force-stop $PKG
adb shell am start -n $PKG/.MainActivity --es demo open; sleep 5
tap "Test-Zug"; shot 20_offen_frage 1
tap "Lösung zeigen"; shot 21_offen_loesung 1
tap "Richtig"; shot 22_offen_ergebnis 1
tap "Weiter"; shot 23_offen_weiter 1

# Finalfrage
adb shell am force-stop $PKG
adb shell am start -n $PKG/.MainActivity --es demo final; sleep 5
tap "Test-Zug"; shot 30_final_thema 1
tap "Natur"; shot 31_finalfrage 1
tap "Test-Antwort"; shot 32_final_richtig 1
tap "Weiter"; shot 33_sieg 1

# WLAN-Spiel: Gastgeber im Emulator, Test-Mitspieler „Robo“ vom PC aus
adb shell am force-stop $PKG
adb shell am start -n $PKG/.MainActivity --es demo lobby; sleep 4
adb forward tcp:47840 tcp:47840
java -cp bot:json.jar JoinBot 127.0.0.1 400 > shots/bot.log 2>&1 &
shot 40_lobby 6
tap "Spiel starten"; shot 41_wlan_spiel 3
for i in 1 2 3 4 5 6; do
  tap "Würfeln"; shot 42_wurf_$i 1
  tap "Test-Zug"; shot 43_zug_$i 1
  tap "Test-Antwort"; shot 44_antwort_$i 1
  tap "Weiter"
  shot 45_robo_$i 8
done

adb logcat -d | grep -B2 -A30 "FATAL EXCEPTION" > shots/absturz.txt || true
ls -la shots
