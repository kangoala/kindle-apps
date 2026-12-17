package de.bb6.budenbummel.game;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;

/**
 * Die Spielregeln von Budenbummel. Kennt kein Android, damit es auch am PC getestet werden kann.
 */
public class Game {

    // ---- Phasen
    public static final int ROLL = 0;   // würfeln
    public static final int BUY = 1;    // freie Bude: kaufen oder nicht (nur wenn Kaufen freiwillig)
    public static final int CARD = 2;   // Überraschungskarte liegt offen
    public static final int CHOOSE = 3; // Feld auf dem Brett antippen
    public static final int DONE = 4;   // Zug fertig, „Weiter“ drücken
    public static final int OVER = 5;   // Spielende

    // ---- Überraschungskarten
    static final int C_COLOR = 0, C_GOTO = 1, C_MONEY = 2, C_PAY = 3, C_BIRTHDAY = 4, C_BENCH = 5,
            C_FREE = 6, C_ANYFREE = 7, C_STEP = 8;

    /** Kartentext, Art, Wert. */
    public static final String[] CARD_TEXT = {
            "Bummel-Karte: Geh zur Nussbude oder zum Pilzstand (Braun).",
            "Bummel-Karte: Geh zur Fischbude oder zum Muschelladen (Hellblau).",
            "Bummel-Karte: Geh zur Bonbonbude oder zum Krapfenstand (Rosa).",
            "Bummel-Karte: Geh zur Saftbar oder zur Eisdiele (Orange).",
            "Bummel-Karte: Geh zum Apfelstand oder zur Erdbeerhütte (Rot).",
            "Bummel-Karte: Geh zum Honigladen oder zur Zitronenbude (Gelb).",
            "Bummel-Karte: Geh zum Blumenstand oder zum Melonenstand (Grün).",
            "Bummel-Karte: Geh zur Ballonbude oder zum Zirkuszelt (Blau).",
            "Lauf zurück zum Start! Dort bekommst du 2 Taler.",
            "Ab ins Zirkuszelt!",
            "Mit der Bimmelbahn zur Fundkiste!",
            "Du findest 2 Taler im Gras.",
            "Oma schenkt dir 3 Taler.",
            "Du hilfst beim Aufräumen und bekommst 1 Taler.",
            "Du verkaufst deine alten Comics: 2 Taler für dich.",
            "Neue Sonnenbrille! Zahle 2 Taler in die Fundkiste.",
            "Eis gekleckert! Zahle 1 Taler in die Fundkiste.",
            "Du hast Geburtstag! Alle anderen schenken dir 1 Taler.",
            "Bauchweh vom vielen Naschen: Ab zur Brunnenbank!",
            "Freikarte! Damit darfst du die Brunnenbank sofort verlassen. Behalte die Karte, bis du sie brauchst.",
            "Geschenkte Bude: Such dir eine freie Bude aus – sie gehört dir! Gibt es keine mehr, bekommst du 2 Taler.",
            "Rückenwind! Geh 3 Felder vor.",
            "Hoppla, falscher Weg: Geh 2 Felder zurück.",
    };
    static final int[][] CARD_DEF = {
            {C_COLOR, 0}, {C_COLOR, 1}, {C_COLOR, 2}, {C_COLOR, 3}, {C_COLOR, 4}, {C_COLOR, 5}, {C_COLOR, 6}, {C_COLOR, 7},
            {C_GOTO, 0}, {C_GOTO, 26}, {C_GOTO, Board.CHEST_FIELD},
            {C_MONEY, 2}, {C_MONEY, 3}, {C_MONEY, 1}, {C_MONEY, 2},
            {C_PAY, 2}, {C_PAY, 1},
            {C_BIRTHDAY, 1}, {C_BENCH, 0}, {C_FREE, 0}, {C_ANYFREE, 0},
            {C_STEP, 3}, {C_STEP, -2},
    };
    static final int FREE_CARD = 19;
    public static final String[] TOKEN = {"🐰", "🐻", "🐱", "🐶", "🐸", "🐷"};

