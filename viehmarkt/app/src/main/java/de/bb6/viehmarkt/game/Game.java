package de.bb6.viehmarkt.game;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;

/**
 * Die Spielregeln von „Viehmarkt“ – ohne Android, damit sie auch am PC getestet werden können.
 * <p>
 * Kurz: Tierkarten werden versteigert. Wer dran ist, kann stattdessen einen Mitspieler zum
 * Tierhandel herausfordern (beide bieten verdeckt Geld, das höhere Gebot gewinnt die Tiere,
 * die Gebote werden getauscht). Wer vier gleiche Tiere hat, hat einen Viererpack.
 * Am Ende: Summe der Viererpack-Werte mal Anzahl der Viererpacks.
 */
public class Game {

    // ------------------------------------------------------------------ Karten

    public static final String[] NAME = {"Küken", "Hase", "Katze", "Hund", "Schaf", "Ziege", "Schwein", "Kuh", "Pferd", "Kamel"};
    public static final String[] PLURAL = {"Küken", "Hasen", "Katzen", "Hunde", "Schafe", "Ziegen", "Schweine", "Kühe", "Pferde", "Kamele"};
    public static final String[] EMOJI = {"🐤", "🐇", "🐈", "🐕", "🐑", "🐐", "🐖", "🐄", "🐎", "🐫"};
    public static final int[] VALUE = {20, 60, 120, 180, 260, 340, 450, 600, 800, 1000};
    /** Das Glücksschwein bringt allen Spielern Geld, wenn es aufgedeckt wird. */
    public static final int PIG = 6;
    public static final int[] BONUS = {50, 100, 150, 250};
    public static final int[] DENOM = {0, 10, 20, 50, 100, 200, 500};
    public static final int[] START_MONEY = {0, 0, 10, 10, 20, 20, 50};

    /** Welche Tierarten bei kurzem / mittlerem / langem Spiel mitspielen. */
    public static final int[][] TYPES = {
            {1, 3, 6, 7, 9},
            {0, 1, 3, 4, 6, 7, 9},
            {0, 1, 2, 3, 4, 5, 6, 7, 8, 9},
    };
    public static final String[] LENGTH_NAME = {"kurz (5 Tierarten)", "mittel (7 Tierarten)", "lang (alle 10 Tierarten)"};

    // ------------------------------------------------------------------ Phasen

    public static final int CHOOSE = 0;   // Wer dran ist: versteigern oder handeln?
    public static final int AUCTION = 1;  // Alle anderen bieten offen, der Versteigerer schlägt zu
    public static final int DECIDE = 2;   // Versteigerer: verkaufen oder selbst kaufen
    public static final int PAY = 3;      // Zahler wählt seine Geldkarten
    public static final int OFFER = 4;    // Herausforderer legt verdeckt Geld hin
    public static final int RESPOND = 5;  // Herausgeforderter: annehmen oder dagegenbieten
    public static final int OVER = 6;

    // ------------------------------------------------------------------ Zustand

    public String[] names;
    public boolean[] cpu;
    /** Stärke der Computer-Spieler: 1 = gemütlich, 2 = schlau (0 = Mensch). */
    public int[] level;
    public int n;
    public int length;
    public boolean openMoney;
    public int[] types;
    public List<Integer>[] money;
    public int[][] animals;
    public List<Integer> deck = new ArrayList<>();
    public int current;
    public int phase = CHOOSE;
    public int pigs;
    public int turns;
    public long seed;

    // Versteigerung
    public int card = -1, highBid, highBidder = -1;
    public long bidSerial; // zählt jedes Gebot (für Computer-Zeitsteuerung)
    /** Zuschlag-Countdown 3-2-1: läuft gerade? Nummer des Countdowns (damit ein alter Countdown nicht zuschlägt). */
    public boolean cdActive;
    public int cdId;
    public static final int COUNTDOWN_MS = 3000;
    // Bezahlen
    public int payer = -1, payee = -1, amount, buyer = -1;
    // Handel
    public int tradeOpp = -1, tradeType = -1, tradeCount, tieRound;
    public List<Integer> offerA = new ArrayList<>(), offerB = new ArrayList<>();

