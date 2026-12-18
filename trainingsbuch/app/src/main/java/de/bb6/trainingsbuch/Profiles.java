package de.bb6.trainingsbuch;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;

/**
 * Teilnehmer-Profile und ihre eigenen Trainingsprogramme.
 * Profil 1 ist immer „Papa“ (dem gehören alle älteren Trainings).
 */
public final class Profiles {
    private Profiles() {
    }

    public static final int MAX = 11; // Papa + 10 weitere
    public static final int FIRST = 1;

    public static final class Profile {
        public int id;
        public String name = "";
        public int age = 50;
        public double weightKg = 75;
        public boolean male = true;
    }

    /** Ein eigenes Trainingsprogramm, das an die Konsole geschickt werden kann. */
    public static final class Program {
        public static final int TIME = 0, DISTANCE = 1, CALORIES = 2, HEART = 3, LEVEL_INTERVALS = 4, HR_INTERVALS = 5;
        public static final String[] TYPE_NAMES = {"Zeit", "Strecke", "Kalorien", "Puls halten",
                "Intervalle (Stufe)", "Intervalle (Puls)"};
        public static final int FLAT = 4, HILL = 2, RANDOM = 3;

        public long id;
        public int profile = FIRST;
        public String name = "";
        public int type = TIME;
        public int minutes = 30;        // Zeit-Ziel (10–99)
        public double km = 5;           // Strecken-Ziel
        public int kcal = 300;          // Kalorien-Ziel
        public int terrain = HILL;      // Gelände: 4 flach, 2 Hügel, 3 zufällig
        public int level = 5;           // Stufe 1–20
        public int targetHr = 120;      // Pulsziel 79–180
        public boolean vigorous;        // Puls: false = Fettverbrennung, true = Ausdauer
        /** Intervalle: Dauer in Sekunden und Wert (Stufe oder Puls) je Abschnitt. */
        public final List<int[]> segments = new ArrayList<>();

        public int totalSeconds() {
            if (type == LEVEL_INTERVALS || type == HR_INTERVALS) {
                int s = 0;
                for (int[] seg : segments) s += seg[0];
                return s;
            }
            return minutes * 60;
        }

        public String describe(double factor, String unit) {
            String terr = terrain == FLAT ? "flach" : terrain == RANDOM ? "zufällig" : "Hügel";
            switch (type) {
                case DISTANCE:
                    return String.format(Locale.GERMANY, "%.1f %s · %s · Stufe %d", km * factor, unit, terr, level);
                case CALORIES:
                    return kcal + " kcal · " + terr + " · Stufe " + level;
                case HEART:
                    return minutes + " Min. · Puls " + targetHr + " · " + (vigorous ? "Ausdauer" : "Fettverbrennung");
                case LEVEL_INTERVALS:
                case HR_INTERVALS: {
                    int s = totalSeconds();
                    return segments.size() + " Abschnitte · " + (s / 60) + (s % 60 > 0 ? ":" + String.format(Locale.GERMANY, "%02d", s % 60) : "")
                            + " Min. · " + (type == HR_INTERVALS ? "Puls" : "Stufen");
                }
                default:
                    return minutes + " Min. · " + terr + " · Stufe " + level;
            }
        }

        public Program copy() {
            try {
                return fromJson(toJson());
            } catch (Exception e) {
                return this;
            }
        }

        JSONObject toJson() throws Exception {
            JSONObject o = new JSONObject();
            o.put("id", id);
            o.put("profile", profile);
            o.put("name", name);
            o.put("type", type);
            o.put("minutes", minutes);
            o.put("km", km);
            o.put("kcal", kcal);
            o.put("terrain", terrain);
            o.put("level", level);
            o.put("targetHr", targetHr);
            o.put("vigorous", vigorous);
            JSONArray a = new JSONArray();
            for (int[] s : segments) a.put(new JSONArray().put(s[0]).put(s[1]));
            o.put("segments", a);
            return o;
        }

        static Program fromJson(JSONObject o) {
            Program p = new Program();
            p.id = o.optLong("id");
            p.profile = o.optInt("profile", FIRST);
            p.name = o.optString("name", "");
            p.type = o.optInt("type", TIME);
            p.minutes = o.optInt("minutes", 30);
            p.km = o.optDouble("km", 5);
            p.kcal = o.optInt("kcal", 300);
            p.terrain = o.optInt("terrain", HILL);
            p.level = o.optInt("level", 5);
            p.targetHr = o.optInt("targetHr", 120);
            p.vigorous = o.optBoolean("vigorous", false);
            JSONArray a = o.optJSONArray("segments");
            if (a != null) {
                for (int i = 0; i < a.length(); i++) {
                    JSONArray s = a.optJSONArray(i);
                    if (s != null) p.segments.add(new int[]{s.optInt(0, 60), s.optInt(1, 5)});
                }
            }
            return p;
        }
    }

