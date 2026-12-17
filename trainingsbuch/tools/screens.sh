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
# Beispiel-Teilnehmer und -Programme; die nachgebaute Konsole wählt dann das erste Programm
adb shell am start -n $PKG/.MainActivity --es demo profiles; shot 01b_start_mit_profil 3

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
# Diagramm-Ansicht
tap "Diagramm groß"; shot 08b_diagramm 2
adb shell input swipe 500 700 520 700 600; shot 08c_diagramm_finger 1
tap "Watt"; sleep 1; tap "Steigung"; shot 08d_diagramm_mehr_kurven 2
tap "aus"; shot 08e_diagramm_ungeglaettet 2
adb shell settings put system user_rotation 1; shot 08f_diagramm_quer 4
adb shell input swipe 900 400 920 400 600; shot 08g_diagramm_quer_finger 1
adb shell settings put system user_rotation 0; sleep 3
adb shell input keyevent 4; sleep 1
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
# Alte LFconnect-Daten übernehmen (Test-Sicherung mit 40 erfundenen Trainings, 1 gelöscht)
python3 trainingsbuch/tools/make_test_backup.py lfconnect.ab
adb push lfconnect.ab /sdcard/Download/lfconnect.ab
tap "Meine Trainings"; sleep 1
adb shell input swipe 300 1500 300 100; adb shell input swipe 300 1500 300 100; sleep 1
tap "Speicherordner"; shot 15b_ordnerwahl 4
# Ordnerauswahl von Android: internen Speicher einblenden, ihn im Seitenmenü wählen, dann Download
python3 trainingsbuch/tools/tap.py "More options" && sleep 1 && python3 trainingsbuch/tools/tap.py "internal storage" || true; sleep 2
shot 15c_ordner_menue 1
python3 trainingsbuch/tools/tap.py "Android SDK" || python3 trainingsbuch/tools/tap.py "Internal" || true; sleep 3
python3 trainingsbuch/tools/tap.py "Download" || true; sleep 2; shot 15d_ordner_download 1
python3 trainingsbuch/tools/tap.py "SELECT" || python3 trainingsbuch/tools/tap.py "Auswählen" || true; sleep 2
python3 trainingsbuch/tools/tap.py "ALLOW" || true; shot 15e_ordner_gewaehlt 3
tap "OK" || true; sleep 1; shot 15f_liste_mit_ordner 1
adb shell input swipe 300 1500 300 100; sleep 1
tap "Alte Trainings"; shot 16_import_frage 2
tap "Datei auswählen"; shot 16b_dateiauswahl 4
adb shell input keyevent 4; sleep 2
adb shell am start -n $PKG/.MainActivity --es import /sdcard/Download/lfconnect.ab; shot 17_import_fertig 4
tap "OK"; shot 17b_liste_nach_import 2
adb shell am start -n $PKG/.MainActivity --es import /sdcard/Download/lfconnect.ab; shot 17c_import_nochmal 4
tap "OK"; sleep 1
adb shell input keyevent 4; sleep 1
# Übersicht
tap "Übersicht"; shot 18_uebersicht_woche 2
tap "Monat"; shot 18b_uebersicht_monat 2
tap "Strecke"; shot 18c_monat_strecke 2
tap "Jahr"; shot 18d_jahr_strecke 2
tap "Tag"; sleep 1; tap "Dauer"; shot 18e_tag_dauer 2
tap "früher"; shot 18f_tag_frueher 2
tap "Woche"; sleep 1
adb shell input tap 300 760; shot 18g_woche_ausgewaehlt 2
adb shell settings put system user_rotation 1; shot 18h_uebersicht_quer 4
adb shell settings put system user_rotation 0; sleep 3
# Ausgewähltes Datum bleibt beim Wechsel des Zeitraums
tap "Jahr"; sleep 1
adb shell input tap 880 900; shot 19_jahr_vorjahr_gewaehlt 2
tap "Monat"; shot 19b_monat_bleibt_im_vorjahr 2
tap "Woche"; shot 19c_woche_bleibt 2
tap "Jahr"; shot 19d_zurueck_zum_jahr 2
adb shell input keyevent 4; sleep 1
# Teilnehmer und Programme
tap "verwalten"; shot 20_teilnehmer 2
adb shell input keyevent 4; sleep 1
tap "Meine Programme"; shot 21_programme 2
tap "Intervalle"; shot 22_programm_intervalle 2
adb shell input swipe 300 1500 300 300; shot 22b_programm_intervalle_unten 1
adb shell input keyevent 4; sleep 1
tap "Berg 30"; shot 22c_programm_zeit 2
adb shell input keyevent 4; sleep 1
adb shell input keyevent 4; sleep 1
tap "wechseln"; shot 23_wer_trainiert 2
tap "Lena"; shot 23b_start_lena 2
tap "Meine Programme"; shot 23c_programme_lena 2
adb shell input keyevent 4; sleep 1
tap "wechseln"; sleep 1; tap "Papa"; sleep 1
tap "Von Hand"; shot 12_von_hand 2
adb shell input keyevent 4; sleep 1
tap "Hilfe"; shot 13_hilfe 2
adb shell input swipe 300 1500 300 100; adb shell input swipe 300 1500 300 100; sleep 1
tap "Nach neuer Version"; shot 13b_update_pruefung 6
tap "OK"; sleep 1
tap "Bluetooth-Suche"; shot 13c_bluetooth 2
tap "Suche starten"; shot 13d_bluetooth_suche 3
tap "Allow" || tap "Zulassen" || true; shot 13e_bluetooth_erlaubnis 4
adb shell input keyevent 4; sleep 1
adb shell input keyevent 4; sleep 1
tap "Verbindungsprotokoll"; shot 14_protokoll 2
tap "Protokoll speichern"; shot 15_protokoll_gespeichert 2
tap "OK"; sleep 1
adb shell ls -la /sdcard/Download/ > shots/download_ordner.txt
adb shell cat /sdcard/Download/Trainingsbuch.csv > shots/Trainingsbuch.csv
adb shell 'cat /sdcard/Download/Trainingsbuch-Verlauf-*.csv' > shots/Verlauf.csv
adb shell 'cat /sdcard/Download/Trainingsbuch-Protokoll-*.txt' > shots/Protokoll.txt
# Netzwerkspeicher per Windows-Freigabe (SMB) wie WD My Cloud: Samba auf dem Rechner, vom Emulator aus 10.0.2.2
sudo apt-get install -y -qq samba > /dev/null 2>&1 || true
sudo useradd -M tester 2>/dev/null || true
mkdir -p smbroot/Training && chmod -R 777 smbroot
cat > smb.conf <<CONF
[global]
  workgroup = WORKGROUP
  server min protocol = SMB2_02
  map to guest = never
  smb ports = 4455
  log file = $PWD/shots/smbd.log
  pid directory = /tmp/tsmb
  lock directory = /tmp/tsmb/lock
  state directory = /tmp/tsmb/state
  cache directory = /tmp/tsmb/cache
  private dir = /tmp/tsmb/priv
  ncalrpc dir = /tmp/tsmb/ncalrpc
