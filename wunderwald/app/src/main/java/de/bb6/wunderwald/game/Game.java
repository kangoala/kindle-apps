package de.bb6.wunderwald.game;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;

/** Die Spielregeln von „Wunderwald“. Enthält keinen Android-Code. */
public final class Game {

    /** Die Schätze, die unter den Bäumen versteckt sind. */
    public static final String[] SYMBOL = {
            "🍎", // Apfel
            "🐸", // Frosch
            "👑", // Krone
            "🔑", // Schlüssel
            "🍄", // Pilz
            "🌹", // Rose
            "🌙", // Mond
            "⭐",       // Stern
            "🔔", // Glocke
            "💍", // Ring
            "🐟", // Fisch
            "🦄", // Einhorn
            "🍀", // Kleeblatt
            "🐞", // Marienkäfer
            "🎁", // Geschenk
    };
    public static final String[] SYMBOL_NAME = {
            "Apfel", "Frosch", "Krone", "Schlüssel", "Pilz", "Rose",
            "Mond", "Stern", "Glocke", "Ring", "Fisch", "Einhorn",
            "Kleeblatt", "Marienkäfer", "Geschenk",
    };

    // Spielphasen
    public static final int ROLL = 0;      // würfeln
    public static final int MOVE = 1;      // Zielfeld wählen (oder Pasch nutzen)
    public static final int PEEK_ANY = 2;  // Pasch: beliebigen Baum wählen
    public static final int PEEK = 3;      // geheim unter einen Baum schauen
    public static final int GUESS = 4;     // im Schloss: Baum zum Aufdecken wählen
    public static final int REVEAL = 5;    // Ergebnis des Aufdeckens zeigen
    public static final int OVER = 6;
    public static final int JUMP = 7;      // Pasch: Bäumchen wählen, zu dem man springt

    /** Pasch-Regeln: 0 = nichts Besonderes, 1 = beliebigen Baum ansehen, 2 = Suchkarte tauschen oder zum Baum springen. */
    public static final int PASCH_OFF = 0, PASCH_PEEK = 1, PASCH_SWAP_JUMP = 2;

    public final Board board = new Board();
    private final Random rnd;

    // Einstellungen
    public final String[] names;
    public final int goal;            // so viele Karten zum Sieg (0 = bis alle Karten weg sind)
    public final boolean knockOut;    // Figuren nach Hause schicken
    public final boolean doublePeek;  // Pasch: beliebigen Baum ansehen (paschMode == PASCH_PEEK)
    public final int paschMode;
    /** Würfel einzeln: erst mit einer Zahl ziehen, dann mit der anderen (statt Summe). */
    public final boolean split;
    /** Computer-Mitspieler? */
    public final boolean[] computer;
    /** Stärke der Computer: 0 = leicht, 1 = mittel, 2 = schlau. */
    public final int level;
    /** Was jeder Spieler über die Bäume weiß (-1 = unbekannt). Nur für die Computer wichtig. */
    public final int[][] known;

    // Zustand
    public final int[] pos;
    public final List<List<Integer>> won = new ArrayList<>();
    public final int[] treeSymbol;
    public final List<Integer> deck = new ArrayList<>();
    public int current;
    public int phase = ROLL;
    public int d1, d2;
    public int peekTree = -1;
    public int revealTree = -1;
    public boolean revealHit;
    /** Würfel einzeln: schon benutzt? Welcher ist gewählt (1 oder 2)? */
    public boolean used1, used2;
    public int sel = 1;
    /** Der Zug wurde für eine Pasch-Aktion verwendet. */
    public boolean paschUsed;
    public String message = "";
    public int turns;

    public Game(String[] names, int goal, boolean knockOut, boolean doublePeek, long seed) {
        this(names, new boolean[names.length], 1, goal, knockOut, doublePeek ? PASCH_PEEK : PASCH_OFF, false, seed);
    }

