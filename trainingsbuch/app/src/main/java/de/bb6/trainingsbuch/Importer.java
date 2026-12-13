package de.bb6.trainingsbuch;

import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.Locale;
import java.util.zip.InflaterInputStream;

/**
 * Übernimmt alte Trainings aus der Hersteller-App (LFconnect).
 * <p>
 * Eingabe ist entweder eine Android-Sicherung ({@code adb backup}, Datei *.ab, ohne Passwort)
 * oder direkt die Datenbankdatei {@code lifefitness.db}. Gelesen wird die Tabelle {@code userResults}
 * (eine Zeile je Training: Datum, Dauer, Strecke, Kalorien, Puls …). Verlaufskurven speichert die
 * alte App nicht auf dem Handy, deshalb kommen nur die Gesamtwerte herüber.
 */
public final class Importer {
    private Importer() {
    }

    public static final class Result {
        public int found;
        public int imported;
        public int skipped;
        public String error;
        public long first, last;
    }

    public static Result run(Context c, InputStream raw) {
        Result r = new Result();
        File db = new File(c.getCacheDir(), "lfconnect-import.db");
        try {
            BufferedInputStream in = new BufferedInputStream(raw, 65536);
            in.mark(64);
            byte[] head = new byte[16];
            int n = readFully(in, head);
            in.reset();
            String h = new String(head, 0, n, "ISO-8859-1");
            if (h.startsWith("SQLite format 3")) {
                copy(in, db);
            } else if (h.startsWith("ANDROID BACKUP")) {
                if (!extractFromBackup(in, db)) {
                    r.error = "In der Sicherung steckt keine LFconnect-Datenbank. Wurde beim Sichern "
                            + "der richtige App-Name (com.lf.lfconnect.basic) angegeben?";
                    return r;
                }
            } else {
                r.error = "Diese Datei kenne ich nicht. Bitte die Sicherungsdatei (Endung .ab) "
                        + "oder die Datei lifefitness.db auswählen.";
                return r;
            }
            readDatabase(c, db, r);
        } catch (EncryptedException e) {
            r.error = "Die Sicherung ist mit einem Passwort verschlüsselt. Bitte noch einmal sichern "
                    + "und am Handy das Passwortfeld leer lassen.";
        } catch (Exception e) {
            Link.get().log("! Import fehlgeschlagen: " + e);
            r.error = "Die Datei ließ sich nicht lesen (" + e.getMessage() + ").";
        } finally {
            try {
                raw.close();
            } catch (IOException ignored) {
            }
            //noinspection ResultOfMethodCallIgnored
            db.delete();
            //noinspection ResultOfMethodCallIgnored
            new File(db.getPath() + "-journal").delete();
        }
        return r;
    }

    private static final class EncryptedException extends IOException {
    }

    /** Android-Sicherung: 4 Kopfzeilen, danach (meist gepackt) ein tar-Archiv. */
    private static boolean extractFromBackup(InputStream in, File out) throws IOException {
        String magic = line(in), version = line(in), compressed = line(in), enc = line(in);
        Link.get().log("Import: Sicherung " + magic + " v" + version + ", gepackt=" + compressed + ", Schlüssel=" + enc);
        if (!"none".equals(enc)) throw new EncryptedException();
        InputStream tar = "1".equals(compressed) ? new InflaterInputStream(in) : in;
        byte[] hdr = new byte[512];
        while (true) {
            if (readFully(tar, hdr) < 512) return false;
            if (allZero(hdr)) return false;
            String name = cString(hdr, 0, 100);
            String prefix = cString(hdr, 345, 155);
            if (!prefix.isEmpty()) name = prefix + "/" + name;
            long size = octal(hdr, 124, 12);
            long padded = (size + 511) / 512 * 512;
            if (name.endsWith("/db/lifefitness.db") || name.equals("lifefitness.db")) {
                try (OutputStream o = new FileOutputStream(out)) {
                    byte[] buf = new byte[65536];
                    long left = size;
                    while (left > 0) {
                        int k = tar.read(buf, 0, (int) Math.min(buf.length, left));
                        if (k < 0) throw new IOException("Datei endet zu früh");
                        o.write(buf, 0, k);
                        left -= k;
                    }
                }
                Link.get().log("Import: " + name + " (" + size + " Bytes) gefunden");
                return true;
            }
            Link.get().log("Import: überspringe " + name);
            skip(tar, padded);
        }
    }

