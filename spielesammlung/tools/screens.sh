#!/bin/bash
# Wird in GitHub Actions im Emulator ausgeführt.  Aufruf: screens.sh [kurz]   (kurz = Android 4.4)
set -x
mkdir -p shots
shot() { sleep "${2:-2}"; adb shell screencap -p /data/local/tmp/s.png; adb pull /data/local/tmp/s.png "shots/$1.png" 2>&1 | tail -1; }
tap() { python3 spielesammlung/tools/tap.py "$1" 3; }
top() { adb shell dumpsys activity activities | grep -m1 -E 'mResumedActivity|mFocusedActivity' | tee -a shots/aktivitaeten.txt; }
PKG=de.bb6.spielesammlung
for e in einzel/*.apk; do adb install -r "$e" >> shots/einzel-apps.txt 2>&1; done
adb install -r Spielesammlung.apk > shots/installation.txt 2>&1 || { cat shots/installation.txt > shots/FEHLER.txt; cat shots/FEHLER.txt; exit 1; }
adb shell settings put global window_animation_scale 0
adb shell settings put global hide_error_dialogs 1   # keine „reagiert nicht“-Fenster des langsamen Emulators
adb shell am start -n $PKG/.MainActivity; shot 01_start 10

# Jedes Spiel aus der Sammlung heraus starten (über den Test-Schalter, klappt auch mit Android 4.4)
for g in $(grep -v '^#' spielesammlung/games.txt | cut -d'|' -f1); do
  adb shell am force-stop $PKG
  adb shell am start -n $PKG/.MainActivity --es demo "launch:$g"; shot "10_spiel_$g" 6
  echo "== $g" >> shots/aktivitaeten.txt; top
done

# Trainingsbuch mit nachgebauter Konsole: prüft den Hintergrund-Dienst (neue Android-Versionen)
adb shell am force-stop $PKG
adb shell am start -n $PKG/.MainActivity --es demo "launch:trainingsbuch:live300"; shot 15_trainingsbuch_probelauf 12
echo "== trainingsbuch probelauf" >> shots/aktivitaeten.txt; top
adb shell dumpsys activity services de.bb6.trainingsbuch.LinkService | grep -m3 -E 'ServiceRecord|isForeground' >> shots/aktivitaeten.txt
adb shell am start -n $PKG/.MainActivity --es demo "detail:trainingsbuch"; shot 16_details_trainingsbuch 4

if [ "$1" != "kurz" ]; then
  adb shell am force-stop $PKG
  adb shell am start -n $PKG/.MainActivity; sleep 5
  tap "Nach Namen"; shot 02_a_bis_z
  tap "Nach Kategorien"; shot 03_kategorien 1
  adb shell input swipe 600 900 600 200 500; shot 04_runtergescrollt
  adb shell input swipe 600 900 600 200 500; shot 04b_ganz_unten
  tap "Handeln"; shot 04c_handeln_zugeklappt
  tap "Reisen"; shot 04d_auch_reisen_zugeklappt
  tap "Handeln"; tap "Reisen"; shot 04e_wieder_offen
  # Spiel per Knopf starten und mit „Zurück“ wieder zur Sammlung
  adb shell am force-stop $PKG
  adb shell am start -n $PKG/.MainActivity; sleep 5
  tap "Spielen"; shot 05_spiel_gestartet 5; top
  adb shell input keyevent 4; shot 06_zurueck_in_sammlung 3; top
  for g in wunderwald grips; do
    adb shell am force-stop $PKG
    adb shell am start -n $PKG/.MainActivity --es demo "detail:$g"; shot "20_details_$g" 4
  done
  tap "Kategorie ändern"; shot 21_kategorie_waehlen
  tap "Neue Kategorie"; sleep 1; adb shell input text "Lieblingsspiele"; shot 22_neue_kategorie 1
  tap "=OK"; shot 23_kategorie_geaendert 2
  adb shell input keyevent 4; shot 24_liste_mit_eigener_kategorie 2
  tap "Über"; shot 25_ueber 2
  tap "Nach Updates suchen"; shot 26_update_pruefen 10

  # WLAN-Spiel innerhalb der Sammlung: Budenbummel-Gastgeber + Test-Tablet „Robo/Rita“
  adb shell am force-stop $PKG
  adb shell am start -n $PKG/.MainActivity --es demo "launch:budenbummel:lobby"; sleep 6
  adb forward tcp:47880 tcp:47880
  java -cp bot:json.jar JoinBot 127.0.0.1 120 > shots/bot.log 2>&1 &
  shot 30_wlan_lobby 8
  python3 spielesammlung/tools/tap.py "Spiel starten" 3; shot 31_wlan_spiel 4
  for i in 1 2 3; do
    python3 spielesammlung/tools/tap.py "Würfeln" 3; python3 spielesammlung/tools/tap.py "Weiter" 2; shot "32_wlan_zug_$i" 6
  done
fi
adb logcat -d | grep -B2 -A30 "FATAL EXCEPTION" > shots/absturz.txt || true
ls -la shots
