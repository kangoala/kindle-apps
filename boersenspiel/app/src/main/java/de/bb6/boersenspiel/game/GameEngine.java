package de.bb6.boersenspiel.game;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;

/**
 * Die komplette Spiellogik. Läuft nur auf dem Gastgeber-Tablet.
 * Alle anderen Tablets bekommen nur eine "Ansicht" (JSON) davon.
 */
public class GameEngine {

    public static final int MIN_PRICE = 10;
    public static final int MAX_PRICE = 250;
    public static final int PENALTY = 20; // pro Aktie, wenn ein Kurs unter 10 fällt

    public static final String PHASE_CHOOSE = "CHOOSE"; // Spieler am Zug: Karte spielen oder verzichten
    public static final String PHASE_TRADE = "TRADE";   // Spieler hat verzichtet und handelt
    public static final String PHASE_OVER = "OVER";

    public static class Player {
        public final int id;
        public final String name;
        public final String device;
        public boolean connected = true;
        public int cash;
        public final int[] shares = new int[4];
        public final List<Card> hand = new ArrayList<>();
        public int lastDrawnId = -1;

        Player(int id, String name, String device, int cash) {
            this.id = id;
            this.name = name;
            this.device = device;
            this.cash = cash;
        }

        public int wealth(int[] prices) {
            int w = cash;
            for (int i = 0; i < 4; i++) w += shares[i] * prices[i];
            return w;
        }
    }

    /** Wird geworfen, wenn eine Aktion nicht erlaubt ist. Die Meldung wird dem Spieler gezeigt. */
    public static class RuleException extends Exception {
        public RuleException(String msg) {
            super(msg);
        }
    }

    public final GameConfig cfg;
    public final String[] names;
    public final int[] prices = new int[4];
    public final int[] lastPrices = new int[4];
    public final int[] bank = new int[4];
    public final List<Player> players = new ArrayList<>();
    private final List<Card> deck = new ArrayList<>();
    private final Random rnd;
    private int nextCardId = 1;

    public int current = 0;
    public String phase = PHASE_CHOOSE;
    public int played = 0;
    public int turnNo = 0;
    public final List<String> log = new ArrayList<>();

    // Letztes Ereignis (wird auf allen Tablets als Hinweis angezeigt)
    public int eventSeq = 0;
    public String eventKind = "";
    public String eventTitle = "";
    public String eventText = "";
    public int eventCompany = -1;
    public List<String> eventLines = new ArrayList<>();
    private List<String> pendingLines = null;

    public GameEngine(GameConfig cfg, List<String[]> playerNameAndDevice, long seed) {
        cfg.sanitize();
        this.cfg = cfg;
        this.names = cfg.names.clone();
        this.rnd = new Random(seed);
        for (int i = 0; i < 4; i++) {
            prices[i] = cfg.startPrice;
            lastPrices[i] = cfg.startPrice;
            bank[i] = cfg.bankShares;
        }
        int id = 1;
        for (String[] nd : playerNameAndDevice) {
            players.add(new Player(id++, nd[0], nd[1], cfg.startCash));
        }
        buildAndDeal();
        current = rnd.nextInt(players.size());
        addLog("Spiel gestartet. " + players.size() + " Spieler, Ende nach " + cfg.cardLimit + " ausgespielten Karten.");
        setEvent("start", "Los geht's!", players.get(current).name + " beginnt.", -1, new ArrayList<String>());
        startTurn();
    }

    // ------------------------------------------------------------------ Karten

    private void buildAndDeal() {
        int p = players.size();
        int normalCount = p * cfg.handSize + cfg.cardLimit + p * 2;
        List<Card> normal = new ArrayList<>();
        for (int i = 0; i < normalCount; i++) normal.add(randomNormalCard());
        Collections.shuffle(normal, rnd);
        for (Player pl : players) {
            for (int i = 0; i < cfg.handSize && !normal.isEmpty(); i++) pl.hand.add(normal.remove(0));
        }
        deck.addAll(normal);
        if (cfg.useRisiko) {
            double r = cfg.riskLevel <= 0 ? 0.08 : (cfg.riskLevel == 1 ? 0.15 : 0.25);
            int riskCount = (int) Math.round(normal.size() * r / (1 - r));
            for (int i = 0; i < riskCount; i++) deck.add(randomRiskCard());
        }
        Collections.shuffle(deck, rnd);
    }

