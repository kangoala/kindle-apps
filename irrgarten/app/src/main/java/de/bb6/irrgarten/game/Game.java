package de.bb6.irrgarten.game;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;

/**
 * Die Spielregeln vom „Schiebe-Irrgarten“. Enthält keinen Android-Code.
 * Das Brett hat 7 × 7 Platten. Felder werden als Zahl 0..48 (Zeile * 7 + Spalte) gezählt.
 */
public final class Game {

    public static final int N = 7;
    public static final int CELLS = N * N;
    public static final int TREASURES = 24;

    // Öffnungen einer Platte (Bitmaske)
    public static final int UP = 1, RIGHT = 2, DOWN = 4, LEFT = 8;

    /** Die Schätze im Irrgarten. */
    public static final String[] SYMBOL = {
            "🍄", "🌙", "⭐", "🔔", "🐟", "🐞", "🍀", "🎈", "⚓", "🎁", "🍒", "🐢",
            "🐝", "🌵", "🏆", "🎩", "🐙", "🍎", "🌻", "🐌", "🎻", "🍩", "🚲", "🌈",
    };
    public static final String[] SYMBOL_NAME = {
            "Pilz", "Mond", "Stern", "Glocke", "Fisch", "Marienkäfer", "Kleeblatt", "Luftballon",
            "Anker", "Geschenk", "Kirschen", "Schildkröte", "Biene", "Kaktus", "Pokal", "Zylinder",
            "Krake", "Apfel", "Sonnenblume", "Schnecke", "Geige", "Donut", "Fahrrad", "Regenbogen",
    };

    // Spielphasen
    public static final int PUSH = 0;  // Platte einschieben
    public static final int MOVE = 1;  // Figur ziehen
    public static final int OVER = 2;

    /** Startecken der Spieler (im Uhrzeigersinn ab oben links). */
    public static final int[] HOME = {0, 6, 48, 42};

    // Einstellungen
    public final String[] names;
    public final boolean[] computer;
    public final int cardsEach;      // Karten pro Spieler
    public final boolean returnHome; // nach der letzten Karte zurück zur Startecke

    // Zustand
    public final int[] open = new int[CELLS];
    public final int[] treasure = new int[CELLS]; // -1 = kein Schatz
    public int spareOpen, spareTreasure = -1;
    public final int[] pos;
    public final List<List<Integer>> cards = new ArrayList<>(); // noch zu suchen, [0] = aktuelles Ziel (-1 = verdeckt)
    public final List<List<Integer>> found = new ArrayList<>();
    public int current;
    public int phase = PUSH;
    public int lastSlot = -1;   // zuletzt benutzter Einschub
    public int pushCount;       // zählt hoch, damit die Anzeige das Schieben animieren kann
    public int winner = -1;
    public int turns;
    public String message = "";
    private Random rnd;

    public Game(String[] names, boolean[] computer, int cardsEach, boolean returnHome, long seed) {
        this.names = names;
        this.computer = computer != null ? computer : new boolean[names.length];
        this.returnHome = returnHome;
        rnd = new Random(seed);
        int n = names.length;
        int max = TREASURES / n;
        this.cardsEach = cardsEach <= 0 || cardsEach > max ? max : cardsEach;
        pos = new int[n];
        for (int i = 0; i < n; i++) pos[i] = HOME[i];
        buildBoard();
        List<Integer> deck = new ArrayList<>();
        for (int i = 0; i < TREASURES; i++) deck.add(i);
        Collections.shuffle(deck, rnd);
        for (int p = 0; p < n; p++) {
            cards.add(new ArrayList<>(deck.subList(p * this.cardsEach, (p + 1) * this.cardsEach)));
            found.add(new ArrayList<Integer>());
        }
        current = 0;
        message = startMessage();
    }

    private Game(String[] names, boolean[] computer, int cardsEach, boolean returnHome) {
        this.names = names;
        this.computer = computer;
        this.cardsEach = cardsEach;
        this.returnHome = returnHome;
        pos = new int[names.length];
        rnd = new Random();
    }

