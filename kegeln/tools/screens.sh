#!/bin/bash
# Wird in GitHub Actions im Emulator (Android 7.1, 7-Zoll-Tablet) ausgeführt.
set -x
mkdir -p shots
shot() { sleep "${2:-2}"; adb exec-out screencap -p > "shots/$1.png"; }
tap() { python3 kegeln/tools/tap.py "$1"; }
back() { adb shell input keyevent 4; sleep 1; }
PKG=de.bb6.kegeln
demo() { adb shell am force-stop $PKG; adb shell am start -n $PKG/.MainActivity --es demo "$1"; }
turn() { adb shell settings put system accelerometer_rotation 0; adb shell settings put system user_rotation "$1"; sleep 3; }
adb install -r Kegeln.apk
adb shell settings put global window_animation_scale 0
adb shell wm size; adb shell wm density
turn "${QUER:-1}"

# Ein echtes kurzes Spiel: große Hausnummer, zwei Spieler, unterwegs App beenden und weiterspielen
adb shell am start -n $PKG/.MainActivity; shot 01_start 6
tap "Neues Spiel"; shot 02_varianten
tap "Große Hausnummer"; shot 03_einstellungen
tap "1"; tap "Los geht"; shot 04_wurf1
tap "Wurf 8"; shot 05_stelle; tap "Hunderter"; tap "Wurf 5"; tap "Einer"
adb shell am force-stop $PKG; adb shell am start -n $PKG/.MainActivity; sleep 4
tap "Weiterspielen"; shot 06_weiter
tap "Wurf 7"; tap "Zehner"
tap "Wurf Kranz"; tap "Hunderter"; tap "Wurf 3"; tap "Einer"; tap "Zurücknehmen"; shot 07_zurueck
tap "Wurf 2"; tap "Zehner"; tap "Wurf 3"; tap "Einer"; shot 08_fertig; tap "Zettel"; shot 09_zettel; back
tap "Spiel beenden"; shot 10_rangliste
tap "Nächstes Spiel"; tap "Bingo"; shot 11_naechstes; tap "Los geht"; shot 12_bingo
tap "Wurf 5"; tap "Wurf 6"; tap "Regeln"; shot 13_regeln; back; back; tap "Zur Startseite"
tap "Frühere Spiele"; shot 14_archiv; tap "Große Hausnummer"; shot 15_archiv_spiel; back; back
tap "WLAN-Spiel beitreten"; shot 16_beitreten; back

demo VOLLE/4/0/9; shot 20_volle 5; tap "Zettel"; shot 21_volle_zettel
demo ABRAEUMEN/8/2/40; shot 22_abraeumen_team 5; tap "Zettel"; shot 23_abraeumen_zettel
demo TANNENBAUM/4/2/21; shot 24_tannenbaum 5; tap "Zettel"; shot 25_protokoll; tap "20."; shot 26_verbessern
demo SARG/4/0/16; shot 27_sarg 5
demo FUCHSJAGD/3/0/7; shot 28_fuchs 5
demo WETTKAMPF/2/0/18; shot 29_wettkampf 5
demo SIEBENER/3/0/7; tap "Wurf 6"; shot 30_siebener 3
demo FREI/3/0/5; tap "+/"; tap "1"; tap "5"; shot 31_frei 3
demo SECHSTAGE/6/3/99/ende; shot 32_ende_team 5
for v in TREPPE BERGTAL HAUSNR_KLEIN POKER BINGO AERGERN PARTIE51 AB15 IMMERMEHR; do demo $v/3/0/8; shot "33_$v" 4; done

# Hochkant
turn "${HOCH:-0}"
demo TANNENBAUM/4/0/18; shot 40_hoch 5
demo VOLLE/8/2/20; shot 41_hoch_team 5; tap "Zettel"; shot 42_hoch_zettel

# Schmales Handy
adb shell wm size 1080x1920; adb shell wm density 480; sleep 4
demo ABRAEUMEN/6/2/20; shot 50_handy 6; tap "Zettel"; shot 51_handy_zettel
demo SARG/4/0/9; shot 52_handy_sarg 5
adb shell am force-stop $PKG; adb shell am start -n $PKG/.MainActivity; sleep 4; tap "Neues Spiel"; tap "Neues Spiel"; tap "Berg- und"; tap "2 Teams"; shot 53_handy_neu
adb shell wm size reset; adb shell wm density reset; sleep 3
turn "${QUER:-1}"

# WLAN: Gastgeber im Emulator, Test-Gerät mit Robo und Rita
demo VOLLE/2/0/2/wlan; sleep 4
adb forward tcp:47910 tcp:47910
java -cp bot:json.jar JoinBot 127.0.0.1 60 > shots/bot.log 2>&1 &
shot 60_wlan 14; tap "Wurf 4"; tap "Zettel"; shot 61_wlan_zettel 6

adb logcat -d | grep -B2 -A30 "FATAL EXCEPTION" > shots/absturz.txt || true
cat shots/absturz.txt
ls -la shots