    private int pick(int[] values) {
        return values[rnd.nextInt(values.length)];
    }

    private Card randomNormalCard() {
        List<String> types = new ArrayList<>();
        List<Integer> weights = new ArrayList<>();
        if (cfg.useKurs) { types.add(Card.KURS); weights.add(10); }
        if (cfg.useWahl) { types.add(Card.WAHL); weights.add(6); }
        if (cfg.useDoppel) { types.add(Card.DOPPEL); weights.add(3); }
        if (cfg.useTrend) { types.add(Card.TREND); weights.add(3); }
        int sum = 0;
        for (int w : weights) sum += w;
        int r = rnd.nextInt(sum);
        String t = types.get(0);
        for (int i = 0; i < types.size(); i++) {
            r -= weights.get(i);
            if (r < 0) { t = types.get(i); break; }
        }
        int id = nextCardId++;
        switch (t) {
            case Card.KURS:
                return new Card(id, Card.KURS, rnd.nextInt(4), -1,
                        pick(new int[]{10, 20, 20, 30, 30, 40, 40, 50, 60, -10, -20, -20, -30, -30, -40, -40, -50, -60}), 0);
            case Card.WAHL:
                return new Card(id, Card.WAHL, -1, -1, pick(new int[]{50, 60, 100, -50, -60, -100}), 0);
            case Card.DOPPEL:
                return new Card(id, rnd.nextBoolean() ? Card.DOPPEL : Card.HALB, -1, -1, 0, 0);
            default:
                return new Card(id, Card.TREND, rnd.nextInt(4), -1, pick(new int[]{40, 50, 60}), pick(new int[]{10, 20, 30}));
        }
    }

    private Card randomRiskCard() {
        int id = nextCardId++;
        int c = rnd.nextInt(4);
        switch (rnd.nextInt(7)) {
            case 0: return new Card(id, Card.R_ALLE, -1, -1, pick(new int[]{30, 40}), 0);
            case 1: return new Card(id, Card.R_ALLE, -1, -1, pick(new int[]{-30, -40}), 0);
            case 2: return new Card(id, Card.R_EINE, c, -1, pick(new int[]{50, 60, 70, 80, -50, -60, -70, -80}), 0);
            case 3: return new Card(id, Card.R_HALB, c, -1, 0, 0);
            case 4: return new Card(id, Card.R_DIV, c, -1, pick(new int[]{20, 30, 50}), 0);
            case 5: return new Card(id, Card.R_KE, c, -1, pick(new int[]{20, 30}), 0);
            default:
                int d = (c + 1 + rnd.nextInt(3)) % 4;
                return new Card(id, Card.R_FUSION, c, d, pick(new int[]{40, 50, 60}), 0);
        }
    }

    public int deckSize() {
        return deck.size();
    }

    // ------------------------------------------------------------------ Ablauf

    public boolean isOver() {
        return PHASE_OVER.equals(phase);
    }

    public Player currentPlayer() {
        return players.get(current);
    }

    public Player player(int id) {
        for (Player p : players) if (p.id == id) return p;
        return null;
    }

    /** Zu Beginn jedes Zuges bekommt der Spieler eine neue Karte. Risikokarten werden sofort ausgespielt. */
    private void startTurn() {
        if (isOver()) return;
        turnNo++;
        phase = PHASE_CHOOSE;
        Player p = currentPlayer();
        p.lastDrawnId = -1;
        while (!deck.isEmpty()) {
            Card card = deck.remove(0);
            if (card.isRisk()) {
                beginLines();
                addLog("RISIKO für " + p.name + ": " + card.title(names) + " – " + card.text(names));
                rememberPrices();
                applyRisk(card);
                played++;
                setEvent("risk", "Risikokarte: " + card.title(names), card.text(names), card.c, endLines());
                if (checkEnd()) return;
                // danach erhält der Spieler eine Ersatzkarte
            } else {
                p.hand.add(card);
                p.lastDrawnId = card.id;
                break;
            }
        }
    }

