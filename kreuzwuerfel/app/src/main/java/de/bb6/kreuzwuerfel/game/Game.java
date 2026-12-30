package de.bb6.kreuzwuerfel.game;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;

/** Eine Partie: würfeln → alle dürfen die weiße Summe ankreuzen → der Aktive darf Weiß + Farbe ankreuzen. */
public final class Game {

    public static final int ROLL = 0, WHITE = 1, COLOR = 2, OVER = 3;

    public final int n;
    public final String[] names;
    public boolean[] cpu;
    public int[] level; // 0 Mensch, 1 gemütlich, 2 schlau
    public final int variant;
    public final boolean threeRows, lockAfter6;
    public final Board board;
    public final Sheet[] sheets;

    public int phase = ROLL, current, turns;
    /** Würfel: Weiß, Weiß, Rot, Gelb, Grün, Blau (0 = noch nicht gewürfelt). */
    public final int[] dice = new int[6];
    public final boolean[] done;
    /** Reihen, die für alle zu sind. */
    public final boolean[] closed = new boolean[4];
    /** Farbwürfel, die aus dem Spiel sind. */
    public final boolean[] diceOut = new boolean[4];
    /** Letztes Kreuz je Spieler zum Hervorheben (-1 = keins). */
    public final int[] last;
    private boolean activeCrossed;
    public String message = "";
    public final List<String> log = new ArrayList<>();
    private Random rnd = new Random();

    public Game(String[] names, int[] level, int variant, boolean threeRows, boolean lockAfter6, long seed) {
        this.n = names.length;
        this.names = names;
        this.level = level;
        this.cpu = new boolean[n];
        this.variant = variant;
        this.threeRows = threeRows;
        this.lockAfter6 = lockAfter6;
        board = Board.of(variant);
        sheets = new Sheet[n];
        done = new boolean[n];
        last = new int[n];
        for (int i = 0; i < n; i++) {
            cpu[i] = level[i] > 0;
            sheets[i] = new Sheet(board);
            last[i] = -1;
        }
        rnd = new Random(seed);
        current = rnd.nextInt(n);
        say(names[current] + " fängt an.");
    }

    public static String levelName(int l) {
        return l == 1 ? "gemütlich" : l == 2 ? "schlau" : "Mensch";
    }

    private void say(String s) {
        message = s;
        log.add(s);
        while (log.size() > 60) log.remove(0);
    }

    public int whiteSum() {
        return dice[0] + dice[1];
    }

    public int closedCount() {
        int k = 0;
        for (boolean b : closed) if (b) k++;
        return k;
    }

    /** Muss Spieler p gerade etwas tun? */
    public boolean mustAct(int p) {
        if (p < 0 || p >= n) return false;
        switch (phase) {
            case ROLL:
            case COLOR:
                return p == current;
            case WHITE:
                return !done[p];
            default:
                return false;
        }
    }

    /** Alle Felder, die p jetzt mit den Würfeln ankreuzen darf. */
    public List<Integer> moves(int p) {
        List<Integer> m = new ArrayList<>();
        if (!mustAct(p) || phase == ROLL) return m;
        for (int r = 0; r < 4; r++) {
            for (int c = 0; c < Board.COLS; c++) {
                boolean fits;
                if (phase == WHITE) fits = board.num[r][c] == whiteSum();
                else {
                    int k = board.color[r][c];
                    fits = !diceOut[k] && (board.num[r][c] == dice[0] + dice[2 + k] || board.num[r][c] == dice[1] + dice[2 + k]);
                }
                if (!fits) continue;
                int v = r * 100 + c;
                if (sheets[p].canCross(v, closed, lockAfter6)) m.add(v);
                if (sheets[p].canCross(v + Sheet.SECOND, closed, lockAfter6)) m.add(v + Sheet.SECOND);
            }
        }
        return m;
    }

    /** Droht dem Aktiven ein Fehlwurf, wenn er jetzt passt? */
    public boolean passIsMiss() {
        return phase == COLOR && !activeCrossed;
    }

    /**
     * a: „roll“, „white“, „color“ (v = Feld oder -1 für nichts).
     *
     * @return Fehlertext oder null
     */
    public String act(int p, String a, int v) {
        if (phase == OVER) return "Das Spiel ist zu Ende.";
        if (!mustAct(p)) return "Du bist gerade nicht dran.";
        if ("roll".equals(a)) {
            if (phase != ROLL) return "Es ist schon gewürfelt.";
            roll();
            return null;
        }
        if (!("white".equals(a) && phase == WHITE || "color".equals(a) && phase == COLOR)) return "Das geht gerade nicht.";
        if (v != Sheet.PASS && !moves(p).contains(v)) return "Dieses Feld geht mit diesem Wurf nicht.";
        if (v != Sheet.PASS) cross(p, v);
        if (phase == WHITE) {
            done[p] = true;
            if (p == current && v != Sheet.PASS) activeCrossed = true;
            afterWhite();
        } else {
            if (v == Sheet.PASS && !activeCrossed) {
                sheets[p].miss++;
                say(names[p] + " hat nichts angekreuzt: Fehlwurf (−5 Punkte).");
            } else if (v == Sheet.PASS) {
                say(names[p] + " kreuzt mit Farbe nichts an.");
            }
            closeRows();
            if (!checkEnd()) nextTurn();
        }
        return null;
    }