    public String message = "";
    public List<String> log = new ArrayList<>();
    public String[] note; // private Nachricht je Spieler (z. B. Ergebnis eines Handels)

    private transient Random rnd;

    private Game() {
    }

    @SuppressWarnings("unchecked")
    public Game(String[] names, boolean[] cpu, int length, boolean openMoney, long seed) {
        this.names = names;
        this.n = names.length;
        this.cpu = cpu != null ? cpu : new boolean[n];
        this.level = new int[n];
        for (int p = 0; p < n; p++) level[p] = this.cpu[p] ? 2 : 0;
        this.length = length;
        this.openMoney = openMoney;
        this.seed = seed;
        this.types = TYPES[length];
        money = new List[n];
        animals = new int[n][10];
        note = new String[n];
        for (int p = 0; p < n; p++) {
            money[p] = new ArrayList<>();
            for (int v : START_MONEY) money[p].add(v);
            note[p] = "";
        }
        for (int t : types) for (int k = 0; k < 4; k++) deck.add(t);
        Random r = new Random(seed);
        Collections.shuffle(deck, r);
        current = r.nextInt(n);
        message = names[current] + " fängt an.";
        addLog("Neues Spiel – " + names[current] + " fängt an.");
    }

    private Random rnd() {
        if (rnd == null) rnd = new Random(seed * 31 + turns);
        return rnd;
    }

    // ------------------------------------------------------------------ Abfragen

    public int total(int p) {
        int s = 0;
        for (int v : money[p]) s += Math.max(0, v);
        return s;
    }

    public static int sum(List<Integer> l) {
        int s = 0;
        for (int v : l) s += Math.max(0, v);
        return s;
    }

    public boolean canTrade(int p, int opp, int type) {
        if (p == opp || p < 0 || opp < 0 || type < 0) return false;
        int a = animals[p][type], b = animals[opp][type];
        return a >= 1 && a <= 3 && b >= 1 && b <= 3;
    }

    public boolean canTradeAny(int p) {
        for (int o = 0; o < n; o++) for (int t : types) if (canTrade(p, o, t)) return true;
        return false;
    }

    public static int tradeCountFor(int a, int b) {
        return a == 2 && b == 2 ? 2 : 1;
    }

    public int quartets(int p) {
        int q = 0;
        for (int t : types) if (animals[p][t] == 4) q++;
        return q;
    }

    public int score(int p) {
        int s = 0;
        for (int t : types) if (animals[p][t] == 4) s += VALUE[t];
        return s * quartets(p);
    }

    public boolean allComplete() {
        if (!deck.isEmpty()) return false;
        for (int t : types) {
            boolean done = false;
            for (int p = 0; p < n; p++) if (animals[p][t] == 4) done = true;
            if (!done) return false;
        }
        return true;
    }

    /** Wer gerade etwas Geheimes tun muss (Geld auswählen), sonst -1. */
    public int privateActor() {
        switch (phase) {
            case PAY:
                return payer;
            case OFFER:
                return current;
            case RESPOND:
                return tradeOpp;
            default:
                return -1;
        }
    }

    /** Wer gerade am Zug ist bzw. etwas tun muss (bei der Versteigerung: der Versteigerer). */
    public int actor() {
        switch (phase) {
            case PAY:
                return payer;
            case RESPOND:
                return tradeOpp;
            default:
                return current;
        }
    }

    public List<Integer> ranking() {
        List<Integer> r = new ArrayList<>();
        for (int p = 0; p < n; p++) r.add(p);
        Collections.sort(r, (a, b) -> {
            int c = Integer.compare(score(b), score(a));
            return c != 0 ? c : Integer.compare(total(b), total(a));
        });
        return r;
    }

    /** Setzt die Stärke der Computer-Spieler (1 = gemütlich, 2 = schlau). */
    public void setLevels(int[] lv) {
        for (int p = 0; p < n && p < lv.length; p++) level[p] = cpu[p] ? Math.max(1, Math.min(2, lv[p])) : 0;
    }