    private void nextTurn() {
        current = (current + 1) % players.size();
        startTurn();
    }

    private void requireTurn(int playerId) throws RuleException {
        if (isOver()) throw new RuleException("Das Spiel ist beendet.");
        if (currentPlayer().id != playerId) throw new RuleException("Du bist nicht am Zug.");
    }

    public void playCard(int playerId, int cardId, int target) throws RuleException {
        requireTurn(playerId);
        if (!PHASE_CHOOSE.equals(phase)) throw new RuleException("Du hast in diesem Zug schon auf das Ausspielen verzichtet.");
        Player p = currentPlayer();
        Card card = null;
        for (Card c : p.hand) if (c.id == cardId) card = c;
        if (card == null) throw new RuleException("Diese Karte hast du nicht.");
        if (card.needsTarget() && (target < 0 || target > 3)) throw new RuleException("Bitte eine Firma wählen.");
        p.hand.remove(card);
        beginLines();
        String what = card.title(names) + ": " + (card.needsTarget()
                ? describeTarget(card, target) : card.text(names));
        addLog(p.name + " spielt " + what);
        rememberPrices();
        applyNormal(card, target);
        played++;
        setEvent("play", p.name + " spielt eine Karte", what, card.needsTarget() ? target : card.c, endLines());
        if (checkEnd()) return;
        nextTurn();
    }

    private String describeTarget(Card card, int target) {
        switch (card.type) {
            case Card.WAHL: return names[target] + " " + Card.signed(card.a);
            case Card.DOPPEL: return names[target] + " verdoppelt";
            case Card.HALB: return names[target] + " halbiert";
            default: return card.text(names);
        }
    }

    /** Spieler verzichtet auf das Ausspielen und darf stattdessen handeln. */
    public void skip(int playerId) throws RuleException {
        requireTurn(playerId);
        if (!PHASE_CHOOSE.equals(phase)) throw new RuleException("Du handelst bereits.");
        phase = PHASE_TRADE;
        beginLines();
        addLog(currentPlayer().name + " verzichtet auf eine Karte und handelt mit Aktien.");
        setEvent("skip", currentPlayer().name + " handelt", "verzichtet auf das Ausspielen", -1, endLines());
    }

    /** qty > 0 kaufen, qty < 0 verkaufen. */
    public void trade(int playerId, int company, int qty) throws RuleException {
        requireTurn(playerId);
        if (!PHASE_TRADE.equals(phase)) throw new RuleException("Handeln ist nur erlaubt, wenn du auf das Ausspielen verzichtest.");
        if (company < 0 || company > 3 || qty == 0) throw new RuleException("Ungültige Eingabe.");
        Player p = currentPlayer();
        int price = prices[company];
        if (qty > 0) {
            if (bank[company] < qty) throw new RuleException("Die Bank hat nur noch " + bank[company] + " Aktien von " + names[company] + ".");
            int cost = qty * price;
            if (cost > p.cash) throw new RuleException("Dein Geld reicht nicht. Du brauchst " + cost + ", hast aber " + p.cash + ".");
            p.cash -= cost;
            p.shares[company] += qty;
            bank[company] -= qty;
            addLog(p.name + " kauft " + qty + " × " + names[company] + " zu " + price + " (= " + cost + ")");
        } else {
            int n = -qty;
            if (p.shares[company] < n) throw new RuleException("Du hast nur " + p.shares[company] + " Aktien von " + names[company] + ".");
            int gain = n * price;
            p.cash += gain;
            p.shares[company] -= n;
            bank[company] += n;
            addLog(p.name + " verkauft " + n + " × " + names[company] + " zu " + price + " (= " + gain + ")");
        }
    }

    public void endTurn(int playerId) throws RuleException {
        requireTurn(playerId);
        if (!PHASE_TRADE.equals(phase)) throw new RuleException("Spiele eine Karte oder verzichte zuerst.");
        nextTurn();
    }

