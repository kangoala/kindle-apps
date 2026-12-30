package de.bb6.kegeln.game;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/**
 * Ein Kegelspiel: Variante, Spieler, Mannschaften und die Liste aller Würfe.
 * Punkte werden nie gespeichert, sondern immer aus den Würfen neu berechnet (siehe Rules).
 * Kennt kein Android und lässt sich am PC testen.
 */
public class Game {
    public static final int MAX_PLAYERS = 16, MAX_TEAMS = 4;
    /** Besondere Wurfwerte: Kranz = 8 Kegel, nur der König steht. Pudel = Kugel in der Rinne oder an der Bande. */
    public static final int KRANZ = 10, PUDEL = 11, POINTS = 12;

    public static class Player {
        public final int id;
        public String name;
        /** Gerät, an dem dieser Spieler eingetragen wurde. */
        public final String dev;
        public int team;

        Player(int id, String name, String dev, int team) {
            this.id = id;
            this.name = name;
            this.dev = dev;
            this.team = team;
        }
    }

    public static class Throw {
        public final String uid;
        public final int pid;
        /** 0 bis 9, KRANZ, PUDEL oder POINTS (dann stehen die Punkte in x). */
        public final int v;
        /** Entscheidung zum Wurf, z. B. die Stelle der Hausnummer; sonst 0. */
        public final int x;

        public Throw(String uid, int pid, int v, int x) {
            this.uid = uid;
            this.pid = pid;
            this.v = v;
            this.x = x;
        }

        public int wood() {
            return v == KRANZ ? 8 : v > 9 ? 0 : v;
        }

        public String text() {
            return v == KRANZ ? "K" : v == PUDEL ? "P" : v == POINTS ? "" + x : "" + v;
        }
    }

    public final long id; // Startzeit, zugleich Kennung des Spiels
    public final Variant variant;
    public final int[] opts;
    /** 0 = jeder für sich, sonst Zahl der Mannschaften. */
    public final int teams;
    public final String[] teamNames = new String[MAX_TEAMS];
    public boolean done;
    public final List<Player> players = new ArrayList<>();
    public final List<Throw> log = new ArrayList<>();
    private int nextId = 1;

    public Game(long id, Variant variant, int[] opts, int teams) {
        this.id = id;
        this.variant = variant;
        this.opts = opts.clone();
        this.teams = teams;
        for (int i = 0; i < MAX_TEAMS; i++) teamNames[i] = "Team " + (i + 1);
    }

    // ---------------------------------------------------------------- Spieler

    /** Reihenfolge und Mannschaften dürfen sich nicht ändern, wenn reihum gespielt wird und schon Würfe da sind. */
    public boolean rosterFixed() {
        return variant.ordered && !log.isEmpty();
    }

