#!/bin/bash
# Läuft in GitHub Actions im Emulator (Android 7.1, 7-Zoll-Tablet).
# Ohne echte Konsole: Die App hat eine eingebaute, nachgebaute Konsole („Probelauf“).
set -x
mkdir -p shots
shot() { sleep "${2:-2}"; adb exec-out screencap -p > "shots/$1.png"; }
tap() { python3 trainingsbuch/tools/tap.py "$1"; }
PKG=de.bb6.trainingsbuch
adb install -r Trainingsbuch.apk
adb logcat -c
adb shell am start -n $PKG/.MainActivity; shot 01_start 5

# Probelauf: nachgebaute Konsole schickt ein 5-Minuten-Training im Zeitraffer (0,1 s je Sekunde)
adb shell am start -n $PKG/.MainActivity --es demo live300; shot 02_verbunden 3
shot 03_training_laeuft 8
adb shell settings put system accelerometer_rotation 0
adb shell settings put system user_rotation 1; shot 04_quer 4
adb shell settings put system user_rotation 0; sleep 2
shot 05_kurz_vor_ende 10
sleep 8
shot 06_nach_training 2
# Laufende Anzeige stoppen, sonst kann das Testwerkzeug nicht tippen
adb shell am start -n $PKG/.MainActivity --es demo stop; shot 06b_getrennt 3
tap "Meine Trainings"; shot 07_liste 2
tap "Laufband"; shot 08_einzelansicht 2
adb shell input swipe 300 1500 300 100; shot 09_einzelansicht_unten 1
adb shell input swipe 300 1500 300 100; sleep 1
tap "Verlauf als Tabelle"; shot 09b_verlauf_erlaubnis 2
tap "Allow" || tap "Zulassen"; shot 09c_verlauf_gespeichert 2
tap "OK"; sleep 1
adb shell input keyevent 4; sleep 1
adb shell input keyevent 4; sleep 1

# Beispieldaten und weitere Bildschirme
adb shell am start -n $PKG/.MainActivity --es demo seed; sleep 3
tap "Meine Trainings"; shot 10_liste_beispiele 2
adb shell input swipe 300 1500 300 100; adb shell input swipe 300 1500 300 100; sleep 1
tap "Als Tabelle"; shot 11_erlaubnis_frage 2
tap "Allow" || tap "Zulassen"; shot 11b_tabelle_gespeichert 2
tap "OK"; sleep 1
adb shell input keyevent 4; sleep 1
tap "Einheit: km"; shot 11c_meilen 2
tap "Meine Trainings"; shot 11d_liste_meilen 2
adb shell input keyevent 4; sleep 1
tap "Einheit: Meilen"; sleep 1
tap "Von Hand"; shot 12_von_hand 2
adb shell input keyevent 4; sleep 1
tap "Hilfe"; shot 13_hilfe 2
adb shell input keyevent 4; sleep 1
tap "Verbindungsprotokoll"; shot 14_protokoll 2
tap "Protokoll speichern"; shot 15_protokoll_gespeichert 2
tap "OK"; sleep 1
adb shell ls -la /sdcard/Download/ > shots/download_ordner.txt
adb shell cat /sdcard/Download/Trainingsbuch.csv > shots/Trainingsbuch.csv
adb shell 'cat /sdcard/Download/Trainingsbuch-Verlauf-*.csv' > shots/Verlauf.csv
adb logcat -d | grep -B2 -A30 "FATAL EXCEPTION" > shots/absturz.txt || true
ls -la shots