    public static String levelName(int l) {
        return l == 1 ? "gemütlich" : "schlau";
    }

    /** Name im Akkusativ Einzahl (der Hase → den Hasen). */
    public static String acc(int type) {
        return type == 1 ? "Hasen" : NAME[type];
    }

    public static String animalWord(int type, int count) {
        return count == 1 ? NAME[type] : PLURAL[type];
    }

    public static String article(int type) {
        // Immer im Akkusativ benutzt: ein Küken/Schaf/…, eine Katze/Ziege/Kuh, einen Hasen/Hund
        switch (type) {
            case 1:
            case 3:
                return "einen";
            case 2:
            case 5:
            case 7:
                return "eine";
            default:
                return "ein";
        }
    }

    // ------------------------------------------------------------------ Aktionen

    /**
     * Führt eine Aktion von Spieler p aus.
     *
     * @return null, wenn es geklappt hat, sonst eine Fehlermeldung für den Spieler.
     */
    public String act(int p, String a, int v, String cards) {
        if (phase == OVER) return "Das Spiel ist schon zu Ende.";
        if (p < 0 || p >= n) return "Unbekannter Spieler.";
        switch (a) {
            case "auction":
                return auction(p);
            case "bid":
                return bid(p, v);
            case "countdown":
                return countdown(p);
            case "hammer":
                return hammer(p, v);
            case "sell":
                return decide(p, false);
            case "buy":
                return decide(p, true);
            case "pay":
                return pay(p, parse(cards));
            case "challenge":
                return challenge(p, v / 100, v % 100);
            case "offer":
                return offer(p, parse(cards));
            case "cancel":
                return cancelTrade(p);
            case "accept":
                return accept(p);
            case "counter":
                return counter(p, parse(cards));
            default:
                return "Unbekannte Aktion.";
        }
    }

    private String auction(int p) {
        if (phase != CHOOSE || p != current) return "Du bist gerade nicht dran.";
        if (deck.isEmpty()) return "Es gibt keine Tierkarten mehr zum Versteigern.";
        card = deck.remove(deck.size() - 1);
        cdActive = false;
        highBid = 0;
        highBidder = -1;
        bidSerial++;
        String txt = names[p] + " versteigert " + article(card) + " " + acc(card) + " (Wert " + VALUE[card] + ").";
        if (card == PIG) {
            int b = BONUS[Math.min(pigs, BONUS.length - 1)];
            pigs++;
            for (int q = 0; q < n; q++) addMoney(q, b);
            txt += " Glücksschwein! Alle bekommen " + b + " Taler.";
        }
        phase = AUCTION;
        message = txt;
        addLog(txt);
        return null;
    }

    private String bid(int p, int amount) {
        if (phase != AUCTION) return "Gerade wird nichts versteigert.";
        if (p == current) return "Der Versteigerer bietet nicht mit.";
        if (amount <= highBid) return "Das Gebot muss höher sein als " + highBid + ".";
        if (amount % 10 != 0) return "Bitte in 10er-Schritten bieten.";
        if (amount > total(p)) return "So viel Geld hast du nicht.";
        if (p == highBidder) return "Du hast schon das höchste Gebot.";
        highBid = amount;
        highBidder = p;
        bidSerial++;
        message = names[p] + " bietet " + amount + " Taler für " + article(card) + " " + acc(card) + ".";
        if (cdActive) {
            cdActive = false;
            message += " Der Countdown ist abgebrochen – " + names[current] + " muss ihn neu starten.";
        }
        return null;
    }

    private String countdown(int p) {
        if (phase != AUCTION || p != current) return "Nur der Versteigerer kann den Zuschlag starten.";
        if (cdActive) return "Der Countdown läuft schon.";
        cdActive = true;
        cdId++;
        message = names[p] + " startet den Zuschlag: 3 … 2 … 1 … – wer noch bieten will, muss sich beeilen!";
        return null;
    }