    public int players() {
        return names.length;
    }

    public static int row(int cell) {
        return cell / N;
    }

    public static int col(int cell) {
        return cell % N;
    }

    public static boolean isFixed(int cell) {
        return row(cell) % 2 == 0 && col(cell) % 2 == 0;
    }

    public static int rotate(int o) {
        return ((o << 1) | (o >> 3)) & 15;
    }

    // ------------------------------------------------------------ Brett bauen

    private void buildBoard() {
        // Feste Platten
        for (int i = 0; i < CELLS; i++) treasure[i] = -1;
        open[0] = RIGHT | DOWN;
        open[6] = DOWN | LEFT;
        open[48] = UP | LEFT;
        open[42] = UP | RIGHT;
        int[] fixedT = {2, 4, 14, 28, 20, 34, 44, 46, 16, 18, 30, 32};
        int[] fixedOpen = {
                RIGHT | DOWN | LEFT, RIGHT | DOWN | LEFT,   // oben
                UP | RIGHT | DOWN, UP | RIGHT | DOWN,        // links
                UP | DOWN | LEFT, UP | DOWN | LEFT,          // rechts
                UP | RIGHT | LEFT, UP | RIGHT | LEFT,        // unten
                RIGHT | DOWN | LEFT, UP | DOWN | LEFT,       // innen
                UP | RIGHT | DOWN, UP | RIGHT | LEFT,
        };
        List<Integer> t = new ArrayList<>();
        for (int i = 0; i < TREASURES; i++) t.add(i);
        Collections.shuffle(t, rnd);
        for (int i = 0; i < fixedT.length; i++) {
            open[fixedT[i]] = fixedOpen[i];
            treasure[fixedT[i]] = t.get(i);
        }
        // Bewegliche Platten: 13 gerade, 15 Kurven (6 mit Schatz), 6 Abzweigungen (alle mit Schatz)
        List<int[]> tiles = new ArrayList<>();
        int ti = 12;
        for (int i = 0; i < 13; i++) tiles.add(new int[]{UP | DOWN, -1});
        for (int i = 0; i < 15; i++) tiles.add(new int[]{UP | RIGHT, i < 6 ? t.get(ti++) : -1});
        for (int i = 0; i < 6; i++) tiles.add(new int[]{UP | RIGHT | DOWN, t.get(ti++)});
        Collections.shuffle(tiles, rnd);
        int k = 0;
        for (int c = 0; c < CELLS; c++) {
            if (isFixed(c)) continue;
            int[] tile = tiles.get(k++);
            int o = tile[0];
            for (int r = rnd.nextInt(4); r > 0; r--) o = rotate(o);
            open[c] = o;
            treasure[c] = tile[1];
        }
        int[] last = tiles.get(k);
        spareOpen = last[0];
        spareTreasure = last[1];
    }

    // ------------------------------------------------------------ Einschübe

    /** 12 Einschübe: 0–2 oben, 3–5 rechts, 6–8 unten, 9–11 links. */
    public static int[] line(int slot) {
        int side = slot / 3, k = 1 + 2 * (slot % 3);
        int[] l = new int[N];
        for (int i = 0; i < N; i++) {
            switch (side) {
                case 0: l[i] = i * N + k; break;            // oben, schiebt nach unten
                case 1: l[i] = k * N + (N - 1 - i); break;  // rechts, schiebt nach links
                case 2: l[i] = (N - 1 - i) * N + k; break;  // unten, schiebt nach oben
                default: l[i] = k * N + i; break;           // links, schiebt nach rechts
            }
        }
        return l;
    }

    public static int opposite(int slot) {
        return ((slot / 3 + 2) % 4) * 3 + slot % 3;
    }

    /** Der Einschub, der den letzten Schub rückgängig machen würde (verboten). */
    public int blockedSlot() {
        return lastSlot < 0 ? -1 : opposite(lastSlot);
    }

    // ------------------------------------------------------------ Aktionen

    public boolean rotateSpare() {
        if (phase != PUSH) return false;
        spareOpen = rotate(spareOpen);
        return true;
    }