    private static SharedPreferences prefs(Context c) {
        return AutoExport.prefs(c);
    }

    // ---------- Profile ----------

    public static synchronized List<Profile> all(Context c) {
        List<Profile> list = new ArrayList<>();
        try {
            JSONArray a = new JSONArray(prefs(c).getString("profile", "[]"));
            for (int i = 0; i < a.length(); i++) {
                JSONObject o = a.getJSONObject(i);
                Profile p = new Profile();
                p.id = o.optInt("id");
                p.name = o.optString("name");
                p.age = o.optInt("age", 50);
                p.weightKg = o.optDouble("weight", 75);
                p.male = o.optBoolean("male", true);
                list.add(p);
            }
        } catch (Exception ignored) {
        }
        boolean hasFirst = false;
        for (Profile p : list) if (p.id == FIRST) hasFirst = true;
        if (!hasFirst) {
            Profile p = new Profile();
            p.id = FIRST;
            p.name = "Papa";
            list.add(0, p);
        }
        return list;
    }

    public static synchronized void saveAll(Context c, List<Profile> list) {
        JSONArray a = new JSONArray();
        try {
            for (Profile p : list) {
                JSONObject o = new JSONObject();
                o.put("id", p.id);
                o.put("name", p.name);
                o.put("age", p.age);
                o.put("weight", p.weightKg);
                o.put("male", p.male);
                a.put(o);
            }
        } catch (Exception ignored) {
        }
        prefs(c).edit().putString("profile", a.toString()).putLong("teilnehmerZeit", System.currentTimeMillis()).apply();
    }

    public static Profile get(Context c, int id) {
        for (Profile p : all(c)) if (p.id == id) return p;
        return all(c).get(0);
    }

    public static int activeId(Context c) {
        int id = prefs(c).getInt("aktivesProfil", FIRST);
        for (Profile p : all(c)) if (p.id == id) return id;
        return FIRST;
    }

    public static Profile active(Context c) {
        return get(c, activeId(c));
    }

    public static void setActive(Context c, int id) {
        prefs(c).edit().putInt("aktivesProfil", id).apply();
    }

    public static int nextId(List<Profile> list) {
        int max = FIRST;
        for (Profile p : list) max = Math.max(max, p.id);
        return max + 1;
    }

    // ---------- Programme ----------

    public static synchronized List<Program> programs(Context c) {
        List<Program> list = new ArrayList<>();
        try {
            JSONArray a = new JSONArray(prefs(c).getString("programme", "[]"));
            for (int i = 0; i < a.length(); i++) list.add(Program.fromJson(a.getJSONObject(i)));
        } catch (Exception ignored) {
        }
        return list;
    }

    public static List<Program> programs(Context c, int profile) {
        List<Program> out = new ArrayList<>();
        for (Program p : programs(c)) if (p.profile == profile) out.add(p);
        return out;
    }

    public static synchronized void savePrograms(Context c, List<Program> list) {
        JSONArray a = new JSONArray();
        try {
            for (Program p : list) a.put(p.toJson());
        } catch (Exception ignored) {
        }
        prefs(c).edit().putString("programme", a.toString()).putLong("teilnehmerZeit", System.currentTimeMillis()).apply();
    }

    public static synchronized void saveProgram(Context c, Program p) {
        List<Program> list = programs(c);
        boolean found = false;
        for (int i = 0; i < list.size(); i++) {
            if (list.get(i).id == p.id) {
                list.set(i, p);
                found = true;
            }
        }
        if (!found) list.add(p);
        savePrograms(c, list);
    }

    public static synchronized void deleteProgram(Context c, long id) {
        List<Program> list = programs(c);
        for (int i = list.size() - 1; i >= 0; i--) if (list.get(i).id == id) list.remove(i);
        savePrograms(c, list);
    }

    /**
     * Reihenfolge, in der die Programme an die Konsole gehen: erst die des aktiven Profils,
     * danach die der anderen. Der Name auf der Konsole beginnt mit dem Profilnamen.
     */
    public static List<Program> consoleList(Context c) {
        int act = activeId(c);
        List<Program> out = new ArrayList<>(programs(c, act));
        for (Program p : programs(c)) if (p.profile != act) out.add(p);
        return out;
    }