    /** Wird nach Ablauf des Countdowns automatisch ausgelöst (v = Nummer des Countdowns). */
    private String hammer(int p, int id) {
        if (phase != AUCTION || p != current) return "Nur der Versteigerer kann zuschlagen.";
        if (!cdActive || id != cdId) return "Der Countdown wurde durch ein neues Gebot abgebrochen.";
        cdActive = false;
        if (highBidder < 0) {
            animals[p][card]++;
            String txt = "Niemand hat geboten – " + names[p] + " bekommt " + article(card) + " " + acc(card) + " umsonst.";
            addLog(txt);
            card = -1;
            endTurn(txt);
            return null;
        }
        phase = DECIDE;
        message = "Zum Dritten! " + names[highBidder] + " bietet " + highBid + " Taler. " + names[p]
                + " kann verkaufen oder das Tier für " + highBid + " Taler selbst kaufen.";
        return null;
    }

    private String decide(int p, boolean buy) {
        if (phase != DECIDE || p != current) return "Das entscheidet der Versteigerer.";
        if (buy) {
            if (total(p) < highBid) return "Dafür reicht dein Geld nicht.";
            payer = p;
            payee = highBidder;
            buyer = p;
            message = names[p] + " kauft " + article(card) + " " + acc(card) + " selbst und zahlt " + highBid + " Taler an " + names[highBidder] + ".";
        } else {
            payer = highBidder;
            payee = p;
            buyer = highBidder;
            message = names[highBidder] + " kauft " + article(card) + " " + acc(card) + " für " + highBid + " Taler.";
        }
        amount = highBid;
        phase = PAY;
        return null;
    }

    private String pay(int p, List<Integer> cards) {
        if (phase != PAY || p != payer) return "Du musst gerade nichts bezahlen.";
        if (cards == null) return "Ungültige Auswahl.";
        if (sum(cards) < amount) return "Das sind erst " + sum(cards) + " Taler – es müssen mindestens " + amount + " sein.";
        if (!removeAll(p, cards)) return "Diese Geldkarten hast du nicht.";
        money[payee].addAll(cards);
        Collections.sort(money[payee]);
        animals[buyer][card]++;
        int paid = sum(cards);
        String txt = names[buyer] + " kauft " + article(card) + " " + acc(card) + " für " + amount + " Taler"
                + (payer == current ? " (selbst gekauft)." : ".");
        addLog(txt);
        note[payer] = "Du hast " + cards.size() + " Geldkarte" + (cards.size() == 1 ? "" : "n") + " (" + paid + " Taler) an " + names[payee] + " gegeben.";
        note[payee] = "Du hast von " + names[payer] + " " + cards.size() + " Geldkarte" + (cards.size() == 1 ? "" : "n") + " mit " + paid + " Taler bekommen.";
        card = -1;
        payer = payee = buyer = -1;
        endTurn(txt);
        return null;
    }

    private String challenge(int p, int opp, int type) {
        if (phase != CHOOSE || p != current) return "Du bist gerade nicht dran.";
        if (opp < 0 || opp >= n || type < 0 || type >= 10 || !canTrade(p, opp, type))
            return "Handeln geht nur, wenn ihr beide dieses Tier habt (und noch keinen Viererpack).";
        tradeOpp = opp;
        tradeType = type;
        tradeCount = tradeCountFor(animals[p][type], animals[opp][type]);
        tieRound = 0;
        offerA.clear();
        offerB.clear();
        phase = OFFER;
        message = names[p] + " fordert " + names[opp] + " zum Handel um " + tradeCount + " " + animalWord(type, tradeCount)
                + " heraus und legt verdeckt Geld hin.";
        return null;
    }

    private String cancelTrade(int p) {
        if (phase != OFFER || p != current || tieRound > 0) return "Das geht jetzt nicht mehr.";
        tradeOpp = tradeType = -1;
        phase = CHOOSE;
        message = names[p] + " überlegt es sich anders.";
        return null;
    }