    private void roll() {
        for (int i = 0; i < 6; i++) dice[i] = i >= 2 && diceOut[i - 2] ? 0 : 1 + rnd.nextInt(6);
        beginWhite();
    }

    /** Nur für Tests und Vorführung: feste Würfel. */
    public void rollFixed(int... d) {
        System.arraycopy(d, 0, dice, 0, 6);
        beginWhite();
    }

    private void beginWhite() {
        turns++;
        phase = WHITE;
        activeCrossed = false;
        for (int p = 0; p < n; p++) {
            last[p] = -1;
            done[p] = false;
        }
        say(names[current] + " würfelt: Weiß " + dice[0] + " + " + dice[1] + " = " + whiteSum() + ".");
        for (int p = 0; p < n; p++) if (moves(p).isEmpty()) done[p] = true;
        afterWhite();
    }

    private void cross(int p, int v) {
        int r = Sheet.row(v), c = Sheet.col(v);
        int extra = sheets[p].cross(v);
        last[p] = v;
        String s = names[p] + " kreuzt " + board.cellName(r, c) + (Sheet.second(v) ? " zum zweiten Mal" : "") + " an";
        if (extra >= 0) s += " und bekommt " + board.cellName(Sheet.row(extra), Sheet.col(extra)) + " dazu";
        if (c == Board.COLS - 1) s += " und schließt die Reihe 🔒";
        say(s + ".");
    }

    private void afterWhite() {
        for (boolean d : done) if (!d) return;
        closeRows();
        if (!checkEnd()) phase = COLOR;
    }

    private void closeRows() {
        for (int r = 0; r < 4; r++) {
            if (closed[r]) continue;
            for (Sheet s : sheets) {
                if (s.lock[r]) {
                    closed[r] = true;
                    diceOut[board.lockColor(r)] = true;
                }
            }
        }
    }

    private boolean checkEnd() {
        String why = null;
        if (closedCount() >= (threeRows ? 3 : 2)) why = closedCount() + " Reihen sind geschlossen";
        for (int p = 0; p < n; p++) if (sheets[p].miss >= Sheet.MAX_MISS) why = names[p] + " hat den 4. Fehlwurf";
        if (why == null) return false;
        phase = OVER;
        say("Spielende: " + why + ".");
        return true;
    }

    private void nextTurn() {
        current = (current + 1) % n;
        phase = ROLL;
    }

    public List<Integer> ranking() {
        List<Integer> l = new ArrayList<>();
        for (int i = 0; i < n; i++) l.add(i);
        Collections.sort(l, (a, b) -> Integer.compare(sheets[b].score(), sheets[a].score()));
        return l;
    }

    // ================================================================ Speichern / WLAN

    public JSONObject toJson() throws JSONException {
        JSONObject o = new JSONObject();
        JSONArray ps = new JSONArray();
        for (int i = 0; i < n; i++) {
            JSONObject p = new JSONObject();
            p.put("name", names[i]);
            p.put("level", level[i]);
            p.put("sheet", sheets[i].toString());
            p.put("done", done[i]);
            p.put("last", last[i]);
            ps.put(p);
        }
        o.put("players", ps);
        o.put("variant", variant);
        o.put("three", threeRows);
        o.put("six", lockAfter6);
        o.put("phase", phase);
        o.put("current", current);
        o.put("turns", turns);
        o.put("crossed", activeCrossed);
        o.put("msg", message);
        JSONArray d = new JSONArray(), c = new JSONArray(), l = new JSONArray();
        for (int v : dice) d.put(v);
        for (boolean b : closed) c.put(b);
        for (String s : log) l.put(s);
        o.put("dice", d);
        o.put("closed", c);
        o.put("log", l);
        return o;
    }

    public static Game fromJson(JSONObject o) throws JSONException {
        JSONArray ps = o.getJSONArray("players");
        String[] names = new String[ps.length()];
        int[] level = new int[names.length];
        for (int i = 0; i < names.length; i++) {
            names[i] = ps.getJSONObject(i).getString("name");
            level[i] = ps.getJSONObject(i).getInt("level");
        }
        Game g = new Game(names, level, o.getInt("variant"), o.getBoolean("three"), o.getBoolean("six"), System.nanoTime());
        for (int i = 0; i < names.length; i++) {
            JSONObject p = ps.getJSONObject(i);
            g.sheets[i] = Sheet.parse(g.board, p.getString("sheet"));
            g.done[i] = p.getBoolean("done");
            g.last[i] = p.getInt("last");
        }
        g.phase = o.getInt("phase");
        g.current = o.getInt("current");
        g.turns = o.getInt("turns");
        g.activeCrossed = o.getBoolean("crossed");
        g.message = o.getString("msg");
        for (int i = 0; i < 6; i++) g.dice[i] = o.getJSONArray("dice").getInt(i);
        for (int r = 0; r < 4; r++) {
            g.closed[r] = o.getJSONArray("closed").getBoolean(r);
            if (g.closed[r]) g.diceOut[g.board.lockColor(r)] = true;
        }
        g.log.clear();
        JSONArray l = o.getJSONArray("log");
        for (int i = 0; i < l.length(); i++) g.log.add(l.getString(i));
        return g;
    }
}