    public Game(String[] names, boolean[] computer, int level, int goal, boolean knockOut, int paschMode,
                boolean split, long seed) {
        this.names = names;
        this.computer = computer;
        this.level = level;
        this.goal = goal;
        this.knockOut = knockOut;
        this.paschMode = paschMode;
        this.doublePeek = paschMode == PASCH_PEEK;
        this.split = split;
        rnd = new Random(seed);
        pos = new int[names.length];
        for (int i = 0; i < names.length; i++) {
            pos[i] = board.start;
            won.add(new ArrayList<Integer>());
        }
        List<Integer> s = new ArrayList<>();
        for (int i = 0; i < board.trees(); i++) s.add(i);
        Collections.shuffle(s, rnd);
        known = new int[names.length][board.trees()];
        for (int[] k : known) java.util.Arrays.fill(k, -1);
        treeSymbol = new int[board.trees()];
        for (int i = 0; i < treeSymbol.length; i++) treeSymbol[i] = s.get(i);
        for (int i = 0; i < board.trees(); i++) deck.add(i);
        Collections.shuffle(deck, rnd);
        message = names[0] + " beginnt. Bitte würfeln.";
    }

    public boolean isComputer(int p) {
        return p >= 0 && p < computer.length && computer[p];
    }

    /** Merkt sich einen Schatz. Leichte Computer vergessen öfter. */
    private void remember(int p, int tree) {
        if (computer[p]) {
            double forget = level == 0 ? 0.45 : level == 1 ? 0.15 : 0.0;
            if (rnd.nextDouble() < forget) return;
        }
        known[p][tree] = treeSymbol[tree];
    }

    public int players() {
        return names.length;
    }

    /** Das gerade gesuchte Symbol (oberste Karte) oder -1. */
    public int wanted() {
        return deck.isEmpty() ? -1 : deck.get(0);
    }

    public boolean isDouble() {
        return d1 == d2;
    }

    public void roll() {
        if (phase != ROLL) return;
        d1 = 1 + rnd.nextInt(6);
        d2 = 1 + rnd.nextInt(6);
        phase = MOVE;
        used1 = used2 = false;
        paschUsed = false;
        sel = d1 >= d2 ? 1 : 2;
        String who = names[current];
        if (split && targets().isEmpty()) sel = sel == 1 ? 2 : 1;
        if (targets().isEmpty() && !canPasch()) {
            message = who + " würfelt " + d1 + " und " + d2 + ", kann aber nicht ziehen.";
            nextPlayer();
            return;
        }
        String how = split ? " Wähle, mit welcher Zahl du zuerst ziehst, und tippe ein leuchtendes Feld"
                : " Wähle ein leuchtendes Feld";
        message = who + " würfelt " + d1 + " und " + d2 + "." + how
                + (canPasch() ? " – oder nutze den Pasch." : ".");
    }

    /** Wert eines Würfels (1 oder 2). */
    public int die(int i) {
        return i == 1 ? d1 : d2;
    }

    public boolean dieUsed(int i) {
        return i == 1 ? used1 : used2;
    }

    /** Pasch-Aktion möglich? (Nur vor dem ersten Ziehen.) */
    public boolean canPasch() {
        return phase == MOVE && paschMode != PASCH_OFF && isDouble() && !used1 && !used2;
    }

    /** Würfel einzeln: mit welcher Zahl soll gezogen werden? */
    public boolean selectDie(int i) {
        if (phase != MOVE || !split || (i != 1 && i != 2) || dieUsed(i)) return false;
        sel = i;
        return true;
    }

    /** Würfel einzeln: die zweite Zahl verfallen lassen. */
    public boolean skipRest() {
        if (phase != MOVE || !split || !(used1 || used2)) return false;
        message = names[current] + " verzichtet auf den zweiten Würfel.";
        nextPlayer();
        return true;
    }