    private String offer(int p, List<Integer> cards) {
        if (phase != OFFER || p != current) return "Du bist gerade nicht dran.";
        if (cards == null) return "Ungültige Auswahl.";
        if (cards.isEmpty() && !money[p].isEmpty()) return "Lege mindestens eine Geldkarte hin (auch eine 0 geht).";
        if (!removeAll(p, cards)) return "Diese Geldkarten hast du nicht.";
        offerA = cards;
        phase = RESPOND;
        message = names[p] + " bietet " + names[tradeOpp] + " " + cards.size() + " Geldkarte" + (cards.size() == 1 ? "" : "n")
                + " für " + tradeCount + " " + animalWord(tradeType, tradeCount) + ". " + names[tradeOpp]
                + " nimmt an oder bietet verdeckt dagegen.";
        return null;
    }

    private String accept(int p) {
        if (phase != RESPOND || p != tradeOpp) return "Das entscheidet " + (tradeOpp >= 0 ? names[tradeOpp] : "jemand anders") + ".";
        int a = current, b = tradeOpp;
        money[b].addAll(offerA);
        Collections.sort(money[b]);
        moveAnimals(b, a);
        String txt = names[b] + " nimmt das Angebot an: " + names[a] + " bekommt " + tradeCount + " "
                + animalWord(tradeType, tradeCount) + " für " + offerA.size() + " Geldkarte" + (offerA.size() == 1 ? "" : "n") + ".";
        note[a] = "Du hast " + sum(offerA) + " Taler bezahlt.";
        note[b] = "Du hast " + sum(offerA) + " Taler bekommen.";
        addLog(txt);
        finishTrade(txt);
        return null;
    }

    private String counter(int p, List<Integer> cards) {
        if (phase != RESPOND || p != tradeOpp) return "Das entscheidet " + (tradeOpp >= 0 ? names[tradeOpp] : "jemand anders") + ".";
        if (cards == null) return "Ungültige Auswahl.";
        if (cards.isEmpty() && !money[p].isEmpty()) return "Lege mindestens eine Geldkarte hin (auch eine 0 geht).";
        if (!removeAll(p, cards)) return "Diese Geldkarten hast du nicht.";
        offerB = cards;
        int a = current, b = tradeOpp;
        int sa = sum(offerA), sb = sum(offerB);
        String txt;
        if (sa == sb && tieRound == 0) {
            // Gleichstand: alles zurück, noch einmal bieten
            giveBack();
            tieRound = 1;
            phase = OFFER;
            txt = "Gleichstand! " + names[a] + " und " + names[b] + " bekommen ihr Geld zurück und bieten noch einmal.";
            message = txt;
            addLog(txt);
            note[a] = note[b] = "Beide hatten " + sa + " Taler geboten.";
            return null;
        }
        if (sa == sb) {
            // Zweiter Gleichstand: Herausforderer bekommt die Tiere, jeder behält sein Geld
            giveBack();
            moveAnimals(b, a);
            txt = "Wieder Gleichstand! " + names[a] + " hat herausgefordert und bekommt " + tradeCount + " "
                    + animalWord(tradeType, tradeCount) + ". Beide behalten ihr Geld.";
            note[a] = note[b] = "Beide hatten wieder " + sa + " Taler geboten.";
        } else {
            boolean aWins = sa > sb;
            // Gebote werden getauscht
            money[a].addAll(offerB);
            money[b].addAll(offerA);
            Collections.sort(money[a]);
            Collections.sort(money[b]);
            if (aWins) moveAnimals(b, a);
            else moveAnimals(a, b);
            int w = aWins ? a : b;
            txt = names[w] + " gewinnt den Handel und bekommt " + tradeCount + " " + animalWord(tradeType, tradeCount)
                    + ". Die Gebote werden getauscht (" + offerA.size() + " gegen " + offerB.size() + " Karten).";
            note[a] = "Du hast " + sa + " Taler gegeben und " + sb + " Taler bekommen.";
            note[b] = "Du hast " + sb + " Taler gegeben und " + sa + " Taler bekommen.";
        }
        addLog(txt);
        finishTrade(txt);
        return null;
    }