    // ---- Einstellungen
    public String[] names;
    public boolean[] computer;    // Platz wird vom Computer gespielt
    public int aiLevel;           // 0 = gemütlich, 1 = schlau
    public boolean buyMandatory;  // freie Bude muss gekauft werden (wenn das Geld reicht)
    public boolean countStalls;   // am Ende zählen Buden (Kaufpreis) mit
    public int roundLimit;        // 0 = bis jemand pleite ist

    // ---- Spielstand
    public int[] money, pos, freeCards;
    public boolean[] onBench;
    public int[] owner = new int[Board.SIZE];
    public int pot;
    public List<Integer> deck = new ArrayList<>();
    public int current, phase, die, turns;
    public int card = -1;        // offene Karte
    public int chooseMode;       // 0 = Bummel-Karte, 1 = geschenkte Bude
    public List<Integer> targets = new ArrayList<>();
    public int bankrupt = -1;
    public String message = "";
    public List<String> log = new ArrayList<>();
    /** Nur für Tests: nächste Würfelzahl fest vorgeben (0 = zufällig). */
    public int nextDie;

    private transient Random rnd = new Random();
    private final transient StringBuilder turnText = new StringBuilder();

    public static int startMoney(int players) {
        return Math.max(12, 24 - 2 * players);
    }

    public Game(String[] names, boolean[] computer, int aiLevel, boolean buyMandatory, boolean countStalls, int roundLimit, long seed) {
        this.names = names;
        this.computer = computer != null ? computer : new boolean[names.length];
        this.aiLevel = aiLevel;
        this.buyMandatory = buyMandatory;
        this.countStalls = countStalls;
        this.roundLimit = roundLimit;
        rnd = new Random(seed);
        int n = names.length;
        money = new int[n];
        pos = new int[n];
        freeCards = new int[n];
        onBench = new boolean[n];
        for (int i = 0; i < n; i++) money[i] = startMoney(n);
        for (int f = 0; f < Board.SIZE; f++) owner[f] = -1;
        for (int c = 0; c < CARD_DEF.length; c++) deck.add(c);
        Collections.shuffle(deck, rnd);
        phase = ROLL;
        message = names[0] + " fängt an. Jeder hat " + startMoney(n) + " Taler.";
    }

    private Game() {
    }

    public int players() {
        return names.length;
    }

    // ================================================================ Aktionen

    public boolean roll() {
        if (phase != ROLL) return false;
        turnText.setLength(0);
        int p = current;
        if (onBench[p]) {
            onBench[p] = false;
            if (freeCards[p] > 0) {
                freeCards[p]--;
                deck.add(FREE_CARD);
                say(names[p] + " nutzt die Freikarte und steht von der Brunnenbank auf.");
            } else {
                say(names[p] + " zahlt 1 Taler in die Fundkiste und steht von der Brunnenbank auf.");
                if (!pay(p, -1, 1)) return true;
            }
        }
        die = nextDie > 0 ? nextDie : 1 + rnd.nextInt(6);
        nextDie = 0;
        say(names[p] + " würfelt eine " + die + ".");
        forward(die);
        land();
        return true;
    }

    public boolean buy(boolean yes) {
        if (phase != BUY) return false;
        turnText.setLength(0);
        int f = pos[current];
        phase = DONE;
        if (yes) doBuy(current, f);
        else say(names[current] + " kauft " + the(f) + " nicht.");
        finishAction();
        return true;
    }

