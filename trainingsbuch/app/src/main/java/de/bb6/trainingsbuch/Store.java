package de.bb6.trainingsbuch;

import android.content.Context;
import android.os.Environment;

import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.Charset;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/** Speichert Trainings als kleine Dateien im App-Speicher und exportiert sie als Tabelle. */
public final class Store {
    private static final Charset UTF8 = Charset.forName("UTF-8");

    private Store() {
    }

    private static File dir(Context c) {
        File d = new File(c.getFilesDir(), "trainings");
        if (!d.exists()) d.mkdirs();
        return d;
    }

    public static synchronized void save(Context c, Workout w) {
        w.modified = System.currentTimeMillis();
        saveRaw(c, w);
    }

    /** Speichern, ohne die Änderungszeit zu setzen (für Daten, die vom Netzwerkspeicher kommen). */
    public static synchronized void saveRaw(Context c, Workout w) {
        try {
            write(new File(dir(c), w.id + ".json"), w.toJson().toString());
        } catch (Exception e) {
            Link.get().log("! Speichern fehlgeschlagen: " + e);
        }
    }

    public static synchronized void delete(Context c, Workout w) {
        Sync.markDeleted(c, w.id);
        deleteRaw(c, w.id);
    }

    public static synchronized void deleteRaw(Context c, long id) {
        //noinspection ResultOfMethodCallIgnored
        new File(dir(c), id + ".json").delete();
    }

    public static synchronized List<Workout> all(Context c) {
        List<Workout> list = new ArrayList<>();
        File[] files = dir(c).listFiles();
        if (files != null) {
            for (File f : files) {
                if (!f.getName().endsWith(".json")) continue;
                try {
                    list.add(Workout.fromJson(new JSONObject(read(f))));
                } catch (Exception e) {
                    Link.get().log("! Datei " + f.getName() + " unlesbar: " + e);
                }
            }
        }
        Collections.sort(list, (a, b) -> Long.compare(b.start, a.start));
        return list;
    }

    /** Nur die Trainings eines Profils. */
    public static List<Workout> all(Context c, int profile) {
        List<Workout> out = new ArrayList<>();
        for (Workout w : all(c)) if (w.profile == profile) out.add(w);
        return out;
    }

    public static Workout find(Context c, long id) {
        File f = new File(dir(c), id + ".json");
        if (!f.exists()) return null;
        try {
            return Workout.fromJson(new JSONObject(read(f)));
        } catch (Exception e) {
            return null;
        }
    }

