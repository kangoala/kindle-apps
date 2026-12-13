package de.bb6.trainingsbuch;

import android.Manifest;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.os.Build;

/** Schreibt nach jedem Training die Tabelle in den Download-Ordner, wenn das erlaubt ist. */
public final class AutoExport {
    private AutoExport() {
    }

    public static boolean allowed(Context c) {
        return Build.VERSION.SDK_INT < 23
                || c.checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED;
    }

    public static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences("einstellungen", Context.MODE_PRIVATE);
    }

    public static boolean miles(Context c) {
        return prefs(c).getBoolean("meilen", false);
    }

    public static void run(Context c) {
        if (!allowed(c)) return;
        try {
            Store.exportCsv(c, miles(c));
        } catch (Exception e) {
            Link.get().log("! Tabelle nicht gespeichert: " + e);
        }
    }
}