    /** Gastgeber beendet das Spiel vorzeitig. */
    public void forceEnd() {
        if (isOver()) return;
        beginLines();
        addLog("Der Gastgeber hat das Spiel beendet.");
        finish();
    }

    private boolean checkEnd() {
        if (played >= cfg.cardLimit) {
            addLog("Die vereinbarte Anzahl von " + cfg.cardLimit + " Karten ist erreicht.");
            finish();
            return true;
        }
        if (deck.isEmpty()) {
            boolean anyCards = false;
            for (Player p : players) if (!p.hand.isEmpty()) anyCards = true;
            if (!anyCards) {
                addLog("Alle Karten sind aufgebraucht.");
                finish();
                return true;
            }
        }
        return false;
    }

    private void finish() {
        phase = PHASE_OVER;
        Player best = null;
        for (Player p : players) if (best == null || p.wealth(prices) > best.wealth(prices)) best = p;
        addLog("Spielende! Alle Aktien werden zum aktuellen Kurs bewertet.");
        if (best != null) addLog("Sieger: " + best.name + " mit " + best.wealth(prices));
        List<String> lines = pendingLines != null ? endLines() : new ArrayList<String>();
        setEvent("over", "Spielende", best != null ? "Sieger: " + best.name + " mit " + best.wealth(prices) : "", -1, lines);
    }

    // ------------------------------------------------------------------ Kursänderungen

    private void rememberPrices() {
        System.arraycopy(prices, 0, lastPrices, 0, 4);
    }

    private void applyNormal(Card card, int target) {
        switch (card.type) {
            case Card.KURS: setPrice(card.c, prices[card.c] + card.a); break;
            case Card.WAHL: setPrice(target, prices[target] + card.a); break;
            case Card.DOPPEL: setPrice(target, prices[target] * 2); break;
            case Card.HALB: setPrice(target, half(prices[target])); break;
            case Card.TREND:
                setPrice(card.c, prices[card.c] + card.a);
                for (int i = 0; i < 4; i++) if (i != card.c) setPrice(i, prices[i] - card.b);
                break;
            default: break;
        }
    }

    private void applyRisk(Card card) {
        switch (card.type) {
            case Card.R_ALLE:
                for (int i = 0; i < 4; i++) setPrice(i, prices[i] + card.a);
                break;
            case Card.R_EINE: setPrice(card.c, prices[card.c] + card.a); break;
            case Card.R_HALB: setPrice(card.c, half(prices[card.c])); break;
            case Card.R_FUSION:
                setPrice(card.c, prices[card.c] + card.a);
                setPrice(card.d, prices[card.d] - card.a);
                break;
            case Card.R_DIV:
                for (Player p : players) {
                    if (p.shares[card.c] > 0) {
                        int pay = p.shares[card.c] * card.a;
                        p.cash += pay;
                        addLog("  " + p.name + " erhält " + pay + " Dividende");
                    }
                }
                break;
            case Card.R_KE:
                for (Player p : players) charge(p, card.c, card.a, "Kapitalerhöhung");
                break;
            default: break;
        }
    }

    static int half(int price) {
        return (price / 2) / 10 * 10;
    }

    /** Setzt einen Kurs und wendet die Grenzen 10 und 250 an. */
    private void setPrice(int c, int np) {
        if (np > MAX_PRICE) {
            int excess = np - MAX_PRICE;
            addLog("  " + names[c] + " über " + MAX_PRICE + ": Ausschüttung " + excess + " pro Aktie");
            for (Player p : players) {
                if (p.shares[c] > 0) {
                    int pay = p.shares[c] * excess;
                    p.cash += pay;
                    addLog("    " + p.name + " erhält " + pay);
                }
            }
            np = MAX_PRICE;
        }
        if (np < MIN_PRICE) {
            addLog("  " + names[c] + " unter " + MIN_PRICE + ": Aktionäre zahlen " + PENALTY + " pro Aktie");
            np = MIN_PRICE;
            for (Player p : players) charge(p, c, PENALTY, "Nachschuss");
        }
        prices[c] = np;
    }