    public static String consoleName(Context c, Program p) {
        String n = get(c, p.profile).name + " " + p.name;
        n = n.replaceAll("[^\\p{L}\\p{N} ._-]", "").trim();
        return n.length() > 24 ? n.substring(0, 24).trim() : n;
    }

    /**
     * Programmdatei für die Konsole, im selben Aufbau wie bei der Originalsoftware
     * (Fahrrad/Liegeergometer: Zeit-, Strecken-, Kalorien-, Puls- und Intervallprogramme).
     */
    public static String toXml(Context c, Program p, int deviceType) {
        Profile pr = get(c, p.profile);
        SimpleDateFormat f = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.US);
        f.setTimeZone(TimeZone.getTimeZone("GMT"));
        String now = f.format(new Date()) + "+00:00";
        StringBuilder x = new StringBuilder();
        x.append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>");
        x.append("<workout><version>2.0</version>");
        x.append("<create-date>").append(now).append("</create-date>");
        x.append("<modify-date>").append(now).append("</modify-date>");
        x.append("<device-info><device-type>").append(Math.max(deviceType, 1)).append("</device-type></device-info>");
        x.append("<user-profile><user-id>").append(esc(pr.name)).append("</user-id>");
        x.append("<gender>").append(pr.male ? 1 : 0).append("</gender>");
        x.append("<age>").append(pr.age).append("</age>");
        x.append("<weight units=\"1\">").append(num(pr.weightKg)).append("</weight>");
        x.append("<height units=\"1\">170.0</height><units>1</units></user-profile>");
        x.append("<workout-preset>");
        switch (p.type) {
            case Program.DISTANCE:
                tag(x, "program-type", p.terrain);
                tag(x, "goal-type", 2);
                tag(x, "goal-value", num(p.km));
                tag(x, "goal-unit", 1);
                tag(x, "level", num(p.level));
                break;
            case Program.CALORIES:
                tag(x, "program-type", p.terrain);
                tag(x, "goal-type", 3);
                tag(x, "goal-value", num(p.kcal));
                tag(x, "level", num(p.level));
                break;
            case Program.HEART:
                tag(x, "program-type", p.vigorous ? 6 : 5);
                tag(x, "goal-type", 1);
                tag(x, "goal-value", num(p.minutes * 60));
                tag(x, "target-hr", num(p.targetHr));
                tag(x, "level", num(p.level));
                break;
            case Program.LEVEL_INTERVALS:
            case Program.HR_INTERVALS: {
                int total = p.totalSeconds();
                tag(x, "program-type", 57);
                tag(x, "goal-type", 1);
                tag(x, "goal-value", num(total));
                tag(x, "cyo-segment-type", p.type == Program.HR_INTERVALS ? 2 : 3);
                tag(x, "cyo-time", total / 60);
                tag(x, "cyo-is-metric", 1);
                StringBuilder d1 = new StringBuilder(), d2 = new StringBuilder(), t = new StringBuilder();
                for (int i = 0; i < p.segments.size(); i++) {
                    if (i > 0) {
                        d1.append(',');
                        d2.append(',');
                        t.append(',');
                    }
                    d1.append(num(p.segments.get(i)[1]));
                    d2.append('0');
                    t.append(p.segments.get(i)[0]);
                }
                tag(x, "cyo-segment-data1", d1);
                tag(x, "cyo-segment-data2", d2);
                tag(x, "cyo-segment-time", t);
                break;
            }
            default:
                tag(x, "program-type", p.terrain);
                tag(x, "goal-type", 1);
                tag(x, "goal-value", num(p.minutes * 60));
                tag(x, "level", num(p.level));
        }
        x.append("</workout-preset>");
        x.append("<vivo-block><user-id>0</user-id><assigned-prog-id>0</assigned-prog-id><activity-id>0</activity-id>"
                + "<activity-def-id>0</activity-def-id><workout-id>0</workout-id><workout-sess-id>0</workout-sess-id>"
                + "<location-id>0</location-id><source>0</source></vivo-block>");
        x.append("</workout>");
        return x.toString();
    }

    private static void tag(StringBuilder x, String name, Object v) {
        x.append('<').append(name).append('>').append(v).append("</").append(name).append('>');
    }

    private static String num(double d) {
        return String.valueOf(Math.round(d * 100) / 100.0); // z. B. 1800.0 wie im Original
    }

    private static String esc(String s) {
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }
}
