package de.bb6.grips.game;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;

/**
 * Spielregeln und Spielstand von „Grips & Glück“. Kennt kein Android,
 * damit es auch am PC (Test-Mitspieler) laufen kann.
 */
public class Game {

    public static final int ROLL = 0, MOVE = 1, CHOOSE_CAT = 2, QUESTION = 3, RESULT = 4, OVER = 5;

    public static final String[] CAT_NAME = {
            "Erde & Länder", "Geschichte", "Natur & Technik",
            "Kunst & Kultur", "Sport & Freizeit", "Aktuelles 2026"};
    public static final String[] CAT_ICON = {"🌍", "🏛", "🔬", "🎨", "⚽", "📰"};

    // Einstellungen
    public String[] names;
    /** 0 = Mensch, 1–3 = Computer (leicht, mittel, schwer). */
    public int[] bot;
    public int goal = 6;              // so viele Wissenssteine braucht man
    public boolean finale = true;     // danach noch die Finalfrage in der Mitte
    public boolean choice = true;     // true = 4 Antworten zur Auswahl, false = offen + selbst bewerten
    public boolean again = true;      // richtige Antwort = nochmal würfeln

    // Spielstand
    public int[] pos;
    public int[] stones;              // Bitmaske je Spieler
    public int current;
    public int phase = ROLL;
    public int die;
    public int turns;
    public int winner = -1;
    public String message = "";
    public long seed;

    // Frage
    public int qCat = -1;
    public boolean qStone, qFinal;
    public String qText = "";
    public String[] qOpts = new String[0];
    public int qRight = -1;           // Index der richtigen Antwort in qOpts (-1 = verdeckt)
    public String qAnswer = "";       // richtige Antwort als Text ("" = verdeckt)
    public int qChosen = -1;
    public boolean qRevealed;
    public int qResult = -1;          // -1 offen, 0 falsch, 1 richtig
    public int chooser = -1;          // wer die Kategorie aussucht

    // Fragenstapel (nur beim Gastgeber / am Tablet selbst)
    private int[][] deck;
    private int[] deckPos;
    private transient Questions bank;
    private transient Set<String> seen;

    public Game(String[] names, int goal, boolean finale, boolean choice, boolean again, long seed,
                Questions bank, Set<String> seen) {
        this(names, null, goal, finale, choice, again, seed, bank, seen);
    }

    public Game(String[] names, int[] bots, int goal, boolean finale, boolean choice, boolean again, long seed,
                Questions bank, Set<String> seen) {
        this.names = names;
        this.bot = bots != null && bots.length == names.length ? bots.clone() : new int[names.length];
        this.goal = goal;
        this.finale = finale;
        this.choice = choice;
        this.again = again;
        this.seed = seed;
        int n = names.length;
        pos = new int[n];
        stones = new int[n];
        for (int i = 0; i < n; i++) pos[i] = Board.CENTER_ID;
        attach(bank, seen);
        current = 0;
        message = names[0] + " beginnt. Bitte würfeln!";
    }

    private Game() {
    }

    /** Verbindet einen (z. B. geladenen) Spielstand mit der Fragensammlung. */
    public void attach(Questions bank, Set<String> seen) {
        this.bank = bank;
        this.seen = seen != null ? seen : new HashSet<String>();
        if (bank == null) return;
        boolean ok = deck != null && deck.length == Questions.CATS;
        for (int c = 0; ok && c < Questions.CATS; c++) {
            if (deck[c].length != bank.byCat[c].size()) ok = false;
        }
        if (!ok) {
            deck = new int[Questions.CATS][];
            deckPos = new int[Questions.CATS];
            for (int c = 0; c < Questions.CATS; c++) shuffleDeck(c);
        }
    }

    private Random rnd() {
        Random r = new Random(seed);
        seed = r.nextLong();
        return r;
    }

    /** Neu mischen: noch nie gestellte Fragen kommen zuerst dran. */
    private void shuffleDeck(int c) {
        List<Integer> fresh = new ArrayList<>(), old = new ArrayList<>();
        List<Questions.Q> l = bank.byCat[c];
        for (int i = 0; i < l.size(); i++) {
            if (seen.contains(l.get(i).key(c))) old.add(i);
            else fresh.add(i);
        }
        if (fresh.isEmpty()) {
            // alle schon einmal dran gewesen: Kategorie wieder freigeben
            for (Questions.Q q : l) seen.remove(q.key(c));
        }
        Random r = rnd();
        Collections.shuffle(fresh, r);
        Collections.shuffle(old, r);
        fresh.addAll(old);
        deck[c] = new int[fresh.size()];
        for (int i = 0; i < deck[c].length; i++) deck[c][i] = fresh.get(i);
        deckPos[c] = 0;
    }

    public boolean isBot(int p) {
        return p >= 0 && p < bot.length && bot[p] > 0;
    }

    public int players() {
        return names.length;
    }

    public int stoneCount(int p) {
        return Integer.bitCount(stones[p]);
    }

    public boolean hasStone(int p, int c) {
        return (stones[p] & (1 << c)) != 0;
    }