    private void giveBack() {
        money[current].addAll(offerA);
        money[tradeOpp].addAll(offerB);
        Collections.sort(money[current]);
        Collections.sort(money[tradeOpp]);
        offerA = new ArrayList<>();
        offerB = new ArrayList<>();
    }

    private void moveAnimals(int from, int to) {
        animals[from][tradeType] -= tradeCount;
        animals[to][tradeType] += tradeCount;
    }

    private void finishTrade(String txt) {
        offerA = new ArrayList<>();
        offerB = new ArrayList<>();
        tradeOpp = tradeType = -1;
        tradeCount = 0;
        tieRound = 0;
        endTurn(txt);
    }

    private void endTurn(String txt) {
        turns++;
        rnd = null;
        if (allComplete()) {
            phase = OVER;
            List<Integer> r = ranking();
            message = txt + " Alle Viererpacks sind komplett – " + names[r.get(0)] + " gewinnt mit " + score(r.get(0)) + " Punkten!";
            addLog("Spielende – " + names[r.get(0)] + " gewinnt.");
            return;
        }
        for (int k = 0; k < n; k++) {
            current = (current + 1) % n;
            if (!deck.isEmpty() || canTradeAny(current)) break;
        }
        phase = CHOOSE;
        message = txt + " Jetzt ist " + names[current] + " dran.";
    }

    private void addMoney(int p, int amount) {
        int rest = amount;
        for (int i = DENOM.length - 1; i > 0 && rest > 0; i--) {
            while (rest >= DENOM[i]) {
                money[p].add(DENOM[i]);
                rest -= DENOM[i];
            }
        }
        Collections.sort(money[p]);
    }

    private boolean removeAll(int p, List<Integer> cards) {
        List<Integer> copy = new ArrayList<>(money[p]);
        for (Integer c : cards) {
            if (!copy.remove(c)) return false;
        }
        money[p] = copy;
        return true;
    }

    private void addLog(String s) {
        log.add(s);
        while (log.size() > 40) log.remove(0);
    }

    public static List<Integer> parse(String cards) {
        List<Integer> l = new ArrayList<>();
        if (cards == null) return l;
        for (String s : cards.split(",")) {
            s = s.trim();
            if (s.isEmpty()) continue;
            try {
                int v = Integer.parseInt(s);
                if (v < 0) return null;
                l.add(v);
            } catch (NumberFormatException e) {
                return null;
            }
        }
        return l;
    }

    public static String join(List<Integer> l) {
        StringBuilder b = new StringBuilder();
        for (int v : l) {
            if (b.length() > 0) b.append(',');
            b.append(v);
        }
        return b.toString();
    }

    // ------------------------------------------------------------------ Speichern / Übertragen

    public JSONObject toJson() throws JSONException {
        return toJsonFor(null);
    }

    /**
     * vis = null: alles; sonst sieht man nur das Geld der Spieler mit vis[p] = true
     * (das sind die Menschen am jeweiligen Tablet). Am Spielende ist alles offen.
     */
    public JSONObject toJsonFor(boolean[] vis) throws JSONException {
        boolean all = vis == null || openMoney || phase == OVER;
        JSONObject o = new JSONObject();
        o.put("names", new JSONArray(java.util.Arrays.asList(names)));
        JSONArray c = new JSONArray();
        for (boolean b : cpu) c.put(b);
        o.put("cpu", c);
        JSONArray lv = new JSONArray();
        for (int l : level) lv.put(l);
        o.put("level", lv);
        o.put("length", length);
        o.put("open", openMoney);
        JSONArray m = new JSONArray();
        JSONArray an = new JSONArray();
        JSONArray no = new JSONArray();
        for (int p = 0; p < n; p++) {
            m.put(list(money[p], all || vis[p]));
            JSONArray a = new JSONArray();
            for (int t = 0; t < 10; t++) a.put(animals[p][t]);
            an.put(a);
            no.put(all || vis[p] ? note[p] : "");
        }
        o.put("money", m);
        o.put("animals", an);
        o.put("note", no);
        o.put("deck", all ? list(deck, true) : list(deck, false));
        o.put("current", current);
        o.put("phase", phase);
        o.put("pigs", pigs);
        o.put("turns", turns);
        o.put("seed", seed);
        o.put("card", card);
        o.put("highBid", highBid);
        o.put("highBidder", highBidder);
        o.put("bidSerial", bidSerial);
        o.put("cdActive", cdActive);
        o.put("cdId", cdId);
        o.put("payer", payer);
        o.put("payee", payee);
        o.put("amount", amount);
        o.put("buyer", buyer);
        o.put("tradeOpp", tradeOpp);
        o.put("tradeType", tradeType);
        o.put("tradeCount", tradeCount);
        o.put("tieRound", tieRound);
        o.put("offerA", list(offerA, all || vis[current]));
        o.put("offerB", list(offerB, all || (tradeOpp >= 0 && vis[tradeOpp])));
        o.put("message", message);
        o.put("log", new JSONArray(log));
        return o;
    }