    /** Nach einem Zug (und ggf. Nachsehen/Raten): weiter mit dem zweiten Würfel oder nächster Spieler. */
    private void afterMove(String m) {
        if (split && !paschUsed && !(used1 && used2)) {
            sel = used1 ? 2 : 1;
            phase = MOVE;
            if (targets().isEmpty()) {
                message = m + names[current] + " kann mit der " + die(sel) + " nicht weiterziehen.";
                nextPlayer();
                return;
            }
            message = m + names[current] + ": Jetzt mit der " + die(sel) + " weiterziehen (in jede Richtung).";
            return;
        }
        message = m;
        nextPlayer();
    }

    /** Ziele mit Würfel 1, Würfel 2 oder der Summe. */
    public Set<Integer> targets() {
        Set<Integer> t = new HashSet<>();
        if (phase != MOVE) return t;
        int from = pos[current];
        if (split) {
            if (!dieUsed(sel)) t.addAll(board.reachable(from, die(sel)));
        } else {
            t.addAll(board.reachable(from, d1));
            t.addAll(board.reachable(from, d2));
            t.addAll(board.reachable(from, d1 + d2));
        }
        t.remove(from);
        return t;
    }

    public boolean moveTo(int field) {
        if (phase != MOVE || !targets().contains(field)) return false;
        if (split) {
            if (sel == 1) used1 = true;
            else used2 = true;
        }
        landOn(field);
        return true;
    }

    /** Figur auf ein Feld setzen und auslösen, was dort passiert. */
    private void landOn(int field) {
        String who = names[current];
        pos[current] = field;
        StringBuilder m = new StringBuilder();
        int type = board.type.get(field);
        if (knockOut && type != Board.START && type != Board.CASTLE) {
            for (int p = 0; p < players(); p++) {
                if (p != current && pos[p] == field) {
                    pos[p] = board.start;
                    m.append(names[p]).append(" muss zurück zum Start! ");
                }
            }
        }
        if (type == Board.TREE) {
            peekTree = board.treeIndex.get(field);
            phase = PEEK;
            message = m + who + " steht an einem Baum und darf heimlich nachsehen.";
        } else if (type == Board.CASTLE && wanted() >= 0) {
            phase = GUESS;
            message = m + who + " ist im Schloss! Tippe auf den Baum, unter dem "
                    + SYMBOL_NAME[wanted()] + " " + SYMBOL[wanted()] + " liegt.";
        } else {
            afterMove(m.toString());
        }
    }

    public boolean usePasch() {
        if (!canPasch() || paschMode != PASCH_PEEK) return false;
        phase = PEEK_ANY;
        message = names[current] + " nutzt den Pasch: Tippe auf einen beliebigen Baum.";
        return true;
    }

    /** Pasch: die gesuchte Karte unter den Stapel legen, eine neue wird gesucht. */
    public boolean swapCard() {
        if (!canPasch() || paschMode != PASCH_SWAP_JUMP || deck.size() < 2) return false;
        deck.add(deck.remove(0));
        paschUsed = true;
        message = names[current] + " tauscht die Suchkarte. Neu gesucht: " + SYMBOL_NAME[wanted()] + " "
                + SYMBOL[wanted()] + ".";
        nextPlayer();
        return true;
    }

    /** Pasch: zu einem beliebigen Bäumchen springen (dann dort nachsehen). */
    public boolean useJump() {
        if (!canPasch() || paschMode != PASCH_SWAP_JUMP) return false;
        phase = JUMP;
        message = names[current] + " nutzt den Pasch: Tippe auf das Bäumchen, zu dem du springen willst.";
        return true;
    }

    public void cancelPasch() {
        if (phase == PEEK_ANY || phase == JUMP) {
            phase = MOVE;
            message = names[current] + ": Wähle ein leuchtendes Feld – oder nutze den Pasch.";
        }
    }

