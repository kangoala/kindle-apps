package de.bb6.minigolf.game;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Eine Minigolf-Runde: Spieler und ihre Schläge je Bahn. Kennt kein Android und lässt sich am PC testen. */
public class Round {
    public static final int MAX_PLAYERS = 8, MAX_HOLES = 18;
    /** Auswählbare Obergrenzen für die Schlagzahl einer Bahn. */
    public static final int[] LIMITS = {7, 10, 20};

    public static class Player {
        public final int id;
        public String name;
        /** Kennung des Tablets, das für diesen Spieler einträgt. */
        public final String dev;
        /** Schläge je Bahn, 0 = noch nicht eingetragen. */
        public final int[] s;

        Player(int id, String name, String dev, int holes) {
            this.id = id;
            this.name = name;
            this.dev = dev;
            this.s = new int[holes];
        }

        public int total() {
            int t = 0;
            for (int v : s) t += v;
            return t;
        }

        public int played() {
            int n = 0;
            for (int v : s) if (v > 0) n++;
            return n;
        }

        public int aces() {
            int n = 0;
            for (int v : s) if (v == 1) n++;
            return n;
        }
    }

    public final long id; // Startzeit, zugleich Kennung der Runde
    public final String place;
    public final int holes, max;
    public boolean done;
    public final List<Player> players = new ArrayList<>();
    private int nextId = 1;

    public Round(long id, String place, int holes, int max) {
        this.id = id;
        this.place = place;
        this.holes = holes;
        this.max = max;
    }

    /** Gibt null zurück, wenn schon alle Plätze belegt sind. */
    public Player add(String name, String dev) {
        if (players.size() >= MAX_PLAYERS) return null;
        Player p = new Player(nextId++, unique(name, null), dev, holes);
        players.add(p);
        return p;
    }

    private String unique(String name, Player self) {
        String base = name.trim().isEmpty() ? "Spieler" : name.trim();
        String n = base;
        for (int k = 2; ; k++) {
            boolean taken = false;
            for (Player p : players) if (p != self && p.name.equalsIgnoreCase(n)) taken = true;
            if (!taken) return n;
            n = base + " " + k;
        }
    }

    public Player player(int pid) {
        for (Player p : players) if (p.id == pid) return p;
        return null;
    }

    public void rename(int pid, String name) {
        Player p = player(pid);
        if (p != null && !name.trim().isEmpty()) p.name = unique(name, p);
    }

    public void remove(int pid) {
        Player p = player(pid);
        if (p != null && players.size() > 1) players.remove(p);
    }

    /** v = 0 löscht den Eintrag. */
    public boolean set(int pid, int hole, int v) {
        Player p = player(pid);
        if (p == null || done || hole < 0 || hole >= holes || v < 0 || v > max) return false;
        p.s[hole] = v;
        return true;
    }

    public boolean holeComplete(int h) {
        for (Player p : players) if (p.s[h] == 0) return false;
        return true;
    }

    /** Erste Bahn, auf der noch etwas fehlt, sonst -1. */
    public int firstOpen() {
        for (int h = 0; h < holes; h++) if (!holeComplete(h)) return h;
        return -1;
    }

    public boolean complete() {
        return firstOpen() < 0;
    }

    /** Wer mehr Bahnen gespielt hat, steht vorn; danach zählen die wenigsten Schläge. */
    private static int compare(Player a, Player b) {
        int c = b.played() - a.played();
        return c != 0 ? c : a.total() - b.total();
    }

    public List<Player> ranking() {
        List<Player> l = new ArrayList<>(players);
        Collections.sort(l, Round::compare); // stabil: bei Gleichstand bleibt die Reihenfolge
        return l;
    }

    /** Platz mit Gleichstand (1, 1, 3 …). */
    public int rank(Player p) {
        int r = 1;
        for (Player o : players) if (compare(o, p) < 0) r++;
        return r;
    }

    /** Neue Runde mit denselben Spielern und Einstellungen. */
    public Round again(long newId) {
        Round r = new Round(newId, place, holes, max);
        for (Player p : players) r.players.add(new Player(p.id, p.name, p.dev, holes));
        r.nextId = nextId;
        return r;
    }

    public JSONObject toJson() throws JSONException {
        JSONObject o = new JSONObject();
        o.put("id", id).put("place", place).put("holes", holes).put("max", max).put("done", done).put("next", nextId);
        JSONArray ps = new JSONArray();
        for (Player p : players) {
            JSONArray s = new JSONArray();
            for (int v : p.s) s.put(v);
            ps.put(new JSONObject().put("id", p.id).put("name", p.name).put("dev", p.dev).put("s", s));
        }
        return o.put("players", ps);
    }

    public static Round fromJson(JSONObject o) throws JSONException {
        int holes = o.getInt("holes");
        if (holes < 1 || holes > MAX_HOLES) throw new JSONException("holes");
        Round r = new Round(o.getLong("id"), o.optString("place"), holes, o.getInt("max"));
        r.done = o.optBoolean("done");
        r.nextId = o.getInt("next");
        JSONArray ps = o.getJSONArray("players");
        for (int i = 0; i < ps.length(); i++) {
            JSONObject q = ps.getJSONObject(i);
            Player p = new Player(q.getInt("id"), q.getString("name"), q.optString("dev"), holes);
            JSONArray s = q.getJSONArray("s");
            for (int h = 0; h < holes; h++) p.s[h] = s.getInt(h);
            r.players.add(p);
        }
        return r;
    }
}
