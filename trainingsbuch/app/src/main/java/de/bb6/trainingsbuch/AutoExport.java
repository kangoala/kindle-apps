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

    /** Meilen statt km anzeigen? Die Konsole liefert immer km; umgerechnet wird nur für die Anzeige. */
    public static double factor(Context c) {
        return miles(c) ? KM_TO_MILES : 1.0;
    }

    public static final double KM_TO_MILES = 0.621371;

    public static void run(Context c) {
        run(c, null);
    }

    /** Gesamttabelle und – für ein gerade gespeichertes Training – dessen Verlauf schreiben. */
    public static void run(Context c, Workout w) {
        if (!allowed(c) && Folder.get(c) == null) return;
        try {
            Store.exportCsv(c, miles(c));
            if (w != null && w.samples.size() > 1) Store.exportSeries(c, w, miles(c), 5);
        } catch (Exception e) {
            Link.get().log("! Tabelle nicht gespeichert: " + e);
        }
    }
}