    private static void readDatabase(Context c, File file, Result r) {
        SQLiteDatabase db = SQLiteDatabase.openDatabase(file.getPath(), null, SQLiteDatabase.OPEN_READONLY);
        try (Cursor cur = db.rawQuery("SELECT * FROM userResults ORDER BY workout_date", null)) {
            while (cur.moveToNext()) {
                if (getInt(cur, "deleted") == 1) continue;
                long date = getLong(cur, "workout_date");
                if (date <= 0) continue;
                if (date < 100000000000L) date *= 1000; // Sekunden statt Millisekunden
                r.found++;
                if (r.first == 0 || date < r.first) r.first = date;
                if (date > r.last) r.last = date;
                if (Store.find(c, date) != null) {
                    r.skipped++;
                    continue;
                }
                Workout w = new Workout();
                w.id = date;
                w.start = date;
                w.source = "LFconnect";
                w.profile = Profiles.activeId(c);
                w.device = device(getString(cur, "workouteq_name"), getInt(cur, "equipment_id"));
                w.durationSec = (int) Math.round(getDouble(cur, "duration_seconds"));
                w.distance = Math.round(getDouble(cur, "distance_meters") / 10.0) / 100.0;
                w.calories = (int) Math.round(getDouble(cur, "calories"));
                w.avgHr = (int) Math.round(getDouble(cur, "heart_rate"));
                w.maxHr = w.avgHr;
                w.avgSpeed = Math.round(getDouble(cur, "speed_kph") * 10) / 10.0;
                w.maxSpeed = w.avgSpeed;
                w.climbed = (int) Math.round(getDouble(cur, "distance_climbed"));
                String xml = getString(cur, "request_content");
                if (xml != null && xml.contains("<workout-summary>")) {
                    w.resultXml = xml;
                    w.fillFromSummary();
                }
                if (w.avgSpeed == 0 && w.distance > 0 && w.durationSec > 0) {
                    w.avgSpeed = Math.round(w.distance / (w.durationSec / 3600.0) * 10) / 10.0;
                    w.maxSpeed = w.avgSpeed;
                }
                int level = getInt(cur, "level");
                if (level > 0) w.note = "Stufe " + level;
                Store.save(c, w);
                r.imported++;
            }
        } finally {
            db.close();
        }
        Link.get().log(String.format(Locale.GERMANY, "Import: %d Trainings gefunden, %d übernommen, %d schon vorhanden",
                r.found, r.imported, r.skipped));
    }

    static String device(String name, int equipmentId) {
        String n = name == null ? "" : name.trim();
        String l = n.toLowerCase(Locale.ROOT);
        if (l.contains("tread") || l.contains("lauf")) return "Laufband";
        if (l.contains("ellip") || l.contains("cross")) return "Crosstrainer";
        if (l.contains("bike") || l.contains("cycle") || l.contains("rad")) return "Fahrrad";
        if (l.contains("climb") || l.contains("step")) return "Stepper";
        if (l.contains("row")) return "Rudergerät";
        if (!n.isEmpty()) return n;
        return equipmentId > 0 ? "Gerät " + equipmentId : "Gerät";
    }

    // ---------- kleine Helfer ----------

    private static int col(Cursor c, String name) {
        return c.getColumnIndex(name);
    }

    private static String getString(Cursor c, String name) {
        int i = col(c, name);
        return i < 0 || c.isNull(i) ? null : c.getString(i);
    }

    private static long getLong(Cursor c, String name) {
        int i = col(c, name);
        if (i < 0 || c.isNull(i)) return 0;
        try {
            return c.getLong(i);
        } catch (Exception e) {
            return 0;
        }
    }

    private static int getInt(Cursor c, String name) {
        return (int) getLong(c, name);
    }

    private static double getDouble(Cursor c, String name) {
        int i = col(c, name);
        if (i < 0 || c.isNull(i)) return 0;
        try {
            double d = c.getDouble(i);
            return Double.isNaN(d) || Double.isInfinite(d) ? 0 : d;
        } catch (Exception e) {
            return 0;
        }
    }

    private static String line(InputStream in) throws IOException {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        int ch;
        while ((ch = in.read()) >= 0 && ch != '\n') {
            b.write(ch);
            if (b.size() > 200) break;
        }
        return b.toString("ISO-8859-1").trim();
    }

    private static int readFully(InputStream in, byte[] buf) throws IOException {
        int off = 0;
        while (off < buf.length) {
            int k = in.read(buf, off, buf.length - off);
            if (k < 0) break;
            off += k;
        }
        return off;
    }

    private static void skip(InputStream in, long n) throws IOException {
        byte[] buf = new byte[8192];
        while (n > 0) {
            int k = in.read(buf, 0, (int) Math.min(buf.length, n));
            if (k < 0) throw new IOException("Archiv endet zu früh");
            n -= k;
        }
    }

    private static void copy(InputStream in, File out) throws IOException {
        try (OutputStream o = new FileOutputStream(out)) {
            byte[] buf = new byte[65536];
            int k;
            while ((k = in.read(buf)) > 0) o.write(buf, 0, k);
        }
    }

    private static boolean allZero(byte[] b) {
        for (byte x : b) if (x != 0) return false;
        return true;
    }

    private static String cString(byte[] b, int off, int len) {
        int end = off;
        while (end < off + len && b[end] != 0) end++;
        try {
            return new String(b, off, end - off, "UTF-8").trim();
        } catch (Exception e) {
            return "";
        }
    }

    private static long octal(byte[] b, int off, int len) {
        long v = 0;
        for (int i = off; i < off + len; i++) {
            int ch = b[i];
            if (ch == 0 || ch == ' ') {
                if (v > 0) break;
                continue;
            }
            if (ch < '0' || ch > '7') break;
            v = v * 8 + (ch - '0');
        }
        return v;
    }
}
