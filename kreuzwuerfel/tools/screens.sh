#!/bin/bash
# Wird in GitHub Actions im Emulator (Android 7.1, 7-Zoll-Tablet) ausgeführt.
set -x
mkdir -p shots
shot() { sleep "${2:-2}"; adb exec-out screencap -p > "shots/$1.png"; }
tap() { python3 kreuzwuerfel/tools/tap.py "$1"; }
drive() { python3 kreuzwuerfel/tools/drive.py "$@"; }
PKG=de.bb6.kreuzwuerfel
demo() { adb shell am force-stop $PKG; adb shell am start -n $PKG/.MainActivity --es demo "$1" --ei variant "${2:-0}"; }
adb install -r Kreuzwuerfel.apk
adb shell settings put global window_animation_scale 0
adb shell am start -n $PKG/.MainActivity; shot 01_start 6
tap "Neues Spiel"; shot 02_vorauswahl
tap "Mehrere Tablets"; tap "Kette"; shot 03_vorauswahl_wlan 1
tap "Zurück"; tap "WLAN-Spiel beitreten"; tap "2"; shot 04_beitreten 2; adb shell input keyevent 4; sleep 1
tap "Spielregeln"; shot 05_regeln; adb shell input keyevent 4; sleep 1

# Punktezettel für echte Würfel
tap "Punktezettel"; shot 06_zettel_wahl 1
tap "Doppelt – A"; tap "Neuer Punktezettel"; sleep 1
read -r W H < <(adb exec-out screencap -p | python3 -c "import sys,struct;d=sys.stdin.buffer.read(24);print(*struct.unpack('>II',d[16:24]))")
adb shell input tap $((W*12/100)) $((H*22/100)); sleep 1
adb shell input tap $((W*12/100)) $((H*22/100)); sleep 1
adb shell input tap $((W*40/100)) $((H*40/100)); sleep 1
tap "Fehlwurf"; shot 07_zettel 1
tap "Rückgängig"; shot 08_zettel_zurueck 1
# Verborgene Punkte müssen am Ende wieder erscheinen
tap "Menü"; tap "Punktezettel"; tap "Punktestand verbergen"; tap "Letzten Zettel"; shot 09_verborgen_1 1
tap "Punkte zeigen"; shot 09_verborgen_2_gezeigt 1; tap "Verbergen"
for i in 1 2 3 4; do tap "Fehlwurf −5"; done; shot 09_verborgen_3_ende 1
demo over 3; shot 09_verborgen_4_spiel 5; tap "Blätter ansehen"; shot 09_verborgen_5_blatt 1
tap "Anzeige"; tap "Punktestand verbergen"; tap "Schließen"

# Alle sieben Varianten im laufenden Spiel
for v in 0 1 2 3 4 5 6; do
  demo solo $v; sleep 4
  drive "Würfeln"; shot 10_variante_$v 1
done

# Eine Partie gegen zwei Computer bis zum Ende spielen
demo solo 0; sleep 4
for i in $(seq 1 110); do
  r=$(drive "✕ " "@feld" "Würfeln" "Fehlwurf (" "Weiter" "Nichts" "Neues Spiel")
  echo "$i $r" >> shots/solo.txt
  [ "$r" = "Neues Spiel" ] && { shot 12_solo_danach 1; break; }
  [ $((i % 12)) = 0 ] && shot 11_solo_$i 0.2
  [ "$i" -le 6 ] && shot 11_solo_$i 0.5
done

# Zwei Menschen an einem Tablet, dunkles Design
demo zwei 3; sleep 4
drive "Würfeln"; shot 20_zwei_1 1; drive "Nichts" "Weiter"; shot 20_zwei_2 1
tap "Anzeige"; tap "Dunkles Design"; tap "Punktestand verbergen"; shot 21_anzeige 1
tap "Schließen"; shot 22_dunkel 1
tap "Anzeige"; tap "Dunkles Design"; tap "Punktestand verbergen"; tap "Schließen"

demo over 0; shot 30_ende 5
tap "Blätter ansehen"; shot 31_ende_blatt 1

# WLAN gemischt: Gastgeber (Anna + Computer Clara) im Emulator, Test-Tablet mit Robo und Rita
demo lobby 4; sleep 4
adb forward tcp:47890 tcp:47890
java -cp bot:json.jar JoinBot 127.0.0.1 300 > shots/bot.log 2>&1 &
shot 40_lobby 6
tap "Spiel starten"; shot 41_wlan_spiel 3
for i in $(seq 1 60); do
  r=$(drive "✕ " "@feld" "Würfeln" "Fehlwurf (" "Weiter" "Nichts" "Neue Runde")
  echo "$i $r" >> shots/wlan.txt
  [ "$r" = "Neue Runde" ] && break
  [ $((i % 6)) = 0 ] && shot 42_wlan_$i 0.5
done

adb logcat -d | grep -B2 -A30 "FATAL EXCEPTION" > shots/absturz.txt || true
ls -la shots