    private static JSONArray list(List<Integer> l, boolean visible) {
        JSONArray a = new JSONArray();
        for (int v : l) a.put(visible ? v : -1);
        return a;
    }

    @SuppressWarnings("unchecked")
    public static Game fromJson(JSONObject o) throws JSONException {
        Game g = new Game();
        JSONArray na = o.getJSONArray("names");
        g.n = na.length();
        g.names = new String[g.n];
        g.cpu = new boolean[g.n];
        g.level = new int[g.n];
        JSONArray c = o.optJSONArray("cpu");
        JSONArray lv = o.optJSONArray("level");
        for (int i = 0; i < g.n; i++) {
            g.names[i] = na.getString(i);
            g.cpu[i] = c != null && c.optBoolean(i);
            g.level[i] = lv != null ? lv.optInt(i) : (g.cpu[i] ? 2 : 0);
        }
        g.length = o.getInt("length");
        g.types = TYPES[g.length];
        g.openMoney = o.optBoolean("open");
        g.money = new List[g.n];
        g.animals = new int[g.n][10];
        g.note = new String[g.n];
        JSONArray m = o.getJSONArray("money"), an = o.getJSONArray("animals"), no = o.getJSONArray("note");
        for (int p = 0; p < g.n; p++) {
            g.money[p] = ints(m.getJSONArray(p));
            JSONArray a = an.getJSONArray(p);
            for (int t = 0; t < 10; t++) g.animals[p][t] = a.getInt(t);
            g.note[p] = no.optString(p, "");
        }
        g.deck = ints(o.getJSONArray("deck"));
        g.current = o.getInt("current");
        g.phase = o.getInt("phase");
        g.pigs = o.getInt("pigs");
        g.turns = o.getInt("turns");
        g.seed = o.getLong("seed");
        g.card = o.getInt("card");
        g.highBid = o.getInt("highBid");
        g.highBidder = o.getInt("highBidder");
        g.bidSerial = o.optLong("bidSerial");
        g.cdActive = o.optBoolean("cdActive");
        g.cdId = o.optInt("cdId");
        g.payer = o.getInt("payer");
        g.payee = o.getInt("payee");
        g.amount = o.getInt("amount");
        g.buyer = o.getInt("buyer");
        g.tradeOpp = o.getInt("tradeOpp");
        g.tradeType = o.getInt("tradeType");
        g.tradeCount = o.getInt("tradeCount");
        g.tieRound = o.getInt("tieRound");
        g.offerA = ints(o.getJSONArray("offerA"));
        g.offerB = ints(o.getJSONArray("offerB"));
        g.message = o.optString("message");
        JSONArray l = o.getJSONArray("log");
        for (int i = 0; i < l.length(); i++) g.log.add(l.getString(i));
        return g;
    }

    private static List<Integer> ints(JSONArray a) throws JSONException {
        List<Integer> l = new ArrayList<>();
        for (int i = 0; i < a.length(); i++) l.add(a.getInt(i));
        return l;
    }
}