    /** Tippt auf einen Baum (für Pasch oder Raten im Schloss). */
    public boolean chooseTree(int tree) {
        if (tree < 0 || tree >= board.trees()) return false;
        if (phase == JUMP) {
            paschUsed = true;
            landOn(board.treeField[tree]);
            return true;
        }
        if (phase == PEEK_ANY) {
            paschUsed = true;
            peekTree = tree;
            phase = PEEK;
            message = names[current] + " schaut heimlich unter einen Baum.";
            return true;
        }
        if (phase == GUESS) {
            revealTree = tree;
            for (int p = 0; p < players(); p++) remember(p, tree);
            int w = wanted();
            revealHit = treeSymbol[tree] == w;
            String who = names[current];
            if (revealHit) {
                deck.remove(0);
                won.get(current).add(w);
                message = "Richtig! " + who + " bekommt die Karte " + SYMBOL_NAME[w] + " " + SYMBOL[w] + ".";
            } else {
                message = "Leider falsch: Dort liegt " + SYMBOL_NAME[treeSymbol[tree]] + " "
                        + SYMBOL[treeSymbol[tree]] + ".";
            }
            phase = REVEAL;
            return true;
        }
        return false;
    }

    /** Geheimes Nachsehen oder Aufdecken ist fertig. */
    public void done() {
        if (phase == PEEK) {
            remember(current, peekTree);
            peekTree = -1;
            afterMove("");
        } else if (phase == REVEAL) {
            revealTree = -1;
            if (gameOver()) {
                phase = OVER;
                message = winnerText();
            } else {
                String extra = revealHit && wanted() >= 0
                        ? "Neue Suchkarte: " + SYMBOL_NAME[wanted()] + " " + SYMBOL[wanted()] + ". " : "";
                afterMove(extra);
            }
        }
    }

    private boolean gameOver() {
        if (deck.isEmpty()) return true;
        return goal > 0 && won.get(current).size() >= goal;
    }

    public List<Integer> winners() {
        int best = -1;
        for (List<Integer> w : won) best = Math.max(best, w.size());
        List<Integer> r = new ArrayList<>();
        for (int p = 0; p < players(); p++) if (won.get(p).size() == best) r.add(p);
        return r;
    }