    /** Aktionär zahlt amount pro Aktie. Was er nicht bezahlen kann, geht als Aktien an die Bank zurück. */
    private void charge(Player p, int c, int amount, String why) {
        int n = p.shares[c];
        if (n <= 0) return;
        int cost = n * amount;
        if (p.cash >= cost) {
            p.cash -= cost;
            addLog("    " + p.name + " zahlt " + cost + " (" + why + ")");
        } else {
            int affordable = p.cash / amount;
            int back = n - affordable;
            p.cash -= affordable * amount;
            p.shares[c] = affordable;
            bank[c] += back;
            addLog("    " + p.name + " zahlt " + (affordable * amount) + " und gibt " + back + " Aktien zurück (" + why + ")");
        }
    }

    // ------------------------------------------------------------------ Protokoll & Ereignisse

    private void beginLines() {
        pendingLines = new ArrayList<>();
    }

    private List<String> endLines() {
        List<String> l = pendingLines == null ? new ArrayList<String>() : pendingLines;
        pendingLines = null;
        return l;
    }

    private void addLog(String s) {
        log.add(s);
        while (log.size() > 200) log.remove(0);
        if (pendingLines != null) pendingLines.add(s.trim());
    }

    private void setEvent(String kind, String title, String text, int company, List<String> lines) {
        eventSeq++;
        eventKind = kind;
        eventTitle = title;
        eventText = text;
        eventCompany = company;
        eventLines = lines;
    }

    // ------------------------------------------------------------------ Ansicht für ein Tablet

    /** Baut die Ansicht für ein bestimmtes Tablet. Handkarten anderer Tablets werden nicht mitgeschickt. */
    public JSONObject view(String device) throws JSONException {
        JSONObject v = new JSONObject();
        v.put("phase", phase);
        v.put("played", played);
        v.put("limit", cfg.cardLimit);
        v.put("deck", deck.size());
        v.put("turnNo", turnNo);
        v.put("current", currentPlayer().id);
        JSONArray n = new JSONArray();
        JSONArray pr = new JSONArray();
        JSONArray lp = new JSONArray();
        JSONArray bk = new JSONArray();
        for (int i = 0; i < 4; i++) {
            n.put(names[i]);
            pr.put(prices[i]);
            lp.put(lastPrices[i]);
            bk.put(bank[i]);
        }
        v.put("names", n);
        v.put("prices", pr);
        v.put("lastPrices", lp);
        v.put("bank", bk);
        JSONArray ps = new JSONArray();
        JSONArray mine = new JSONArray();
        for (Player p : players) {
            JSONObject o = new JSONObject();
            o.put("id", p.id);
            o.put("name", p.name);
            o.put("cash", p.cash);
            o.put("connected", p.connected);
            JSONArray sh = new JSONArray();
            for (int i = 0; i < 4; i++) sh.put(p.shares[i]);
            o.put("shares", sh);
            o.put("wealth", p.wealth(prices));
            o.put("handCount", p.hand.size());
            boolean own = p.device.equals(device);
            o.put("local", own);
            if (own) {
                mine.put(p.id);
                JSONArray h = new JSONArray();
                for (Card c : p.hand) h.put(c.toJson(names));
                o.put("hand", h);
                o.put("lastDrawn", p.lastDrawnId);
            }
            ps.put(o);
        }
        v.put("players", ps);
        v.put("mine", mine);
        JSONArray lg = new JSONArray();
        for (int i = Math.max(0, log.size() - 40); i < log.size(); i++) lg.put(log.get(i));
        v.put("log", lg);
        JSONObject ev = new JSONObject();
        ev.put("seq", eventSeq);
        ev.put("kind", eventKind);
        ev.put("title", eventTitle);
        ev.put("text", eventText);
        ev.put("company", eventCompany);
        JSONArray el = new JSONArray();
        for (String s : eventLines) el.put(s);
        ev.put("lines", el);
        v.put("event", ev);
        return v;
    }
}
