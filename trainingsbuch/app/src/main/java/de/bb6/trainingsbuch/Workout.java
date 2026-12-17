package de.bb6.trainingsbuch;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Ein gespeichertes Training. */
public final class Workout {
    public long id;                 // Startzeit in Millisekunden, zugleich Dateiname
    public long start;
    public String source = "Konsole"; // "Konsole" oder "von Hand"
    public String device = "";
    public int durationSec;
    public double distance;
    public int calories;
    public int climbed;
    public int avgHr;
    public int maxHr;
    public double avgSpeed;
    public double maxSpeed;
    public int avgRpm;
    public int maxRpm;
    public String note = "";
    public int profile = Profiles.FIRST;   // Teilnehmer; ältere Trainings gehören Profil 1 („Papa“)
    public String program = "";
    public long modified;                   // letzte Änderung (für den Abgleich mit dem Netzwerkspeicher)             // eigenes Programm, falls an der Konsole gewählt
    public String resultXml = "";

    /** Messpunkte je Sekunde: Zeit, Puls, Tempo×10, Steigung×10, Stufe, Watt, U/min, Strecke×100 (km), Kalorien. */
    public static final int FIELDS = 9;
    public final List<int[]> samples = new ArrayList<>();

    // nur zur Berechnung während der Aufzeichnung
    long hrSum;
    int hrCount;
    double speedSum;
    long rpmSum;
    int rpmCount;
    int speedCount;

    public void addSample(int t, int hr, double speed, double incline, int level, int watts,
                          int rpm, double distKm, int cal) {
        samples.add(new int[]{t, hr, (int) Math.round(speed * 10), (int) Math.round(incline * 10), level, watts,
                rpm, (int) Math.round(distKm * 100), cal});
        if (rpm > 0) {
            rpmSum += rpm;
            rpmCount++;
            avgRpm = (int) Math.round((double) rpmSum / rpmCount);
            if (rpm > maxRpm) maxRpm = rpm;
        }
        if (hr > 0) {
            hrSum += hr;
            hrCount++;
            avgHr = (int) Math.round((double) hrSum / hrCount);
            if (hr > maxHr) maxHr = hr;
        }
        if (speed > 0) {
            speedSum += speed;
            speedCount++;
            avgSpeed = Math.round(speedSum / speedCount * 10) / 10.0;
            if (speed > maxSpeed) maxSpeed = speed;
        }
    }

    /** Werte aus der Zusammenfassung, die die Konsole am Ende schickt. */
    public Map<String, String> summary() {
        Map<String, String> m = new LinkedHashMap<>();
        if (resultXml == null || resultXml.isEmpty()) return m;
        String part = resultXml;
        int a = part.indexOf("<workout-summary>");
        int b = part.indexOf("</workout-summary>");
        if (a >= 0 && b > a) part = part.substring(a, b);
        Matcher mt = Pattern.compile("<([a-zA-Z-]+)>([^<]*)</\\1>").matcher(part);
        while (mt.find()) m.put(mt.group(1), mt.group(2).trim());
        return m;
    }

    /** Fehlende Werte aus der Zusammenfassung der Konsole ergänzen. */
    public void fillFromSummary() {
        Map<String, String> m = summary();
        if (durationSec == 0) durationSec = (int) num(m.get("duration"));
        if (distance == 0) distance = num(m.get("distance"));
        if (calories == 0) calories = (int) Math.round(num(m.get("calories")));
        if (avgHr == 0) avgHr = (int) Math.round(num(m.get("average-heart-rate")));
        if (avgSpeed == 0) avgSpeed = num(m.get("average-speed"));
        if (climbed == 0) climbed = (int) Math.round(num(m.get("distance-climbed")));
    }

    static double num(String s) {
        if (s == null) return 0;
        try {
            return Double.parseDouble(s.replace(',', '.'));
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    public JSONObject toJson() throws JSONException {
        JSONObject o = new JSONObject();
        o.put("id", id);
        o.put("start", start);
        o.put("source", source);
        o.put("device", device);
        o.put("duration", durationSec);
        o.put("distance", distance);
        o.put("calories", calories);
        o.put("climbed", climbed);
        o.put("avgHr", avgHr);
        o.put("maxHr", maxHr);
        o.put("avgSpeed", avgSpeed);
        o.put("maxSpeed", maxSpeed);
        o.put("avgRpm", avgRpm);
        o.put("maxRpm", maxRpm);
        o.put("note", note);
        o.put("profile", profile);
        o.put("program", program);
        o.put("modified", modified);
        o.put("resultXml", resultXml);
        JSONArray arr = new JSONArray();
        for (int[] s : samples) {
            JSONArray r = new JSONArray();
            for (int v : s) r.put(v);
            arr.put(r);
        }
        o.put("samples", arr);
        return o;
    }

    public static Workout fromJson(JSONObject o) {
        Workout w = new Workout();
        w.id = o.optLong("id");
        w.start = o.optLong("start", w.id);
        w.source = o.optString("source", "Konsole");
        w.device = o.optString("device", "");
        w.durationSec = o.optInt("duration");
        w.distance = o.optDouble("distance", 0);
        w.calories = o.optInt("calories");
        w.climbed = o.optInt("climbed");
        w.avgHr = o.optInt("avgHr");
        w.maxHr = o.optInt("maxHr");
        w.avgSpeed = o.optDouble("avgSpeed", 0);
        w.maxSpeed = o.optDouble("maxSpeed", 0);
        w.avgRpm = o.optInt("avgRpm");
        w.maxRpm = o.optInt("maxRpm");
        w.note = o.optString("note", "");
        w.profile = o.optInt("profile", Profiles.FIRST);
        w.program = o.optString("program", "");
        w.modified = o.optLong("modified", w.id);
        w.resultXml = o.optString("resultXml", "");
        JSONArray arr = o.optJSONArray("samples");
        if (arr != null) {
            for (int i = 0; i < arr.length(); i++) {
                JSONArray r = arr.optJSONArray(i);
                if (r == null) continue;
                int[] s = new int[FIELDS];
                for (int k = 0; k < FIELDS && k < r.length(); k++) s[k] = r.optInt(k);
                w.samples.add(s);
            }
        }
        return w;
    }
}