    /** Offene Überraschungskarte ausführen. */
    public boolean useCard() {
        if (phase != CARD) return false;
        turnText.setLength(0);
        int p = current;
        int c = card;
        card = -1;
        int type = CARD_DEF[c][0], v = CARD_DEF[c][1];
        if (type != C_FREE) deck.add(c);
        phase = DONE;
        switch (type) {
            case C_COLOR: {
                int[] s = Board.stallsOf(v);
                targets.clear();
                targets.add(s[0]);
                targets.add(s[1]);
                chooseMode = 0;
                phase = CHOOSE;
                say("Tippe auf eine der beiden leuchtenden Buden. Ist sie frei, bekommst du sie geschenkt!");
                break;
            }
            case C_GOTO:
                forward((v - pos[p] + Board.SIZE) % Board.SIZE);
                land();
                break;
            case C_MONEY:
                money[p] += v;
                say(names[p] + " bekommt " + taler(v) + ".");
                break;
            case C_PAY:
                say(names[p] + " zahlt " + taler(v) + " in die Fundkiste.");
                pay(p, -1, v);
                break;
            case C_BIRTHDAY:
                for (int o = 0; o < players(); o++) {
                    if (o == p || money[o] < v) continue;
                    money[o] -= v;
                    money[p] += v;
                }
                say("Alle gratulieren " + names[p] + ".");
                break;
            case C_BENCH:
                toBench(p);
                break;
            case C_FREE:
                freeCards[p]++;
                say(names[p] + " behält die Freikarte.");
                break;
            case C_ANYFREE:
                targets.clear();
                for (int f = 0; f < Board.SIZE; f++) if (Board.TYPE[f] == Board.STALL && owner[f] < 0) targets.add(f);
                if (targets.isEmpty()) {
                    money[p] += 2;
                    say("Es gibt keine freie Bude mehr. " + names[p] + " bekommt 2 Taler.");
                } else {
                    chooseMode = 1;
                    phase = CHOOSE;
                    say("Tippe auf eine leuchtende freie Bude.");
                }
                break;
            case C_STEP:
                if (v > 0) forward(v);
                else {
                    pos[p] = (pos[p] + v + Board.SIZE) % Board.SIZE;
                    say(names[p] + " geht " + (-v) + " Felder zurück auf " + the(pos[p]) + ".");
                }
                land();
                break;
        }
        finishAction();
        return true;
    }

    public boolean choose(int field) {
        if (phase != CHOOSE || !targets.contains(field)) return false;
        turnText.setLength(0);
        int p = current;
        targets.clear();
        phase = DONE;
        if (chooseMode == 1) {
            owner[field] = p;
            say(names[p] + " bekommt " + the(field) + " geschenkt.");
        } else {
            forward((field - pos[p] + Board.SIZE) % Board.SIZE);
            if (owner[field] < 0) {
                owner[field] = p;
                say(the(field) + " war frei – " + names[p] + " bekommt die Bude geschenkt!");
            } else if (owner[field] == p) {
                say(the(field) + " gehört " + names[p] + " schon.");
            } else {
                payRent(p, field);
            }
        }
        finishAction();
        return true;
    }

    /** Aktion per Name (für WLAN und Computer). */
    public boolean act(String a, int v) {
        switch (a) {
            case "roll":
                return roll();
            case "buy":
                return buy(v == 1);
            case "card":
                return useCard();
            case "choose":
                return choose(v);
            case "done":
                return done();
            default:
                return false;
        }
    }

    /** Zug beenden, der Nächste ist dran. */
    public boolean done() {
        if (phase != DONE) return false;
        turns++;
        current = (current + 1) % players();
        if (roundLimit > 0 && current == 0 && turns >= roundLimit * players()) {
            phase = OVER;
            message = roundLimit + " Runden sind gespielt. " + winnerText();
            addLog(message);
            return true;
        }
        phase = ROLL;
        message = names[current] + " ist dran."
                + (onBench[current] ? " Du sitzt auf der Brunnenbank: Beim Würfeln zahlst du 1 Taler"
                + (freeCards[current] > 0 ? " – oder nutzt deine Freikarte." : ".") : "");
        return true;
    }

    // ================================================================ intern

    private void forward(int steps) {
        int p = current;
        for (int i = 0; i < steps; i++) {
            pos[p] = (pos[p] + 1) % Board.SIZE;
            if (pos[p] == 0) {
                money[p] += 2;
                say(names[p] + " kommt am Start vorbei und bekommt 2 Taler.");
            }
        }
    }