    public String winnerText() {
        List<Integer> w = winners();
        if (w.size() == 1) return names[w.get(0)] + " gewinnt!";
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < w.size(); i++) {
            if (i > 0) b.append(i == w.size() - 1 ? " und " : ", ");
            b.append(names[w.get(i)]);
        }
        return "Gleichstand: " + b + " gewinnen gemeinsam!";
    }

    private void nextPlayer() {
        current = (current + 1) % players();
        if (current == 0) turns++;
        phase = ROLL;
        message = (message.isEmpty() ? "" : message + "\n") + names[current] + " ist dran. Bitte würfeln.";
    }

    // ---- Computer-Mitspieler ----

    /** Führt einen Schritt für den Computer am Zug aus. Gibt false zurück, wenn nichts zu tun ist. */
    public boolean computerStep() {
        if (!isComputer(current) || phase == OVER) return false;
        int[] k = known[current];
        int w = wanted();
        int wantedTree = -1;
        for (int t = 0; t < k.length; t++) if (w >= 0 && k[t] == w) wantedTree = t;
        switch (phase) {
            case ROLL:
                roll();
                return true;
            case MOVE: {
                // mögliche Ziele, je Ziel der Würfel, mit dem es erreicht wird (0 = egal)
                java.util.Map<Integer, Integer> cand = new java.util.HashMap<>();
                if (split) {
                    int keep = sel;
                    for (int di = 1; di <= 2; di++) {
                        if (dieUsed(di)) continue;
                        sel = di;
                        for (int f : targets()) if (!cand.containsKey(f)) cand.put(f, di);
                    }
                    sel = keep;
                } else {
                    for (int f : targets()) cand.put(f, 0);
                }
                Set<Integer> t = cand.keySet();
                // 1. Gesuchten Schatz kennt er und kommt ins Schloss: hin!
                if (wantedTree >= 0 && t.contains(board.castle)) return go(board.castle, cand);
                // 2. Unbekannten Baum erreichen: nachsehen
                List<Integer> unknownTrees = new ArrayList<>();
                for (int f : t) {
                    int ti = board.treeIndex.get(f);
                    if (ti >= 0 && k[ti] < 0) unknownTrees.add(f);
                }
                if (wantedTree < 0 && !unknownTrees.isEmpty()) {
                    return go(unknownTrees.get(rnd.nextInt(unknownTrees.size())), cand);
                }
                // 3. Pasch nutzen
                if (canPasch() && wantedTree < 0 && firstUnknown(k) >= 0) {
                    if (paschMode == PASCH_PEEK) return usePasch();
                    if (paschMode == PASCH_SWAP_JUMP) return useJump();
                }
                if (t.isEmpty()) return split ? skipRest() : false;
                // 4. Sonst Richtung Schloss (Ort bekannt) bzw. Richtung unbekannter Bäume
                int[] dist;
                if (wantedTree >= 0 || firstUnknown(k) < 0) {
                    dist = board.distancesTo(board.castle);
                } else {
                    dist = new int[board.size()];
                    java.util.Arrays.fill(dist, Integer.MAX_VALUE);
                    for (int ti = 0; ti < k.length; ti++) {
                        if (k[ti] >= 0) continue;
                        int[] d = board.distancesTo(board.treeField[ti]);
                        for (int i = 0; i < d.length; i++) dist[i] = Math.min(dist[i], d[i]);
                    }
                }
                int best = -1, bestScore = Integer.MAX_VALUE;
                for (int f : t) {
                    int score = dist[f] * 10;
                    // Andere hinauswerfen ist willkommen
                    for (int p = 0; p < players(); p++) if (p != current && pos[p] == f && knockOut) score -= 5;
                    if (level == 0) score += rnd.nextInt(40);
                    else score += rnd.nextInt(5);
                    if (score < bestScore) {
                        bestScore = score;
                        best = f;
                    }
                }
                if (best < 0) return false;
                return go(best, cand);
            }
            case JUMP: {
                int u = randomUnknown(k);
                return chooseTree(u >= 0 ? u : rnd.nextInt(board.trees()));
            }
            case PEEK_ANY: {
                int u = randomUnknown(k);
                return chooseTree(u >= 0 ? u : rnd.nextInt(board.trees()));
            }
            case PEEK:
            case REVEAL:
                done();
                return true;
            case GUESS: {
                if (wantedTree >= 0) return chooseTree(wantedTree);
                int u = randomUnknown(k);
                return chooseTree(u >= 0 ? u : rnd.nextInt(board.trees()));
            }
        }
        return false;
    }

    private boolean go(int field, java.util.Map<Integer, Integer> cand) {
        Integer di = cand.get(field);
        if (split && di != null && di > 0) sel = di;
        return moveTo(field);
    }

    private int firstUnknown(int[] k) {
        for (int t = 0; t < k.length; t++) if (k[t] < 0) return t;
        return -1;
    }

    private int randomUnknown(int[] k) {
        List<Integer> u = new ArrayList<>();
        for (int t = 0; t < k.length; t++) if (k[t] < 0) u.add(t);
        return u.isEmpty() ? -1 : u.get(rnd.nextInt(u.size()));
    }

    // ---- Speichern ----

    public JSONObject toJson() throws JSONException {
        JSONObject o = new JSONObject();
        o.put("names", new JSONArray(java.util.Arrays.asList(names)));
        o.put("goal", goal);
        o.put("knockOut", knockOut);
        o.put("doublePeek", doublePeek);
        o.put("paschMode", paschMode);
        o.put("split", split);
        o.put("used1", used1);
        o.put("used2", used2);
        o.put("sel", sel);
        o.put("paschUsed", paschUsed);
        o.put("pos", ints(pos));
        JSONArray w = new JSONArray();
        for (List<Integer> l : won) w.put(new JSONArray(l));
        o.put("won", w);
        o.put("treeSymbol", ints(treeSymbol));
        o.put("deck", new JSONArray(deck));
        o.put("current", current);
        o.put("phase", phase);
        o.put("d1", d1);
        o.put("d2", d2);
        o.put("peekTree", peekTree);
        o.put("revealTree", revealTree);
        o.put("revealHit", revealHit);
        o.put("message", message);
        o.put("turns", turns);
        JSONArray cp = new JSONArray();
        for (boolean b : computer) cp.put(b);
        o.put("computer", cp);
        o.put("level", level);
        JSONArray kn = new JSONArray();
        for (int[] k : known) kn.put(ints(k));
        o.put("known", kn);
        return o;
    }

    /**
     * Spielstand für ein Tablet im WLAN: Verdeckte Schätze werden weggelassen,
     * außer dem, den dieser Spieler gerade heimlich ansieht, dem aufgedeckten und am Ende allen.
     */
    public JSONObject toJsonFor(int viewer) throws JSONException {
        JSONObject o = toJson();
        JSONArray t = new JSONArray();
        for (int k = 0; k < treeSymbol.length; k++) {
            boolean visible = phase == OVER
                    || (phase == REVEAL && k == revealTree)
                    || (phase == PEEK && viewer == current && k == peekTree);
            t.put(visible ? treeSymbol[k] : -1);
        }
        o.put("treeSymbol", t);
        // Reihenfolge der Suchkarten nicht verraten: nur die oberste zählt
        JSONArray d = new JSONArray();
        for (int i = 0; i < deck.size(); i++) d.put(i == 0 ? deck.get(0) : -1);
        o.put("deck", d);
        o.remove("known"); // Gedächtnis der anderen nicht verraten
        return o;
    }

    public static Game fromJson(JSONObject o) throws JSONException {
        JSONArray n = o.getJSONArray("names");
        String[] names = new String[n.length()];
        for (int i = 0; i < names.length; i++) names[i] = n.getString(i);
        boolean[] cp = new boolean[names.length];
        JSONArray ca = o.optJSONArray("computer");
        for (int i = 0; ca != null && i < cp.length; i++) cp[i] = ca.getBoolean(i);
        Game g = new Game(names, cp, o.optInt("level", 1), o.getInt("goal"), o.getBoolean("knockOut"),
                o.optInt("paschMode", o.optBoolean("doublePeek") ? PASCH_PEEK : PASCH_OFF),
                o.optBoolean("split"), System.nanoTime());
        g.used1 = o.optBoolean("used1");
        g.used2 = o.optBoolean("used2");
        g.sel = o.optInt("sel", 1);
        g.paschUsed = o.optBoolean("paschUsed");
        JSONArray kn = o.optJSONArray("known");
        for (int p = 0; kn != null && p < names.length; p++) read(kn.getJSONArray(p), g.known[p]);
        read(o.getJSONArray("pos"), g.pos);
        read(o.getJSONArray("treeSymbol"), g.treeSymbol);
        JSONArray w = o.getJSONArray("won");
        for (int p = 0; p < names.length; p++) {
            g.won.get(p).clear();
            JSONArray l = w.getJSONArray(p);
            for (int i = 0; i < l.length(); i++) g.won.get(p).add(l.getInt(i));
        }
        g.deck.clear();
        JSONArray d = o.getJSONArray("deck");
        for (int i = 0; i < d.length(); i++) g.deck.add(d.getInt(i));
        g.current = o.getInt("current");
        g.phase = o.getInt("phase");
        g.d1 = o.getInt("d1");
        g.d2 = o.getInt("d2");
        g.peekTree = o.getInt("peekTree");
        g.revealTree = o.getInt("revealTree");
        g.revealHit = o.getBoolean("revealHit");
        g.message = o.getString("message");
        g.turns = o.getInt("turns");
        return g;
    }

    private static JSONArray ints(int[] a) {
        JSONArray r = new JSONArray();
        for (int v : a) r.put(v);
        return r;
    }

    private static void read(JSONArray a, int[] into) throws JSONException {
        for (int i = 0; i < into.length; i++) into[i] = a.getInt(i);
    }
}
