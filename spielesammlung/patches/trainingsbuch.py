# Anpassungen am Trainingsbuch für die Spielesammlung und neue Android-Versionen (bis 15).
# Wird von tools/sync_games.py auf die Kopie in gen/trainingsbuch angewendet; das Original bleibt unverändert.
# Jede Ersetzung wird übersprungen, wenn das Trainingsbuch die Änderung schon selbst enthält.
import os

PKG = "de/bb6/trainingsbuch/"


def apply(main):
    java = os.path.join(main, "java", PKG)

    def edit(rel, pairs, base=java):
        path = os.path.join(base, rel)
        text = open(path, encoding="utf-8").read()
        for old, new, done in pairs:
            if done in text:
                continue
            if old not in text:
                raise SystemExit(f"patches/trainingsbuch.py: Stelle in {rel} nicht gefunden:\n{old[:200]}")
            text = text.replace(old, new, 1)
        open(path, "w", encoding="utf-8").write(text)

    # Dienst während der Verbindung: Android 8+ braucht einen Benachrichtigungskanal,
    # Android 12+ eine feste PendingIntent-Art, Android 14+ eine Dienst-Art.
    open(os.path.join(java, "LinkService.java"), "w", encoding="utf-8").write('''package de.bb6.trainingsbuch;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.IBinder;
import android.os.PowerManager;

/** Hält die App im Hintergrund am Leben, solange die Konsole verbunden ist. */
public class LinkService extends Service {
    private static final String CHANNEL = "verbindung";
    private PowerManager.WakeLock wake;

    @Override
    @SuppressWarnings("deprecation")
    public int onStartCommand(Intent intent, int flags, int startId) {
        Intent open = new Intent(this, MainActivity.class);
        open.setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP);
        PendingIntent pi = PendingIntent.getActivity(this, 0, open,
                Build.VERSION.SDK_INT >= 23 ? PendingIntent.FLAG_IMMUTABLE : 0);
        Notification.Builder b;
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
            nm.createNotificationChannel(new NotificationChannel(CHANNEL, "Verbindung zur Konsole",
                    NotificationManager.IMPORTANCE_LOW));
            b = new Notification.Builder(this, CHANNEL);
        } else {
            b = new Notification.Builder(this);
        }
        Notification n = b.setSmallIcon(android.R.drawable.stat_sys_data_bluetooth)
                .setContentTitle("Trainingsbuch")
                .setContentText("Mit der Konsole verbunden – Training wird aufgezeichnet")
                .setContentIntent(pi)
                .setOngoing(true)
                .build();
        try {
            if (Build.VERSION.SDK_INT >= 29) {
                startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE);
            } else {
                startForeground(1, n);
            }
        } catch (Exception e) {
            // Android erlaubt den Vordergrund-Dienst gerade nicht: Aufzeichnung läuft trotzdem, solange die App offen ist
        }
        if (wake == null) {
            PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
            wake = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "trainingsbuch:verbindung");
            wake.acquire(4 * 60 * 60 * 1000L);
        }
        return START_NOT_STICKY;
    }

    @Override
    public void onDestroy() {
        if (wake != null && wake.isHeld()) wake.release();
        wake = null;
        stopForeground(true);
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
''')

    edit("Link.java", [(
        "            app.startService(i);",
        "            if (android.os.Build.VERSION.SDK_INT >= 26) app.startForegroundService(i);\n"
        "            else app.startService(i);",
        "startForegroundService(i)")])

    edit("AutoExport.java", [(
        "        return Build.VERSION.SDK_INT < 23\n",
        "        // Ab Android 11 darf jede App ohne Erlaubnis in den Download-Ordner schreiben\n"
        "        return Build.VERSION.SDK_INT < 23 || Build.VERSION.SDK_INT >= 30\n",
        "SDK_INT >= 30")])

    edit("MainActivity.java", [
        # USB-Erlaubnis: Android 12+ verlangt eine veränderbare PendingIntent mit festem Empfänger
        ("PendingIntent.getBroadcast(this, 0, new Intent(ACTION_PERMISSION), 0);",
         "PendingIntent.getBroadcast(this, 0, new Intent(ACTION_PERMISSION).setPackage(getPackageName()),\n"
         "                    Build.VERSION.SDK_INT >= 31 ? PendingIntent.FLAG_MUTABLE : 0);",
         ".setPackage(getPackageName())"),
        # Android 13+: Empfänger muss sagen, ob andere Apps ihn erreichen dürfen
        ("        registerReceiver(usbReceiver, f);\n",
         "        if (Build.VERSION.SDK_INT >= 33) registerReceiver(usbReceiver, f, RECEIVER_NOT_EXPORTED);\n"
         "        else registerReceiver(usbReceiver, f);\n",
         "RECEIVER_NOT_EXPORTED"),
        # Bluetooth-Suche: ab Android 12 eigene Erlaubnisse statt nur Standort
        ("        if (Build.VERSION.SDK_INT >= 23 && checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION)\n"
         "                != android.content.pm.PackageManager.PERMISSION_GRANTED) {\n"
         "            requestPermissions(new String[]{Manifest.permission.ACCESS_COARSE_LOCATION}, REQ_LOCATION);",
         "        if (Build.VERSION.SDK_INT >= 23 && !btAllowed()) {\n"
         "            requestPermissions(btPermissions(), REQ_LOCATION);",
         "requestPermissions(btPermissions()"),
        ("            if (Build.VERSION.SDK_INT >= 23 && checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION)\n"
         "                    == android.content.pm.PackageManager.PERMISSION_GRANTED) startBtScan();",
         "            if (Build.VERSION.SDK_INT >= 23 && btAllowed()) startBtScan();",
         "&& btAllowed()) startBtScan();"),
        ("    private void withStorage(Runnable r) {",
         "    private String[] btPermissions() {\n"
         "        if (Build.VERSION.SDK_INT >= 31) {\n"
         "            return new String[]{\"android.permission.BLUETOOTH_SCAN\", \"android.permission.BLUETOOTH_CONNECT\",\n"
         "                    Manifest.permission.ACCESS_FINE_LOCATION};\n"
         "        }\n"
         "        return new String[]{Manifest.permission.ACCESS_COARSE_LOCATION};\n"
         "    }\n\n"
         "    private boolean btAllowed() {\n"
         "        if (Build.VERSION.SDK_INT < 23) return true;\n"
         "        for (String p : btPermissions()) {\n"
         "            if (checkSelfPermission(p) != android.content.pm.PackageManager.PERMISSION_GRANTED) return false;\n"
         "        }\n"
         "        return true;\n"
         "    }\n\n"
         "    private void withStorage(Runnable r) {",
         "private String[] btPermissions()"),
        # Android 4.4 kennt GridLayout.spec(.., Gewicht) noch nicht (sonst Absturz beim Start)
        ("GridLayout.spec(i / cols, 1f), GridLayout.spec(i % cols, 1f));\n            lp.width = 0;",
         "gspec(i / cols), gspec(i % cols));\n            lp.width = gwidth(cols);",
         "gspec(i / cols)"),
        ("GridLayout.spec(i / nCols, 1f), GridLayout.spec(i % nCols, 1f));\n            gl.width = 0;",
         "gspec(i / nCols), gspec(i % nCols));\n            gl.width = gwidth(nCols);",
         "gspec(i / nCols)"),
        ("    private String[] btPermissions() {",
         "    private static GridLayout.Spec gspec(int i) {\n"
         "        return Build.VERSION.SDK_INT >= 21 ? GridLayout.spec(i, 1f) : GridLayout.spec(i);\n"
         "    }\n\n"
         "    private int gwidth(int cols) {\n"
         "        if (Build.VERSION.SDK_INT >= 21) return 0;\n"
         "        return (getResources().getDisplayMetrics().widthPixels - Ui.dp(this, 48)) / cols - Ui.dp(this, 12);\n"
         "    }\n\n"
         "    private String[] btPermissions() {",
         "private static GridLayout.Spec gspec"),
        # In der Sammlung kommen Updates über die Spielesammlung, nicht über das Trainingsbuch selbst
        ("    private void checkUpdateNow() {\n",
         "    private void checkUpdateNow() {\n"
         "        if (!\"de.bb6.trainingsbuch\".equals(getPackageName())) {\n"
         "            toast(\"Updates kommen über die Spielesammlung (dort „Nach Updates suchen“).\");\n"
         "            return;\n"
         "        }\n",
         "Updates kommen über die Spielesammlung"),
    ])

    edit("Updater.java", [
        ("    public static boolean shouldCheck(Context c) {\n",
         "    public static boolean shouldCheck(Context c) {\n"
         "        if (!\"de.bb6.trainingsbuch\".equals(c.getPackageName())) return false;\n",
         "c.getPackageName())) return false;"),
        ("    public static String newerVersion(Context c) {\n",
         "    public static String newerVersion(Context c) {\n"
         "        if (!\"de.bb6.trainingsbuch\".equals(c.getPackageName())) return null;\n",
         "c.getPackageName())) return null;"),
    ])

    edit("AndroidManifest.xml", [
        ('android:name="de.bb6.trainingsbuch.LinkService"',
         'android:name="de.bb6.trainingsbuch.LinkService" android:foregroundServiceType="connectedDevice"',
         'foregroundServiceType'),
    ], base=main)