    public boolean readyForFinal(int p) {
        return stoneCount(p) >= goal;
    }

    // ------------------------------------------------------------ Züge

    public boolean roll() {
        if (phase != ROLL) return false;
        die = 1 + rnd().nextInt(6);
        phase = MOVE;
        message = names[current] + " hat eine " + die + " gewürfelt. Tippe auf ein leuchtendes Feld.";
        return true;
    }

    /** Alle Felder, die man mit genau „die“ Schritten erreicht (ohne ein Feld doppelt zu betreten). */
    public Set<Integer> targets() {
        Set<Integer> out = new HashSet<>();
        if (phase != MOVE) return out;
        boolean[] used = new boolean[Board.SIZE];
        used[pos[current]] = true;
        walk(pos[current], die, used, out);
        return out;
    }

    private void walk(int f, int left, boolean[] used, Set<Integer> out) {
        if (left == 0) {
            out.add(f);
            return;
        }
        for (int n : Board.adj[f]) {
            if (used[n]) continue;
            used[n] = true;
            walk(n, left - 1, used, out);
            used[n] = false;
        }
    }

    public boolean moveTo(int f) {
        if (phase != MOVE || !targets().contains(f)) return false;
        pos[current] = f;
        String who = names[current];
        switch (Board.type[f]) {
            case Board.AGAIN:
                phase = ROLL;
                message = "Glücksfeld! " + who + " darf gleich noch einmal würfeln.";
                break;
            case Board.CENTER:
                if (finale && readyForFinal(current)) {
                    phase = CHOOSE_CAT;
                    qFinal = true;
                    chooser = players() > 1 ? (current + 1) % players() : current;
                    message = who + " ist bereit für die Finalfrage! " + names[chooser]
                            + " sucht den Themenbereich aus.";
                } else {
                    phase = CHOOSE_CAT;
                    qFinal = false;
                    chooser = current;
                    message = who + " ist in der Mitte und darf sich den Themenbereich aussuchen.";
                }
                break;
            case Board.STONE:
                ask(Board.cat[f], !hasStone(current, Board.cat[f]), false);
                break;
            default:
                ask(Board.cat[f], false, false);
        }
        return true;
    }

    public boolean chooseCat(int c) {
        if (phase != CHOOSE_CAT || c < 0 || c >= Questions.CATS) return false;
        ask(c, false, qFinal);
        return true;
    }

    private void ask(int c, boolean stone, boolean fin) {
        qCat = c;
        qStone = stone;
        qFinal = fin;
        qChosen = -1;
        qRevealed = false;
        qResult = -1;
        chooser = -1;
        phase = QUESTION;
        if (bank == null) return; // nur Anzeige (WLAN-Mitspieler)
        if (deckPos[c] >= deck[c].length) shuffleDeck(c);
        Questions.Q q = bank.byCat[c].get(deck[c][deckPos[c]++]);
        seen.add(q.key(c));
        qText = q.text;
        qAnswer = q.right;
        List<String> opts = new ArrayList<>();
        opts.add(q.right);
        Collections.addAll(opts, q.wrong);
        Collections.shuffle(opts, rnd());
        qOpts = opts.toArray(new String[0]);
        qRight = opts.indexOf(q.right);
        String who = names[current];
        message = fin ? "Finalfrage für " + who + "!"
                : stone ? who + " spielt um den Wissensstein „" + CAT_NAME[c] + "“."
                : "Frage für " + who + ": " + CAT_NAME[c] + ".";
    }

    /** Antwort antippen (Auswahl-Modus). */
    public boolean answer(int i) {
        if (phase != QUESTION || !choice || i < 0 || i >= qOpts.length) return false;
        qChosen = i;
        finish(i == qRight);
        return true;
    }

    /** Lösung aufdecken (offener Modus). */
    public boolean reveal() {
        if (phase != QUESTION || choice || qRevealed) return false;
        qRevealed = true;
        return true;
    }

    /** Selbst bewerten (offener Modus). */
    public boolean judge(boolean right) {
        if (phase != QUESTION || choice || !qRevealed) return false;
        finish(right);
        return true;
    }

    private void finish(boolean right) {
        qResult = right ? 1 : 0;
        phase = RESULT;
        String who = names[current];
        if (!right) {
            message = "Leider falsch. Richtig ist: " + qAnswer;
            return;
        }
        if (qFinal) {
            winner = current;
            message = "Richtig! " + who + " hat die Finalfrage gelöst und gewinnt!";
            return;
        }
        if (qStone) {
            stones[current] |= 1 << qCat;
            message = "Richtig! " + who + " bekommt den Wissensstein „" + CAT_NAME[qCat] + "“.";
            if (!finale && readyForFinal(current)) {
                winner = current;
                message += " Damit hat " + who + " genug Steine und gewinnt!";
            } else if (finale && readyForFinal(current)) {
                message += " Jetzt ab in die Mitte zur Finalfrage!";
            }
            return;
        }
        message = "Richtig!" + (again ? " " + who + " darf noch einmal würfeln." : "");
    }