    private void land() {
        int p = current;
        int f = pos[p];
        if (phase == OVER) return;
        phase = DONE;
        switch (Board.TYPE[f]) {
            case Board.STALL:
                if (owner[f] < 0) {
                    int price = Board.price(f);
                    if (money[p] < price) {
                        say(names[p] + " steht bei " + the(f) + ", hat aber nicht genug Geld zum Kaufen.");
                    } else if (buyMandatory) {
                        doBuy(p, f);
                    } else {
                        phase = BUY;
                        say(the(f) + " ist frei. Kaufen für " + taler(price) + "?");
                    }
                } else if (owner[f] == p) {
                    say(the(f) + " gehört " + names[p] + " selbst.");
                } else {
                    payRent(p, f);
                }
                break;
            case Board.SURPRISE:
                if (deck.isEmpty()) {
                    say("Keine Überraschung mehr im Stapel.");
                    break;
                }
                card = deck.remove(0);
                phase = CARD;
                say(names[p] + " zieht eine Überraschungskarte.");
                break;
            case Board.FEE:
                say("Eintritt! " + names[p] + " zahlt 2 Taler in die Fundkiste.");
                pay(p, -1, 2);
                break;
            case Board.CHEST:
                if (pot > 0) {
                    say(names[p] + " öffnet die Fundkiste und bekommt " + taler(pot) + "!");
                    money[p] += pot;
                    pot = 0;
                } else {
                    say("Die Fundkiste ist leider leer.");
                }
                break;
            case Board.BENCH:
                say(names[p] + " schaut nur am Brunnen vorbei.");
                break;
            case Board.GO_BENCH:
                toBench(p);
                break;
            default:
                break;
        }
    }

    private void toBench(int p) {
        pos[p] = Board.BENCH_FIELD;
        onBench[p] = true;
        say(names[p] + " muss sich auf die Brunnenbank setzen. Im nächsten Zug kostet das Aufstehen 1 Taler.");
    }

    private void doBuy(int p, int f) {
        int price = Board.price(f);
        money[p] -= price;
        owner[f] = p;
        say(names[p] + " kauft " + the(f) + " für " + taler(price) + ".");
        int[] s = Board.stallsOf(Board.GROUP[f]);
        if (owner[s[0]] == p && owner[s[1]] == p) say("Beide " + Board.GROUP_NAME[Board.GROUP[f]] + "-Buden gehören jetzt " + names[p] + ": doppelte Miete!");
    }

    private void payRent(int p, int f) {
        int o = owner[f];
        int[] s = Board.stallsOf(Board.GROUP[f]);
        boolean both = owner[s[0]] == o && owner[s[1]] == o;
        int rent = Board.price(f) * (both ? 2 : 1);
        say(the(f) + " gehört " + names[o] + ". " + names[p] + " zahlt " + taler(rent) + (both ? " (doppelt, beide Buden gehören " + names[o] + ")" : "") + ".");
        pay(p, o, rent);
    }

    /** Bezahlen. to: Spieler, -1 = Fundkiste. Reicht das Geld nicht, ist der Spieler pleite und das Spiel endet. */
    private boolean pay(int from, int to, int amount) {
        if (money[from] >= amount) {
            money[from] -= amount;
            if (to >= 0) money[to] += amount;
            else pot += amount;
            return true;
        }
        int rest = money[from];
        money[from] = 0;
        if (to >= 0) money[to] += rest;
        else pot += rest;
        bankrupt = from;
        phase = OVER;
        targets.clear();
        card = -1;
        say(names[from] + " kann nicht mehr bezahlen und ist pleite! Das Spiel ist aus.");
        say(winnerText());
        return false;
    }

    private void finishAction() {
        message = turnText.toString().trim();
    }

    private void say(String s) {
        if (turnText.length() > 0) turnText.append('\n');
        turnText.append(s);
        message = turnText.toString();
        addLog(s);
    }

    private void addLog(String s) {
        log.add(s);
        while (log.size() > 40) log.remove(0);
    }

    public static String taler(int n) {
        return n == 1 ? "1 Taler" : n + " Taler";
    }

    /** Budenname in Anführungszeichen, z. B. „Nussbude“. */
    public static String the(int f) {
        return "„" + Board.NAME[f] + "“";
    }

    // ================================================================ Wertung

    public int stallValue(int p) {
        int v = 0;
        for (int f = 0; f < Board.SIZE; f++) if (owner[f] == p) v += Board.price(f);
        return v;
    }

    public int stallCount(int p) {
        int v = 0;
        for (int f = 0; f < Board.SIZE; f++) if (owner[f] == p) v++;
        return v;
    }

    public int score(int p) {
        if (p == bankrupt) return -1;
        return money[p] + (countStalls ? stallValue(p) : 0);
    }