    public boolean push(int slot) {
        if (phase != PUSH || slot < 0 || slot >= 12 || slot == blockedSlot()) return false;
        int[] l = line(slot);
        int outOpen = open[l[N - 1]], outT = treasure[l[N - 1]];
        for (int i = N - 1; i > 0; i--) {
            open[l[i]] = open[l[i - 1]];
            treasure[l[i]] = treasure[l[i - 1]];
        }
        open[l[0]] = spareOpen;
        treasure[l[0]] = spareTreasure;
        spareOpen = outOpen;
        spareTreasure = outT;
        for (int p = 0; p < pos.length; p++) {
            for (int i = 0; i < N; i++) {
                if (pos[p] == l[i]) {
                    pos[p] = i == N - 1 ? l[0] : l[i + 1];
                    break;
                }
            }
        }
        lastSlot = slot;
        pushCount++;
        phase = MOVE;
        message = "Jetzt die Figur ziehen: Tippe auf ein leuchtendes Feld (oder auf die eigene Figur, um stehen zu bleiben).";
        return true;
    }

    /** Alle Felder, die die aktuelle Figur über offene Gänge erreichen kann (auch das eigene). */
    public boolean[] reachable() {
        return reachableFrom(pos[current]);
    }

    public boolean[] reachableFrom(int start) {
        boolean[] seen = new boolean[CELLS];
        ArrayDeque<Integer> q = new ArrayDeque<>();
        seen[start] = true;
        q.add(start);
        while (!q.isEmpty()) {
            int c = q.poll();
            int r = row(c), co = col(c);
            if (r > 0 && (open[c] & UP) != 0 && (open[c - N] & DOWN) != 0 && !seen[c - N]) {
                seen[c - N] = true;
                q.add(c - N);
            }
            if (r < N - 1 && (open[c] & DOWN) != 0 && (open[c + N] & UP) != 0 && !seen[c + N]) {
                seen[c + N] = true;
                q.add(c + N);
            }
            if (co > 0 && (open[c] & LEFT) != 0 && (open[c - 1] & RIGHT) != 0 && !seen[c - 1]) {
                seen[c - 1] = true;
                q.add(c - 1);
            }
            if (co < N - 1 && (open[c] & RIGHT) != 0 && (open[c + 1] & LEFT) != 0 && !seen[c + 1]) {
                seen[c + 1] = true;
                q.add(c + 1);
            }
        }
        return seen;
    }

    public boolean move(int cell) {
        if (phase != MOVE || cell < 0 || cell >= CELLS || !reachable()[cell]) return false;
        int p = current;
        pos[p] = cell;
        List<Integer> my = cards.get(p);
        String msg;
        if (!my.isEmpty() && my.get(0) >= 0 && treasure[cell] == my.get(0)) {
            int t = my.remove(0);
            found.get(p).add(t);
            msg = names[p] + " hat " + SYMBOL_NAME[t] + " " + SYMBOL[t] + " gefunden!";
            if (!my.isEmpty()) msg += " Noch " + my.size() + " Karte" + (my.size() == 1 ? "" : "n") + ".";
            else if (returnHome) msg += " Alle Karten geschafft – jetzt zurück zur Startecke!";
        } else {
            msg = "";
        }
        if (my.isEmpty() && (!returnHome || cell == HOME[p])) {
            phase = OVER;
            winner = p;
            message = names[p] + " hat gewonnen!";
            return true;
        }
        turns++;
        current = (current + 1) % names.length;
        phase = PUSH;
        message = (msg.isEmpty() ? "" : msg + "\n") + startMessage();
        return true;
    }

    private String startMessage() {
        return names[current] + ": Platte drehen, dann auf einen Pfeil am Rand tippen, um sie einzuschieben.";
    }

    /** Aktuelles Ziel des Spielers: Schatznummer, -2 = zurück zur Startecke, -1 = verdeckt/unbekannt. */
    public int target(int p) {
        List<Integer> my = cards.get(p);
        if (my.isEmpty()) return returnHome ? -2 : -1;
        return my.get(0);
    }

