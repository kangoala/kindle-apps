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
        try {
            write(new File(dir(c), w.id + ".json"), w.toJson().toString());
        } catch (Exception e) {
            Link.get().log("! Speichern fehlgeschlagen: " + e);
        }
    }

    public static synchronized void delete(Context c, Workout w) {
        //noinspection ResultOfMethodCallIgnored
        new File(dir(c), w.id + ".json").delete();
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
        sb.append("Datum;Uhrzeit;Gerät;Quelle;Dauer (min);Strecke (").append(unit)
                .append(");Kalorien;Puls Durchschnitt;Puls max;Tempo Durchschnitt;Höhe/Stufen;Notiz\n");
        SimpleDateFormat d = new SimpleDateFormat("dd.MM.yyyy", Locale.GERMANY);
        SimpleDateFormat t = new SimpleDateFormat("HH:mm", Locale.GERMANY);
        for (Workout w : all(c)) {
            Date date = new Date(w.start);
            sb.append(d.format(date)).append(';').append(t.format(date)).append(';')
                    .append(clean(w.device)).append(';').append(clean(w.source)).append(';')
                    .append(dec(w.durationSec / 60.0)).append(';').append(dec(w.distance)).append(';')
                    .append(w.calories).append(';').append(w.avgHr).append(';').append(w.maxHr).append(';')
                    .append(dec(w.avgSpeed)).append(';').append(w.climbed).append(';')
                    .append(clean(w.note)).append('\n');
        }
        File f = new File(downloads(), "Trainingsbuch.csv");
        // Mit BOM, damit Excel die Umlaute richtig anzeigt
        write(f, "﻿" + sb);
        return f;
    }

    public static File exportLog(Context c, String text) throws IOException {
        String name = "Trainingsbuch-Protokoll-"
                + new SimpleDateFormat("yyyy-MM-dd-HHmm", Locale.GERMANY).format(new Date()) + ".txt";
        return writeSomewhere(c, name, text);
    }

    /** Erst in „Download“ schreiben; klappt das nicht, in den App-Ordner auf dem Speicher. */
    private static File writeSomewhere(Context c, String name, String text) throws IOException {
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