    /** team = -1: in die kleinste Mannschaft. Gibt null zurück, wenn niemand mehr dazukommen kann. */
    public Player add(String name, String dev, int team) {
        if (done || players.size() >= MAX_PLAYERS || rosterFixed()) return null;
        if (teams == 0) team = 0;
        else if (team < 0 || team >= teams) {
            int[] n = new int[teams];
            for (Player p : players) n[p.team]++;
            team = 0;
            for (int i = 1; i < teams; i++) if (n[i] < n[team]) team = i;
        }
        Player p = new Player(nextId++, unique(name, null), dev, team);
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

    public boolean setTeam(int pid, int team) {
        Player p = player(pid);
        if (p == null || rosterFixed() || team < 0 || team >= teams) return false;
        p.team = team;
        return true;
    }

    public boolean remove(int pid) {
        Player p = player(pid);
        if (p == null || players.size() < 2 || rosterFixed()) return false;
        players.remove(p);
        for (int i = log.size() - 1; i >= 0; i--) if (log.get(i).pid == pid) log.remove(i);
        return true;
    }

    // ---------------------------------------------------------------- Würfe

    public int count(int pid) {
        int n = 0;
        for (Throw t : log) if (t.pid == pid) n++;
        return n;
    }

    /** Wie viele Würfe es vor dem nächsten geben muss: verhindert, dass zwei Geräte denselben Wurf doppelt eintragen. */
    public int expected(int pid) {
        return variant.ordered ? log.size() : count(pid);
    }

    /** Trägt einen Wurf ein. Rückgabe: Grund der Ablehnung oder null. */
    public String add(Throw t, int expected) {
        for (Throw o : log) if (o.uid.equals(t.uid)) return null; // schon angekommen
        if (expected != expected(t.pid)) return "Diesen Wurf hat gerade schon jemand eingetragen.";
        return attempt(log.size(), t, false);
    }

    /** Verbessert einen Wurf. */
    public String edit(String uid, int v, int x) {
        int i = index(uid);
        if (i < 0) return "Diesen Wurf gibt es nicht mehr.";
        return attempt(i, new Throw(uid, log.get(i).pid, v, x), true);
    }

    public String delete(String uid) {
        int i = index(uid);
        return i < 0 ? null : attempt(i, null, true);
    }

    /** Wendet eine Eintragung an, wie sie auch übers WLAN geschickt wird (siehe opAdd, opEdit, opDelete). */
    public String apply(JSONObject op) {
        switch (op.optString("k")) {
            case "add":
                return add(new Throw(op.optString("uid"), op.optInt("pid"), op.optInt("v", -1), op.optInt("x")), op.optInt("n"));
            case "edit":
                return edit(op.optString("uid"), op.optInt("v", -1), op.optInt("x"));
            case "del":
                return delete(op.optString("uid"));
            default:
                return "Unbekannte Eintragung.";
        }
    }

    public JSONObject opAdd(String uid, int pid, int v, int x) throws JSONException {
        return new JSONObject().put("k", "add").put("uid", uid).put("pid", pid).put("v", v).put("x", x).put("n", expected(pid));
    }

    public static JSONObject opEdit(String uid, int v, int x) throws JSONException {
        return new JSONObject().put("k", "edit").put("uid", uid).put("v", v).put("x", x);
    }

    public static JSONObject opDelete(String uid) throws JSONException {
        return new JSONObject().put("k", "del").put("uid", uid);
    }

    /** Der Stand direkt vor einem Wurf, um ihn zu verbessern. */
    public Game before(Throw t) {
        Game g = copy();
        g.log.clear();
        for (Throw o : log) {
            if (o.uid.equals(t.uid)) break;
            g.log.add(o);
        }
        return g;
    }

    private int index(String uid) {
        for (int i = 0; i < log.size(); i++) if (log.get(i).uid.equals(uid)) return i;
        return -1;
    }

    /** Ändert die Wurfliste nur, wenn danach noch alle Würfe zu den Regeln passen. */
    private String attempt(int i, Throw t, boolean replace) {
        if (done) return "Das Spiel ist schon beendet.";
        Throw before = replace ? log.remove(i) : null;
        if (t != null) log.add(i, t);
        String err = Rules.of(this).error;
        if (err == null) return null;
        if (t != null) log.remove(i);
        if (before != null) log.add(i, before);
        return replace ? "Das passt nicht zu den späteren Würfen. Nimm zuerst die letzten Würfe zurück." : err;
    }

    // ---------------------------------------------------------------- Kopieren und Speichern

    /** Neues Spiel mit denselben Spielern; Variante und Mannschaften dürfen andere sein. */
    public Game next(long newId, Variant v, int[] o, int newTeams) {
        Game g = new Game(newId, v, o, newTeams);
        System.arraycopy(teamNames, 0, g.teamNames, 0, MAX_TEAMS);
        for (int i = 0; i < players.size(); i++) {
            Player p = players.get(i);
            g.players.add(new Player(p.id, p.name, p.dev, newTeams == 0 ? 0 : newTeams == teams ? p.team : i % newTeams));
        }
        g.nextId = nextId;
        return g;
    }

    public Game copy() {
        Game g = new Game(id, variant, opts, teams);
        System.arraycopy(teamNames, 0, g.teamNames, 0, MAX_TEAMS);
        for (Player p : players) g.players.add(new Player(p.id, p.name, p.dev, p.team));
        g.log.addAll(log); // Würfe sind unveränderlich
        g.nextId = nextId;
        g.done = done;
        return g;
    }

    public JSONObject toJson() throws JSONException {
        JSONArray o = new JSONArray(), tn = new JSONArray(), ps = new JSONArray(), l = new JSONArray();
        for (int v : opts) o.put(v);
        for (String s : teamNames) tn.put(s);
        for (Player p : players) ps.put(new JSONObject().put("id", p.id).put("name", p.name).put("dev", p.dev).put("team", p.team));
        for (Throw t : log) l.put(new JSONArray().put(t.uid).put(t.pid).put(t.v).put(t.x));
        return new JSONObject().put("id", id).put("variant", variant.name()).put("opts", o).put("teams", teams).put("teamNames", tn)
                .put("done", done).put("next", nextId).put("players", ps).put("log", l);
    }

    public static Game fromJson(JSONObject o) throws JSONException {
        Variant v;
        try {
            v = Variant.valueOf(o.getString("variant"));
        } catch (IllegalArgumentException e) {
            throw new JSONException("Unbekannte Variante – bitte die App auf allen Geräten aktualisieren.");
        }
        int[] opts = v.defaults();
        JSONArray a = o.getJSONArray("opts");
        for (int i = 0; i < opts.length && i < a.length(); i++) opts[i] = a.getInt(i);
        Game g = new Game(o.getLong("id"), v, opts, Math.max(0, Math.min(MAX_TEAMS, o.getInt("teams"))));
        a = o.getJSONArray("teamNames");
        for (int i = 0; i < MAX_TEAMS; i++) g.teamNames[i] = a.getString(i);
        g.done = o.optBoolean("done");
        g.nextId = o.getInt("next");
        a = o.getJSONArray("players");
        for (int i = 0; i < a.length(); i++) {
            JSONObject q = a.getJSONObject(i);
            g.players.add(new Player(q.getInt("id"), q.getString("name"), q.optString("dev"), q.optInt("team")));
        }
        a = o.getJSONArray("log");
        for (int i = 0; i < a.length(); i++) {
            JSONArray t = a.getJSONArray(i);
            g.log.add(new Throw(t.getString(0), t.getInt(1), t.getInt(2), t.getInt(3)));
        }
        return g;
    }
}