    /** Nach dem Ergebnis weiter. */
    public boolean done() {
        if (phase != RESULT) return false;
        boolean right = qResult == 1;
        qCat = -1;
        qText = "";
        qOpts = new String[0];
        qAnswer = "";
        qRight = -1;
        qChosen = -1;
        qResult = -1;
        qRevealed = false;
        qStone = false;
        qFinal = false;
        turns++;
        if (winner >= 0) {
            phase = OVER;
            message = names[winner] + " gewinnt das Spiel!";
            return true;
        }
        if (!(right && again)) current = (current + 1) % players();
        phase = ROLL;
        message = names[current] + " ist dran. Bitte würfeln!";
        return true;
    }

    // ------------------------------------------------------------ Speichern

    public JSONObject toJson() throws JSONException {
        return toJson(true, -1);
    }

    /**
     * Ansicht für ein Tablet im WLAN-Spiel: ohne Fragenstapel; das Tablet, an dem gerade
     * geantwortet wird, bekommt die Lösung erst nach dem Antworten bzw. Aufdecken.
     */
    public JSONObject toJsonFor(boolean viewerAnswers) throws JSONException {
        return toJson(false, viewerAnswers ? current : -1);
    }

    private JSONObject toJson(boolean full, int viewer) throws JSONException {
        JSONObject o = new JSONObject();
        o.put("names", new JSONArray(java.util.Arrays.asList(names)));
        o.put("bot", arr(bot));
        o.put("goal", goal);
        o.put("finale", finale);
        o.put("choice", choice);
        o.put("again", again);
        o.put("pos", arr(pos));
        o.put("stones", arr(stones));
        o.put("current", current);
        o.put("phase", phase);
        o.put("die", die);
        o.put("turns", turns);
        o.put("winner", winner);
        o.put("message", message);
        o.put("seed", full ? seed : 0);
        o.put("qCat", qCat);
        o.put("qStone", qStone);
        o.put("qFinal", qFinal);
        o.put("qText", qText);
        o.put("qOpts", new JSONArray(java.util.Arrays.asList(qOpts)));
        boolean hide = !full && phase == QUESTION && (choice || viewer == current) && !qRevealed;
        o.put("qRight", hide ? -1 : qRight);
        o.put("qAnswer", hide ? "" : qAnswer);
        o.put("qChosen", qChosen);
        o.put("qRevealed", qRevealed);
        o.put("qResult", qResult);
        o.put("chooser", chooser);
        if (full && deck != null) {
            JSONArray d = new JSONArray();
            for (int[] c : deck) d.put(arr(c));
            o.put("deck", d);
            o.put("deckPos", arr(deckPos));
        }
        return o;
    }

    public static Game fromJson(JSONObject o) throws JSONException {
        Game g = new Game();
        JSONArray n = o.getJSONArray("names");
        g.names = new String[n.length()];
        for (int i = 0; i < g.names.length; i++) g.names[i] = n.getString(i);
        g.bot = o.has("bot") ? ints(o.getJSONArray("bot")) : new int[g.names.length];
        g.goal = o.getInt("goal");
        g.finale = o.getBoolean("finale");
        g.choice = o.getBoolean("choice");
        g.again = o.getBoolean("again");
        g.pos = ints(o.getJSONArray("pos"));
        g.stones = ints(o.getJSONArray("stones"));
        g.current = o.getInt("current");
        g.phase = o.getInt("phase");
        g.die = o.getInt("die");
        g.turns = o.getInt("turns");
        g.winner = o.getInt("winner");
        g.message = o.getString("message");
        g.seed = o.getLong("seed");
        g.qCat = o.getInt("qCat");
        g.qStone = o.getBoolean("qStone");
        g.qFinal = o.getBoolean("qFinal");
        g.qText = o.getString("qText");
        JSONArray q = o.getJSONArray("qOpts");
        g.qOpts = new String[q.length()];
        for (int i = 0; i < g.qOpts.length; i++) g.qOpts[i] = q.getString(i);
        g.qRight = o.getInt("qRight");
        g.qAnswer = o.getString("qAnswer");
        g.qChosen = o.getInt("qChosen");
        g.qRevealed = o.getBoolean("qRevealed");
        g.qResult = o.getInt("qResult");
        g.chooser = o.getInt("chooser");
        if (o.has("deck")) {
            JSONArray d = o.getJSONArray("deck");
            g.deck = new int[d.length()][];
            for (int i = 0; i < d.length(); i++) g.deck[i] = ints(d.getJSONArray(i));
            g.deckPos = ints(o.getJSONArray("deckPos"));
        }
        return g;
    }

    private static JSONArray arr(int[] a) {
        JSONArray r = new JSONArray();
        for (int v : a) r.put(v);
        return r;
    }

    private static int[] ints(JSONArray a) throws JSONException {
        int[] r = new int[a.length()];
        for (int i = 0; i < r.length; i++) r[i] = a.getInt(i);
        return r;
    }

    // ------------------------------------------------------------ Texte

    public String winnerText() {
        return winner >= 0 ? names[winner] + " gewinnt!" : "Spielende";
    }
}