[Training]
  path = $PWD/smbroot/Training
  read only = no
  valid users = tester
  force user = $(whoami)
CONF
sudo mkdir -p /tmp/tsmb/lock /tmp/tsmb/state /tmp/tsmb/cache /tmp/tsmb/priv /tmp/tsmb/ncalrpc /run/samba
printf 'geheim1\ngeheim1\n' | sudo smbpasswd -c smb.conf -s -a tester || true
(sudo smbd -s smb.conf -D < /dev/null > /dev/null 2>&1 &)
sleep 3
(ss -ltnp 2>/dev/null | grep 4455; sudo cat shots/smbd.log | tail -20; ls -la smbroot) > shots/smb_diag.txt 2>&1 || true
tap "Meine Trainings"; sleep 1
adb shell input swipe 300 1500 300 100; sleep 1
tap "Netzwerkspeicher"; shot 25_netzwerkspeicher 2
adb shell am start -n $PKG/.MainActivity --es demo dav --es davUrl smb://10.0.2.2:4455/Training --es davUser tester --es davPass geheim1
shot 25b_abgleich_fertig 8
ls -la smbroot/Training > shots/smb_inhalt.txt
tap "OK"; sleep 1
python3 trainingsbuch/tools/dav_add_remote.py smbroot/Training >> shots/smb_inhalt.txt
tap "Jetzt abgleichen"; shot 25c_abgleich_holt 6
tap "OK"; sleep 1
adb shell input keyevent 4; sleep 1; shot 25d_liste_mit_fremdem 2
# falsches Passwort muss verständlich gemeldet werden
adb shell am start -n $PKG/.MainActivity --es demo dav --es davUrl smb://10.0.2.2:4455/Training --es davUser tester --es davPass falsch
shot 25e_falsches_passwort 8
tap "OK"; sleep 1
adb shell am start -n $PKG/.MainActivity --es demo dav --es davUrl smb://10.0.2.2:4455/Training --es davUser tester --es davPass geheim1
sleep 8; tap "OK"; sleep 1
adb shell input keyevent 4; sleep 1
adb shell input keyevent 4; sleep 1
# Update-Download testen: lädt die Version von GitHub und öffnet den Installer
adb shell am start -n $PKG/.MainActivity --es update laden; shot 24_update_laden 3
shot 24b_installer 10
adb shell input keyevent 4; sleep 1
adb logcat -d | grep -B2 -A30 "FATAL EXCEPTION" > shots/absturz.txt || true
adb logcat -d -s Trainingsbuch:W > shots/logcat_abgleich.txt || true
sudo chmod -R a+r shots || true
ls -la shots
