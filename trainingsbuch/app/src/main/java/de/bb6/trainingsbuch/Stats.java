package de.bb6.trainingsbuch;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/** Fasst Trainings nach Tag, Woche, Monat oder Jahr zusammen. */
public final class Stats {
    private Stats() {
    }

    public static final int DAY = 0, WEEK = 1, MONTH = 2, YEAR = 3;
    public static final String[] PERIOD_NAMES = {"Tag", "Woche", "Monat", "Jahr"};
    /** Wie viele Abschnitte ein Diagramm zeigt. */
    public static final int[] WINDOW = {14, 12, 12, 6};

    public static final class Bucket {
        public long from, to;          // [from, to)
        public String label, title;
        public int count, seconds, calories;
        public double km;
        long hrWeighted;
        int hrSeconds;
        public final List<Workout> workouts = new ArrayList<>();

        public int avgHr() {
            return hrSeconds > 0 ? (int) Math.round((double) hrWeighted / hrSeconds) : 0;
        }

        void add(Workout w) {
            workouts.add(w);
            count++;
            seconds += w.durationSec;
            calories += w.calories;
            km += w.distance;
            if (w.avgHr > 0) {
                int s = Math.max(1, w.durationSec);
                hrWeighted += (long) w.avgHr * s;
                hrSeconds += s;
            }
        }
    }

    static Calendar cal() {
        Calendar c = Calendar.getInstance(Locale.GERMANY);
        c.setFirstDayOfWeek(Calendar.MONDAY);
        c.setMinimalDaysInFirstWeek(4); // ISO-Kalenderwochen
        return c;
    }

    static void truncate(Calendar c, int period) {
        c.set(Calendar.HOUR_OF_DAY, 0);
        c.set(Calendar.MINUTE, 0);
        c.set(Calendar.SECOND, 0);
        c.set(Calendar.MILLISECOND, 0);
        if (period == WEEK) {
            int dow = c.get(Calendar.DAY_OF_WEEK);
            int back = (dow + 5) % 7; // Montag = 0
            c.add(Calendar.DAY_OF_MONTH, -back);
        } else if (period == MONTH) {
            c.set(Calendar.DAY_OF_MONTH, 1);
        } else if (period == YEAR) {
            c.set(Calendar.DAY_OF_YEAR, 1);
        }
    }

    static void step(Calendar c, int period, int n) {
        switch (period) {
            case DAY:
                c.add(Calendar.DAY_OF_MONTH, n);
                break;
            case WEEK:
                c.add(Calendar.WEEK_OF_YEAR, n);
                break;
            case MONTH:
                c.add(Calendar.MONTH, n);
                break;
            default:
                c.add(Calendar.YEAR, n);
        }
    }

    /**
     * Abschnitte für ein Diagramm. page 0 endet mit dem aktuellen Abschnitt (heute, diese Woche …),
     * page 1 zeigt die davor liegenden usw.
     */
    public static List<Bucket> buckets(List<Workout> all, int period, int page) {
        int n = WINDOW[period];
        Calendar c = cal();
        truncate(c, period);
        step(c, period, -(n - 1) - page * n);
        SimpleDateFormat dShort = new SimpleDateFormat("dd.MM.", Locale.GERMANY);
        SimpleDateFormat dLong = new SimpleDateFormat("EEEE, dd.MM.yyyy", Locale.GERMANY);
        SimpleDateFormat mShort = new SimpleDateFormat("MMM yy", Locale.GERMANY);
        SimpleDateFormat mLong = new SimpleDateFormat("MMMM yyyy", Locale.GERMANY);
        List<Bucket> out = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            Bucket b = new Bucket();
            b.from = c.getTimeInMillis();
            Date d = c.getTime();
            switch (period) {
                case DAY:
                    b.label = dShort.format(d);
                    b.title = dLong.format(d);
                    break;
                case WEEK: {
                    int kw = c.get(Calendar.WEEK_OF_YEAR);
                    Calendar e = (Calendar) c.clone();
                    e.add(Calendar.DAY_OF_MONTH, 6);
                    b.label = "KW " + kw;
                    b.title = "Woche " + kw + " (" + dShort.format(d) + " – " + new SimpleDateFormat("dd.MM.yyyy", Locale.GERMANY).format(e.getTime()) + ")";
                    break;
                }
                case MONTH:
                    b.label = mShort.format(d).replace(".", "");
                    b.title = mLong.format(d);
                    break;
                default:
                    b.label = String.valueOf(c.get(Calendar.YEAR));
                    b.title = "Jahr " + b.label;
            }
            step(c, period, 1);
            b.to = c.getTimeInMillis();
            out.add(b);
        }
        long from = out.get(0).from, to = out.get(n - 1).to;
        for (Workout w : all) {
            if (w.start < from || w.start >= to) continue;
            for (Bucket b : out) {
                if (w.start >= b.from && w.start < b.to) {
                    b.add(w);
                    break;
                }
            }
        }
        return out;
    }

    /** Seite und Säule, in der ein Zeitpunkt liegt: {page, index}. */
    public static int[] locate(long time, int period) {
        int n = WINDOW[period];
        Calendar now = cal();
        truncate(now, period);
        Calendar t = cal();
        t.setTimeInMillis(time);
        truncate(t, period);
        int back = 0;
        while (t.before(now) && back < 100000) {
            step(t, period, 1);
            back++;
        }
        return new int[]{back / n, n - 1 - back % n};
    }

    /** Gibt es vor dieser Seite noch Trainings? */
    public static boolean hasOlder(List<Workout> all, List<Bucket> page) {
        long from = page.get(0).from;
        for (Workout w : all) if (w.start < from) return true;
        return false;
    }
}