    /** Ordner „Download“ des Tablets (sichtbar am PC, bleibt beim Deinstallieren erhalten). */
    public static File downloads() {
        File d = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS);
        if (!d.exists()) d.mkdirs();
        return d;
    }

    public static File exportCsv(Context c, boolean miles) throws IOException {
        StringBuilder sb = new StringBuilder();
        String unit = miles ? "Meilen" : "km";
        double f = miles ? AutoExport.KM_TO_MILES : 1.0;
        sb.append("Profil;Datum;Uhrzeit;Gerät;Quelle;Programm;Dauer (min);Strecke (").append(unit)
                .append(");Kalorien;Puls Durchschnitt;Puls max;Tempo Durchschnitt (" + (miles ? "mph" : "km/h") + ");U/min Durchschnitt;Höhe/Stufen;Notiz\n");
        SimpleDateFormat d = new SimpleDateFormat("dd.MM.yyyy", Locale.GERMANY);
        SimpleDateFormat t = new SimpleDateFormat("HH:mm", Locale.GERMANY);
        java.util.Map<Integer, String> names = new java.util.HashMap<>();
        for (Profiles.Profile p : Profiles.all(c)) names.put(p.id, p.name);
        for (Workout w : all(c)) {
            Date date = new Date(w.start);
            sb.append(clean(names.get(w.profile))).append(';')
                    .append(d.format(date)).append(';').append(t.format(date)).append(';')
                    .append(clean(w.device)).append(';').append(clean(w.source)).append(';').append(clean(w.program)).append(';')
                    .append(dec(w.durationSec / 60.0)).append(';').append(dec(w.distance * f)).append(';')
                    .append(w.calories).append(';').append(w.avgHr).append(';').append(w.maxHr).append(';')
                    .append(dec(w.avgSpeed * f)).append(';').append(w.avgRpm).append(';').append(w.climbed).append(';')
                    .append(clean(w.note)).append('\n');
        }
        // Mit BOM, damit Excel die Umlaute richtig anzeigt
        return writeSomewhere(c, "Trainingsbuch.csv", "\uFEFF" + sb);
    }

    /**
     * Verlauf eines Trainings als Tabelle: Mittelwerte über Abschnitte von {@code step} Sekunden
     * (Puls, Tempo, Steigung, Stufe, Watt, U/min), Strecke und Kalorien jeweils am Abschnittsende.
     */
    public static File exportSeries(Context c, Workout w, boolean miles, int step) throws IOException {
        double f = miles ? AutoExport.KM_TO_MILES : 1.0;
        String du = miles ? "Meilen" : "km", su = miles ? "mph" : "km/h";
        StringBuilder sb = new StringBuilder("\uFEFF");
        sb.append("Training vom ").append(new SimpleDateFormat("dd.MM.yyyy HH:mm", Locale.GERMANY).format(new Date(w.start)))
                .append(" – ").append(clean(w.device)).append(" – Mittelwerte je ").append(step).append(" Sekunden\n");
        sb.append("Zeit (s);Zeit (min:s);Puls;Tempo (").append(su).append(");Steigung (%);Stufe;Watt;U/min;Strecke (")
                .append(du).append(");Kalorien\n");
        int i = 0;
        List<int[]> sm = w.samples;
        while (i < sm.size()) {
            int bucket = (Math.max(sm.get(i)[0], 1) - 1) / step;
            int end = (bucket + 1) * step;
            double hr = 0, spd = 0, inc = 0, lvl = 0, watt = 0, rpm = 0;
            int n = 0, nHr = 0;
            int[] last = sm.get(i);
            while (i < sm.size() && (Math.max(sm.get(i)[0], 1) - 1) / step == bucket) {
                int[] x = sm.get(i);
                if (x[1] > 0) {
                    hr += x[1];
                    nHr++;
                }
                spd += x[2];
                inc += x[3];
                lvl += x[4];
                watt += x[5];
                rpm += x[6];
                n++;
                last = x;
                i++;
            }
            int t = Math.min(end, last[0]);
            sb.append(t).append(';').append(String.format(Locale.GERMANY, "%d:%02d", t / 60, t % 60)).append(';')
                    .append(nHr > 0 ? String.valueOf(Math.round(hr / nHr)) : "").append(';')
                    .append(dec(spd / n / 10.0 * f)).append(';')
                    .append(dec(inc / n / 10.0)).append(';')
                    .append(dec(lvl / n)).append(';')
                    .append(Math.round(watt / n)).append(';')
                    .append(Math.round(rpm / n)).append(';')
                    .append(dec(last[7] / 100.0 * f)).append(';')
                    .append(last[8]).append('\n');
        }
        String name = "Trainingsbuch-Verlauf-"
                + new SimpleDateFormat("yyyy-MM-dd-HHmm", Locale.GERMANY).format(new Date(w.start)) + ".csv";
        return writeSomewhere(c, name, sb.toString());
    }

    public static File exportLog(Context c, String text) throws IOException {
        String name = "Trainingsbuch-Protokoll-"
                + new SimpleDateFormat("yyyy-MM-dd-HHmm", Locale.GERMANY).format(new Date()) + ".txt";
        return writeSomewhere(c, name, text);
    }

    /** Wo zuletzt gespeichert wurde, als Text für die Meldung. */
    public static volatile String lastWhere = "";

    /**
     * In den selbst gewählten Ordner schreiben (falls eingestellt) und zusätzlich nach „Download“;
     * klappt „Download“ nicht, in den App-Ordner auf dem Speicher.
     */
    private static File writeSomewhere(Context c, String name, String text) throws IOException {
        String folder = null;
        try {
            String mime = name.endsWith(".csv") ? "text/csv" : "text/plain";
            if (Folder.write(c, name, text, mime)) folder = Folder.label(c) + "/" + name;
        } catch (Exception e) {
            Link.get().log("! Gewählter Ordner nicht beschreibbar: " + e.getMessage());
        }
        if (folder != null && !AutoExport.allowed(c)) {
            lastWhere = folder;
            return null;
        }
        File f = writeLocal(c, name, text);
        lastWhere = (folder != null ? folder + "\n\nund " : "") + shortPath(f);
        return f;
    }

    static String shortPath(File f) {
        String p = f.getAbsolutePath();
        int i = p.indexOf("/0/");
        return i >= 0 ? "Interner Speicher/" + p.substring(i + 3) : p;
    }

    private static File writeLocal(Context c, String name, String text) throws IOException {
        try {
            File f = new File(downloads(), name);
            write(f, text);
            return f;
        } catch (IOException e) {
            Link.get().log("! Download-Ordner nicht beschreibbar: " + e.getMessage());
            File dir = c.getExternalFilesDir(null);
            if (dir == null) throw e;
            if (!dir.exists()) dir.mkdirs();
            File f = new File(dir, name);
            write(f, text);
            return f;
        }
    }

    private static String clean(String s) {
        return s == null ? "" : s.replace(';', ',').replace('\n', ' ');
    }

    private static String dec(double v) {
        return String.format(Locale.GERMANY, "%.2f", v);
    }

    static void write(File f, String s) throws IOException {
        File tmp = new File(f.getPath() + ".tmp");
        OutputStream o = new FileOutputStream(tmp);
        try {
            o.write(s.getBytes(UTF8));
        } finally {
            o.close();
        }
        if (!tmp.renameTo(f)) {
            //noinspection ResultOfMethodCallIgnored
            f.delete();
            if (!tmp.renameTo(f)) throw new IOException("Umbenennen fehlgeschlagen");
        }
    }

    static String read(File f) throws IOException {
        InputStream in = new FileInputStream(f);
        try {
            byte[] b = new byte[(int) f.length()];
            int off = 0;
            while (off < b.length) {
                int n = in.read(b, off, b.length - off);
                if (n < 0) break;
                off += n;
            }
            return new String(b, 0, off, UTF8);
        } finally {
            in.close();
        }
    }
}