    public List<Integer> ranking() {
        List<Integer> r = new ArrayList<>();
        for (int p = 0; p < players(); p++) r.add(p);
        Collections.sort(r, new java.util.Comparator<Integer>() {
            @Override
            public int compare(Integer a, Integer b) {
                return score(b) - score(a);
            }
        });
        return r;
    }

    public String winnerText() {
        List<Integer> r = ranking();
        int best = score(r.get(0));
        List<String> w = new ArrayList<>();
        for (int p : r) if (score(p) == best) w.add(names[p]);
        String what = countStalls ? " (Geld + Buden)" : "";
        if (w.size() == 1) return w.get(0) + " gewinnt mit " + taler(best) + what + "!";
        StringBuilder s = new StringBuilder();
        for (int i = 0; i < w.size(); i++) {
            if (i > 0) s.append(i == w.size() - 1 ? " und " : ", ");
            s.append(w.get(i));
        }
        return s + " gewinnen gemeinsam mit je " + taler(best) + what + "!";
    }

    // ================================================================ Speichern / WLAN

    public JSONObject toJson() throws JSONException {
        JSONObject o = new JSONObject();
        o.put("names", new JSONArray(java.util.Arrays.asList(names)));
        JSONArray cp = new JSONArray();
        for (boolean x : computer) cp.put(x);
        o.put("comp", cp);
        o.put("ai", aiLevel);
        o.put("buyM", buyMandatory);
        o.put("countS", countStalls);
        o.put("rounds", roundLimit);
        o.put("money", ints(money));
        o.put("pos", ints(pos));
        o.put("free", ints(freeCards));
        JSONArray b = new JSONArray();
        for (boolean x : onBench) b.put(x);
        o.put("bench", b);
        o.put("owner", ints(owner));
        o.put("pot", pot);
        o.put("deck", new JSONArray(deck));
        o.put("cur", current);
        o.put("phase", phase);
        o.put("die", die);
        o.put("turns", turns);
        o.put("card", card);
        o.put("cmode", chooseMode);
        o.put("targets", new JSONArray(targets));
        o.put("bankrupt", bankrupt);
        o.put("msg", message);
        o.put("log", new JSONArray(log));
        return o;
    }

    public static Game fromJson(JSONObject o) throws JSONException {
        Game g = new Game();
        JSONArray n = o.getJSONArray("names");
        g.names = new String[n.length()];
        for (int i = 0; i < n.length(); i++) g.names[i] = n.getString(i);
        JSONArray cp = o.getJSONArray("comp");
        g.computer = new boolean[cp.length()];
        for (int i = 0; i < cp.length(); i++) g.computer[i] = cp.getBoolean(i);
        g.aiLevel = o.getInt("ai");
        g.buyMandatory = o.getBoolean("buyM");
        g.countStalls = o.getBoolean("countS");
        g.roundLimit = o.getInt("rounds");
        g.money = toInts(o.getJSONArray("money"));
        g.pos = toInts(o.getJSONArray("pos"));
        g.freeCards = toInts(o.getJSONArray("free"));
        JSONArray b = o.getJSONArray("bench");
        g.onBench = new boolean[b.length()];
        for (int i = 0; i < b.length(); i++) g.onBench[i] = b.getBoolean(i);
        g.owner = toInts(o.getJSONArray("owner"));
        g.pot = o.getInt("pot");
        for (int x : toInts(o.getJSONArray("deck"))) g.deck.add(x);
        g.current = o.getInt("cur");
        g.phase = o.getInt("phase");
        g.die = o.getInt("die");
        g.turns = o.getInt("turns");
        g.card = o.getInt("card");
        g.chooseMode = o.getInt("cmode");
        for (int x : toInts(o.getJSONArray("targets"))) g.targets.add(x);
        g.bankrupt = o.getInt("bankrupt");
        g.message = o.getString("msg");
        JSONArray l = o.getJSONArray("log");
        for (int i = 0; i < l.length(); i++) g.log.add(l.getString(i));
        g.rnd = new Random();
        return g;
    }

    private static JSONArray ints(int[] a) {
        JSONArray r = new JSONArray();
        for (int x : a) r.put(x);
        return r;
    }

    private static int[] toInts(JSONArray a) throws JSONException {
        int[] r = new int[a.length()];
        for (int i = 0; i < r.length; i++) r[i] = a.getInt(i);
        return r;
    }
}