    /** Feld, auf dem ein Schatz gerade liegt (-1 = auf der übrigen Platte). */
    public int cellOf(int t) {
        for (int c = 0; c < CELLS; c++) if (treasure[c] == t) return c;
        return -1;
    }

    // ------------------------------------------------------------ Speichern / Übertragen

    public JSONObject toJson() throws JSONException {
        return toJsonFor(null);
    }

    /** visible = Spieler, deren Karten mitgeschickt werden; null = alle (Speichern / ein Tablet). */
    public JSONObject toJsonFor(boolean[] visible) throws JSONException {
        JSONObject o = new JSONObject();
        o.put("names", new JSONArray(java.util.Arrays.asList(names)));
        JSONArray comp = new JSONArray();
        for (boolean b : computer) comp.put(b);
        o.put("comp", comp);
        o.put("each", cardsEach);
        o.put("home", returnHome);
        JSONArray op = new JSONArray(), tr = new JSONArray(), ps = new JSONArray();
        for (int i = 0; i < CELLS; i++) {
            op.put(open[i]);
            tr.put(treasure[i]);
        }
        for (int p : pos) ps.put(p);
        o.put("open", op);
        o.put("tr", tr);
        o.put("pos", ps);
        o.put("so", spareOpen);
        o.put("st", spareTreasure);
        JSONArray cs = new JSONArray(), fs = new JSONArray();
        for (int p = 0; p < names.length; p++) {
            JSONArray c = new JSONArray();
            boolean show = visible == null || visible[p] || phase == OVER;
            for (int t : cards.get(p)) c.put(show ? t : -1);
            cs.put(c);
            fs.put(new JSONArray(found.get(p)));
        }
        o.put("cards", cs);
        o.put("found", fs);
        o.put("cur", current);
        o.put("phase", phase);
        o.put("last", lastSlot);
        o.put("pc", pushCount);
        o.put("win", winner);
        o.put("turns", turns);
        o.put("msg", message);
        return o;
    }

    public static Game fromJson(JSONObject o) throws JSONException {
        JSONArray n = o.getJSONArray("names");
        String[] names = new String[n.length()];
        for (int i = 0; i < names.length; i++) names[i] = n.getString(i);
        boolean[] comp = new boolean[names.length];
        JSONArray ca = o.optJSONArray("comp");
        for (int i = 0; ca != null && i < comp.length; i++) comp[i] = ca.optBoolean(i);
        Game g = new Game(names, comp, o.getInt("each"), o.getBoolean("home"));
        JSONArray op = o.getJSONArray("open"), tr = o.getJSONArray("tr"), ps = o.getJSONArray("pos");
        for (int i = 0; i < CELLS; i++) {
            g.open[i] = op.getInt(i);
            g.treasure[i] = tr.getInt(i);
        }
        for (int p = 0; p < names.length; p++) g.pos[p] = ps.getInt(p);
        g.spareOpen = o.getInt("so");
        g.spareTreasure = o.getInt("st");
        JSONArray cs = o.getJSONArray("cards"), fs = o.getJSONArray("found");
        for (int p = 0; p < names.length; p++) {
            List<Integer> c = new ArrayList<>(), f = new ArrayList<>();
            JSONArray a = cs.getJSONArray(p), b = fs.getJSONArray(p);
            for (int i = 0; i < a.length(); i++) c.add(a.getInt(i));
            for (int i = 0; i < b.length(); i++) f.add(b.getInt(i));
            g.cards.add(c);
            g.found.add(f);
        }
        g.current = o.getInt("cur");
        g.phase = o.getInt("phase");
        g.lastSlot = o.getInt("last");
        g.pushCount = o.getInt("pc");
        g.winner = o.getInt("win");
        g.turns = o.optInt("turns");
        g.message = o.optString("msg");
        return g;
    }

    public Game copy() {
        try {
            return fromJson(toJson());
        } catch (JSONException e) {
            throw new IllegalStateException(e);
        }
    }
}
