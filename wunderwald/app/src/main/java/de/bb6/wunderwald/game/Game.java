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
    };
    public static final String[] SYMBOL_NAME = {
            "Apfel", "Frosch", "Krone", "Schlüssel", "Pilz", "Rose",
            "Mond", "Stern", "Glocke", "Ring", "Fisch", "Einhorn",
    };

    // Spielphasen
    public static final int ROLL = 0;      // würfeln
    public static final int MOVE = 1;      // Zielfeld wählen (oder Pasch nutzen)
    public static final int PEEK_ANY = 2;  // Pasch: beliebigen Baum wählen
    public static final int PEEK = 3;      // geheim unter einen Baum schauen
    public static final int GUESS = 4;     // im Schloss: Baum zum Aufdecken wählen
    public static final int REVEAL = 5;    // Ergebnis des Aufdeckens zeigen
    public static final int OVER = 6;

    public final Board board = new Board();
    private final Random rnd;

    // Einstellungen
    public final String[] names;
    public final int goal;            // so viele Karten zum Sieg (0 = bis alle Karten weg sind)
    public final boolean knockOut;    // Figuren nach Hause schicken
    public final boolean doublePeek;  // Pasch: beliebigen Baum ansehen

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
    public String message = "";
    public int turns;

    public Game(String[] names, int goal, boolean knockOut, boolean doublePeek, long seed) {
        this.names = names;
        this.goal = goal;
        this.knockOut = knockOut;
        this.doublePeek = doublePeek;
        rnd = new Random(seed);
        pos = new int[names.length];
        for (int i = 0; i < names.length; i++) {
            pos[i] = board.start;
            won.add(new ArrayList<Integer>());
        }
        List<Integer> s = new ArrayList<>();
        for (int i = 0; i < board.trees(); i++) s.add(i);
        Collections.shuffle(s, rnd);
        treeSymbol = new int[board.trees()];
        for (int i = 0; i < treeSymbol.length; i++) treeSymbol[i] = s.get(i);
        for (int i = 0; i < board.trees(); i++) deck.add(i);
        Collections.shuffle(deck, rnd);
        message = names[0] + " beginnt. Bitte würfeln.";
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
        String who = names[current];
        if (targets().isEmpty() && !(doublePeek && isDouble())) {
            message = who + " würfelt " + d1 + " und " + d2 + ", kann aber nicht ziehen.";
            nextPlayer();
            return;
        }
        message = who + " würfelt " + d1 + " und " + d2 + ". Wähle ein leuchtendes Feld"
                + (doublePeek && isDouble() ? " – oder nutze den Pasch." : ".");
    }

    /** Ziele mit Würfel 1, Würfel 2 oder der Summe. */
    public Set<Integer> targets() {
        Set<Integer> t = new HashSet<>();
        if (phase != MOVE) return t;
        int from = pos[current];
        t.addAll(board.reachable(from, d1));
        t.addAll(board.reachable(from, d2));
        t.addAll(board.reachable(from, d1 + d2));
        t.remove(from);
        return t;
    }

    public boolean moveTo(int field) {
        if (phase != MOVE || !targets().contains(field)) return false;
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
            message = m.toString();
            nextPlayer();
        }
        return true;
    }

    public boolean usePasch() {
        if (phase != MOVE || !doublePeek || !isDouble()) return false;
        phase = PEEK_ANY;
        message = names[current] + " nutzt den Pasch: Tippe auf einen beliebigen Baum.";
        return true;
    }

    public void cancelPasch() {
        if (phase == PEEK_ANY) {
            phase = MOVE;
            message = names[current] + ": Wähle ein leuchtendes Feld – oder nutze den Pasch.";
        }
    }

    /** Tippt auf einen Baum (für Pasch oder Raten im Schloss). */
    public boolean chooseTree(int tree) {
        if (tree < 0 || tree >= board.trees()) return false;
        if (phase == PEEK_ANY) {
            peekTree = tree;
            phase = PEEK;
            message = names[current] + " schaut heimlich unter einen Baum.";
            return true;
        }
        if (phase == GUESS) {
            revealTree = tree;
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
            peekTree = -1;
            message = "";
            nextPlayer();
        } else if (phase == REVEAL) {
            revealTree = -1;
            if (gameOver()) {
                phase = OVER;
                message = winnerText();
            } else {
                String extra = revealHit && wanted() >= 0
                        ? "Neue Suchkarte: " + SYMBOL_NAME[wanted()] + " " + SYMBOL[wanted()] + ". " : "";
                message = extra;
                nextPlayer();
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

    // ---- Speichern ----

    public JSONObject toJson() throws JSONException {
        JSONObject o = new JSONObject();
        o.put("names", new JSONArray(java.util.Arrays.asList(names)));
        o.put("goal", goal);
        o.put("knockOut", knockOut);
        o.put("doublePeek", doublePeek);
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
        return o;
    }

    public static Game fromJson(JSONObject o) throws JSONException {
        JSONArray n = o.getJSONArray("names");
        String[] names = new String[n.length()];
        for (int i = 0; i < names.length; i++) names[i] = n.getString(i);
        Game g = new Game(names, o.getInt("goal"), o.getBoolean("knockOut"), o.getBoolean("doublePeek"),
                System.nanoTime());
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
