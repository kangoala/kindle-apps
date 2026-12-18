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
    /** Schutz vor Zahlenüberlauf in sehr langen Spielen. */
    public static final int MAX_SHARES = 1000000;
    public static final int MAX_CASH = 1000000000;

    private static void addCash(Player p, long amount) {
        p.cash = (int) Math.max(0, Math.min(MAX_CASH, p.cash + amount));
    }

    public static final String PHASE_DECIDE = "DECIDE"; // Zugbeginn: Karte ziehen oder verzichten
    public static final String PHASE_CHOOSE = "CHOOSE"; // Karte gezogen: jetzt eine Karte ausspielen
    public static final String PHASE_RISK = "RISK";     // Risikokarte gezogen, wartet auf Aufdecken
    public static final String PHASE_RISKDONE = "RISKDONE"; // Risikokarte ausgeführt, wartet auf "gelesen"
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
        public boolean bankrupt = false;
        /** Wie oft hintereinander der Spieler auf das Ausspielen verzichtet hat. */
        public int skipStreak = 0;

        Player(int id, String name, String device, int cash) {
            this.id = id;
            this.name = name;
            this.device = device;
            this.cash = cash;
        }

        public int wealth(int[] prices) {
            long w = cash;
            for (int i = 0; i < 4; i++) w += (long) shares[i] * prices[i];
            return (int) Math.min(Integer.MAX_VALUE, w);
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
    public String phase = PHASE_DECIDE;

    /** Offene Zahlung (Notverkauf): Spieler muss Aktien verkaufen, um sie zu begleichen. */
    public static class Debt {
        public final int playerId;
        public int owed;
        /** Nachschusspflichtige Firmen – deren Aktien dürfen nicht verkauft werden. */
        public final boolean[] locked = new boolean[4];
        public String why = "";

        Debt(int playerId) {
            this.playerId = playerId;
        }

        public int firstLocked() {
            for (int i = 0; i < 4; i++) if (locked[i]) return i;
            return -1;
        }
    }

    /** Namen der Spieler, die bei der letzten Aktion bankrott gegangen sind. */
    private final List<String> newlyBankrupt = new ArrayList<>();
    public String eventBankrupt = "";

    public final List<Debt> debts = new ArrayList<>();
    /** Verlauf für die Auswertung: nach jeder ausgespielten Karte je Spieler {Geld, Vermögen, Aktien x4}. */
    private final List<int[][]> history = new ArrayList<>();
    private final List<int[]> priceHistory = new ArrayList<>();
    private Card pendingRisk = null;
    public int tradesThisTurn = 0;
    public int boughtThisTurn = 0;

    // Teilweise geheimer Modus: Zwischenstände bei 25 / 50 / 75 %
    public int revealPct = 0;
    public int revealSeq = 0;
    private final java.util.Map<Integer, int[]> snapShares = new java.util.HashMap<>();
    private final java.util.Map<Integer, Integer> snapCash = new java.util.HashMap<>();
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
        recordHistory();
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
            // Anteil r der Risikokarten im Nachziehstapel: Pro Zug mit Ziehen kommen im Mittel r/(1-r) Risikokarten
            // auf eine ausgespielte Handkarte – das ergibt den gewählten Anteil an den ausgespielten Karten.
            double r = cfg.riskPct / 100.0;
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
                int amount = pick(new int[]{20, 30, 30, 40, 40, 50, 50, 60, -20, -30, -30, -40, -40, -50, -50, -60});
                int pct = 20 + rnd.nextInt(41); // Gegenbewegung 20 bis 60 %
                int counter = Math.max(10, Math.round(Math.abs(amount) * pct / 100f / 10f) * 10);
                return new Card(id, Card.KURS, rnd.nextInt(4), -1, amount, counter);
            case Card.WAHL:
                return new Card(id, Card.WAHL, -1, -1, pick(new int[]{50, 60, 100, -50, -60, -100}), 0);
            case Card.DOPPEL:
                return new Card(id, rnd.nextBoolean() ? Card.DOPPEL : Card.HALB, rnd.nextInt(4), -1, 0, 0);
            default: {
                int[][] variants = {{100, 10}, {60, 30}, {40, 20}, {-50, 20}, {-30, 30}};
                int[] v = variants[rnd.nextInt(variants.length)];
                return new Card(id, Card.TREND, rnd.nextInt(4), -1, v[0], v[1]);
            }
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

    /** Zugbeginn: Der Spieler entscheidet, ob er eine Karte zieht (und ausspielt) oder verzichtet und handelt. */
    private void startTurn() {
        if (isOver()) return;
        turnNo++;
        phase = PHASE_DECIDE;
        tradesThisTurn = 0;
        boughtThisTurn = 0;
        currentPlayer().lastDrawnId = -1;
    }

    /** Spieler zieht eine Karte. Eine Risikokarte wird erst angekündigt und dann per Knopf aufgedeckt. */
    public void draw(int playerId) throws RuleException {
        requireTurn(playerId);
        if (!PHASE_DECIDE.equals(phase)) throw new RuleException("Du hast dich in diesem Zug schon entschieden.");
        Player p = currentPlayer();
        p.lastDrawnId = -1;
        p.skipStreak = 0;
        drawNext(p);
    }

    private void drawNext(Player p) {
        phase = PHASE_CHOOSE;
        if (deck.isEmpty()) {
            beginLines();
            addLog("Der Kartenstapel ist leer – " + p.name + " bekommt keine neue Karte.");
            setEvent("info", "Stapel leer", "Keine neue Karte mehr", -1, endLines());
            if (p.hand.isEmpty()) checkEnd();
            return;
        }
        Card card = deck.remove(0);
        if (card.isRisk()) {
            pendingRisk = card;
            phase = PHASE_RISK;
            beginLines();
            addLog(p.name + " hat eine Risikokarte gezogen.");
            setEvent("riskAnnounce", "Achtung, Risikokarte!", p.name + " hat eine Risikokarte gezogen. Sie wird gleich aufgedeckt.", -1, endLines());
        } else {
            p.hand.add(card);
            p.lastDrawnId = card.id;
        }
    }

    /** Die angekündigte Risikokarte aufdecken und ausführen; danach gibt es eine Ersatzkarte. */
    public void revealRisk(int playerId) throws RuleException {
        requireTurn(playerId);
        if (!PHASE_RISK.equals(phase) || pendingRisk == null) throw new RuleException("Es liegt keine Risikokarte bereit.");
        Player p = currentPlayer();
        Card card = pendingRisk;
        pendingRisk = null;
        beginLines();
        addLog("RISIKO für " + p.name + ": " + card.title(names) + " – " + card.text(names));
        rememberPrices();
        applyRisk(card);
        resolveDebts();
        played++;
        recordHistory();
        checkReveal();
        setEvent("risk", "Risikokarte: " + card.title(names), card.text(names), card.c, endLines());
        if (checkEnd()) return;
        if (p.bankrupt) {
            nextTurn();
            return;
        }
        phase = PHASE_RISKDONE; // erst wenn die Meldung weggetippt ist, gibt es die Ersatzkarte
    }

    /** Der Spieler hat die Risikomeldung gelesen: jetzt bekommt er die Ersatzkarte (evtl. wieder eine Risikokarte). */
    public void ackRisk(int playerId) throws RuleException {
        requireTurn(playerId);
        if (!PHASE_RISKDONE.equals(phase)) throw new RuleException("Es gibt keine Risikomeldung zu bestätigen.");
        drawNext(currentPlayer());
    }

    private void nextTurn() {
        for (int k = 0; k < players.size(); k++) {
            current = (current + 1) % players.size();
            if (!players.get(current).bankrupt) break;
        }
        startTurn();
    }

    public int activePlayers() {
        int n = 0;
        for (Player p : players) if (!p.bankrupt) n++;
        return n;
    }

    private void requireTurn(int playerId) throws RuleException {
        if (isOver()) throw new RuleException("Das Spiel ist beendet.");
        if (!debts.isEmpty()) {
            Player d = player(debts.get(0).playerId);
            throw new RuleException("Bitte warten: " + (cfg.secrecy > 0 ? "Ein Spieler" : d.name) + " muss erst eine Zahlung durch Aktienverkauf begleichen.");
        }
        if (currentPlayer().id != playerId) throw new RuleException("Du bist nicht am Zug.");
    }

    public void playCard(int playerId, int cardId, int target) throws RuleException {
        playCard(playerId, cardId, target, null);
    }

    /** split: Gegenbewegung je Firma (nur bei Kurskarten), Beträge ohne Vorzeichen. */
    public void playCard(int playerId, int cardId, int target, int[] split) throws RuleException {
        requireTurn(playerId);
        if (PHASE_DECIDE.equals(phase)) throw new RuleException("Ziehe zuerst eine Karte – oder verzichte.");
        if (!PHASE_CHOOSE.equals(phase)) throw new RuleException("Du hast in diesem Zug schon auf das Ausspielen verzichtet.");
        Player p = currentPlayer();
        Card card = null;
        for (Card c : p.hand) if (c.id == cardId) card = c;
        if (card == null) throw new RuleException("Diese Karte hast du nicht.");
        if (card.needsTarget() && (target < 0 || target > 3)) throw new RuleException("Bitte eine Firma wählen.");
        if (card.needsOtherTarget() && target == card.c) throw new RuleException("Die Gegenbewegung muss eine andere Firma treffen.");
        if (card.needsSplit()) checkSplit(card, split);
        p.hand.remove(card);
        beginLines();
        String what = card.title(names) + ": " + (card.needsTarget()
                ? describeTarget(card, target) : card.needsSplit() ? describeSplit(card, split) : card.text(names));
        addLog(p.name + " spielt " + what);
        rememberPrices();
        applyNormal(card, target, split);
        resolveDebts();
        played++;
        recordHistory();
        checkReveal();
        setEvent("play", p.name + " spielt eine Karte", what, card.needsTarget() ? target : card.c, endLines());
        if (checkEnd()) return;
        nextTurn();
    }

    private void checkSplit(Card card, int[] split) throws RuleException {
        if (split == null || split.length != 4) throw new RuleException("Bitte die Gegenbewegung auf die anderen Firmen verteilen.");
        int sum = 0;
        for (int i = 0; i < 4; i++) {
            if (split[i] < 0 || split[i] % 10 != 0) throw new RuleException("Ungültige Verteilung.");
            if (i == card.c && split[i] != 0) throw new RuleException("Die Gegenbewegung gilt nur für die anderen Firmen.");
            sum += split[i];
        }
        if (sum != Math.abs(card.a)) throw new RuleException("Bitte genau " + Math.abs(card.a) + " Punkte Gegenbewegung verteilen.");
    }

    private String describeSplit(Card card, int[] split) {
        StringBuilder b = new StringBuilder(names[card.c] + " " + Card.signed(card.a));
        int sign = card.a >= 0 ? -1 : 1;
        for (int i = 0; i < 4; i++) {
            if (i != card.c && split[i] > 0) b.append(", ").append(names[i]).append(" ").append(Card.signed(sign * split[i]));
        }
        return b.toString();
    }

    private String describeTarget(Card card, int target) {
        switch (card.type) {
            case Card.WAHL: return names[target] + " " + Card.signed(card.a);
            case Card.KURS: return names[card.c] + " " + Card.signed(card.a) + ", " + names[target] + " " + Card.signed(card.counter());
            case Card.DOPPEL: return names[card.c] + " verdoppelt, " + names[target] + " halbiert";
            case Card.HALB: return names[card.c] + " halbiert, " + names[target] + " verdoppelt";
            default: return card.text(names);
        }
    }

    /** Spieler verzichtet auf das Ausspielen und darf stattdessen handeln. */
    public void skip(int playerId) throws RuleException {
        requireTurn(playerId);
        if (PHASE_CHOOSE.equals(phase)) throw new RuleException("Du hast schon eine Karte gezogen und musst jetzt eine ausspielen.");
        if (!PHASE_DECIDE.equals(phase)) throw new RuleException("Du handelst bereits.");
        phase = PHASE_TRADE;
        currentPlayer().skipStreak++;
        tradesThisTurn = 0;
        boughtThisTurn = 0;
        beginLines();
        addLog(currentPlayer().name + " verzichtet auf eine Karte und handelt mit Aktien.");
        setEvent("skip", currentPlayer().name + " handelt", "verzichtet auf das Ausspielen", -1, endLines());
    }

    /** Verzicht zurücknehmen – nur solange noch nicht gehandelt wurde. */
    public void unskip(int playerId) throws RuleException {
        requireTurn(playerId);
        if (!PHASE_TRADE.equals(phase)) throw new RuleException("Du hast nicht verzichtet.");
        if (tradesThisTurn > 0) throw new RuleException("Du hast schon gehandelt – der Verzicht gilt jetzt.");
        phase = PHASE_DECIDE;
        beginLines();
        addLog(currentPlayer().name + " überlegt es sich anders und spielt doch eine Karte.");
        setEvent("skip", currentPlayer().name + " spielt doch", "nimmt den Verzicht zurück", -1, endLines());
    }

    /** qty > 0 kaufen, qty < 0 verkaufen. */
    public void trade(int playerId, int company, int qty) throws RuleException {
        requireTurn(playerId);
        if (!PHASE_TRADE.equals(phase)) throw new RuleException("Handeln ist nur erlaubt, wenn du auf das Ausspielen verzichtest.");
        if (company < 0 || company > 3 || qty == 0) throw new RuleException("Ungültige Eingabe.");
        Player p = currentPlayer();
        int price = prices[company];
        if (qty > 0) {
            if (cfg.maxBuy > 0 && boughtThisTurn + qty > cfg.maxBuy)
                throw new RuleException("Pro Zug darfst du höchstens " + cfg.maxBuy + " Aktien kaufen. Du kannst noch "
                        + (cfg.maxBuy - boughtThisTurn) + " kaufen.");
            if (cfg.bankShares > 0 && bank[company] < qty) throw new RuleException("Die Bank hat nur noch " + bank[company] + " Aktien von " + names[company] + ".");
            if ((long) p.shares[company] + qty > MAX_SHARES)
                throw new RuleException("Mehr als " + MAX_SHARES + " Aktien einer Firma kann man nicht besitzen.");
            if ((long) qty * price > p.cash) throw new RuleException("Dein Geld reicht nicht. Du brauchst " + ((long) qty * price) + ", hast aber " + p.cash + ".");
            int cost = qty * price;
            if (cost > p.cash) throw new RuleException("Dein Geld reicht nicht. Du brauchst " + cost + ", hast aber " + p.cash + ".");
            p.cash -= cost;
            p.shares[company] += qty;
            bank[company] -= qty;
            boughtThisTurn += qty;
            tradesThisTurn++;
            addPrivate(p.id, p.name + " kauft " + qty + " × " + names[company] + " zu " + price + " (= " + cost + ")");
        } else {
            int n = -qty;
            if (p.shares[company] < n) throw new RuleException("Du hast nur " + p.shares[company] + " Aktien von " + names[company] + ".");
            int gain = n * price;
            addCash(p, gain);
            p.shares[company] -= n;
            bank[company] += n;
            tradesThisTurn++;
            addPrivate(p.id, p.name + " verkauft " + n + " × " + names[company] + " zu " + price + " (= " + gain + ")");
        }
    }

    public void endTurn(int playerId) throws RuleException {
        requireTurn(playerId);
        boolean emptyHand = PHASE_CHOOSE.equals(phase) && currentPlayer().hand.isEmpty();
        if (!PHASE_TRADE.equals(phase) && !emptyHand) throw new RuleException("Spiele eine Karte oder verzichte zuerst.");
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
        if (players.size() > 1 && activePlayers() <= 1) {
            addLog(activePlayers() == 1 ? "Nur noch ein Spieler ist im Spiel." : "Alle Spieler sind bankrott.");
            finish();
            return true;
        }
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
        while (!debts.isEmpty()) autoSettle(debts.get(0));
        phase = PHASE_OVER;
        Player best = null;
        for (Player p : players) if (!p.bankrupt && (best == null || p.wealth(prices) > best.wealth(prices))) best = p;
        addLog("Spielende! Alle Aktien werden zum aktuellen Kurs bewertet.");
        if (best != null) addLog("Sieger: " + best.name + " mit " + best.wealth(prices));
        List<String> lines = pendingLines != null ? endLines() : new ArrayList<String>();
        setEvent("over", "Spielende", best != null ? "Sieger: " + best.name + " mit " + best.wealth(prices) : "", -1, lines);
    }

    // ------------------------------------------------------------------ Kursänderungen

    private void rememberPrices() {
        System.arraycopy(prices, 0, lastPrices, 0, 4);
    }

    private void applyNormal(Card card, int target, int[] split) {
        switch (card.type) {
            case Card.KURS:
                setPrice(card.c, prices[card.c] + card.a);
                if (target >= 0 && target != card.c) setPrice(target, prices[target] + card.counter());
                break;
            case Card.WAHL: setPrice(target, prices[target] + card.a); break;
            case Card.DOPPEL:
                setPrice(card.c, prices[card.c] * 2);
                if (target >= 0 && target != card.c) setPrice(target, half(prices[target]));
                break;
            case Card.HALB:
                setPrice(card.c, half(prices[card.c]));
                if (target >= 0 && target != card.c) setPrice(target, prices[target] * 2);
                break;
            case Card.TREND:
                setPrice(card.c, prices[card.c] + card.a);
                for (int i = 0; i < 4; i++) if (i != card.c) setPrice(i, prices[i] + card.counter());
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
                        addCash(p, pay);
                        addPrivate(p.id, "  " + p.name + " erhält " + pay + " Dividende");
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
                    addCash(p, pay);
                    addPrivate(p.id, "    " + p.name + " erhält " + pay);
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

    /**
     * Aktionär zahlt amount pro Aktie. Reicht das Geld nicht, entsteht eine offene Zahlung: Der Spieler muss
     * andere (nicht nachschusspflichtige) Aktien verkaufen. Reicht auch das nicht, ist er bankrott (siehe resolveDebts).
     */
    private void charge(Player p, int c, int amount, String why) {
        if (p.bankrupt) return;
        int n = p.shares[c];
        if (n <= 0) return;
        int cost = n * amount;
        if (p.cash >= cost) {
            p.cash -= cost;
            addPrivate(p.id, "    " + p.name + " zahlt " + cost + " (" + why + ")");
            return;
        }
        int pay = p.cash;
        p.cash = 0;
        Debt d = debtOf(p.id);
        if (d == null) {
            d = new Debt(p.id);
            debts.add(d);
        }
        d.owed += cost - pay;
        d.locked[c] = true;
        String w = why + " " + names[c];
        if (!d.why.contains(w)) d.why = d.why.isEmpty() ? w : d.why + ", " + w;
        addPrivate(p.id, "    " + p.name + " zahlt " + pay + ", es fehlen noch " + (cost - pay) + " (" + why + ")");
    }

    /** Wert der Aktien, die zum Begleichen verkauft werden dürfen. */
    public int sellableValue(Player p, Debt d) {
        int v = 0;
        for (int i = 0; i < 4; i++) if (!d.locked[i]) v += p.shares[i] * prices[i];
        return v;
    }

    /** Nach einer Kursänderung: Zahlungen mit neuem Guthaben verrechnen, Bankrott feststellen. */
    private void resolveDebts() {
        for (Debt d : new ArrayList<>(debts)) {
            Player p = player(d.playerId);
            int pay = Math.min(p.cash, d.owed);
            p.cash -= pay;
            d.owed -= pay;
            if (d.owed <= 0) {
                debts.remove(d);
                continue;
            }
            if (sellableValue(p, d) < d.owed) {
                debts.remove(d);
                goBankrupt(p, d.why);
            } else {
                addLog(cfg.secrecy > 0 ? "  Ein Spieler muss Aktien verkaufen, um eine Zahlung zu begleichen."
                        : "  " + p.name + " muss andere Aktien verkaufen, um " + d.owed + " zu bezahlen.");
            }
        }
    }

    private void goBankrupt(Player p, String why) {
        p.bankrupt = true;
        for (int i = 0; i < 4; i++) {
            bank[i] += p.shares[i];
            p.shares[i] = 0;
        }
        p.cash = 0;
        p.hand.clear();
        newlyBankrupt.add(p.name);
        addLog("💥 " + p.name + " ist bankrott (" + why + ") – für " + p.name + " ist das Spiel beendet.");
    }

    /** Am Spielende: offene Zahlung automatisch mit möglichst wenigen Verkäufen begleichen. */
    private void autoSettle(Debt d) {
        Player p = player(d.playerId);
        int[] sell = minimalSale(p, d);
        try {
            if (sell != null) {
                settleDebt(p.id, sell);
                return;
            }
        } catch (RuleException ignored) {
        }
        debts.remove(d);
        goBankrupt(p, d.why);
    }

    /** Teuerste erlaubte Aktien zuerst, danach Überflüssiges wieder herausnehmen. null = reicht nicht. */
    public int[] minimalSale(Player p, Debt d) {
        int[] sell = new int[4];
        int val = 0;
        while (val < d.owed) {
            int best = -1;
            for (int i = 0; i < 4; i++) {
                if (!d.locked[i] && p.shares[i] - sell[i] > 0 && (best < 0 || prices[i] > prices[best])) best = i;
            }
            if (best < 0) return null;
            sell[best]++;
            val += prices[best];
        }
        boolean changed = true;
        while (changed) {
            changed = false;
            for (int i = 0; i < 4; i++) {
                if (sell[i] > 0 && val - prices[i] >= d.owed) {
                    sell[i]--;
                    val -= prices[i];
                    changed = true;
                }
            }
        }
        return sell;
    }

    private void recordHistory() {
        int[][] row = new int[players.size()][];
        for (int i = 0; i < players.size(); i++) {
            Player p = players.get(i);
            row[i] = new int[]{p.cash, p.wealth(prices), p.shares[0], p.shares[1], p.shares[2], p.shares[3]};
        }
        history.add(row);
        priceHistory.add(prices.clone());
    }

    public Debt debtOf(int playerId) {
        for (Debt d : debts) if (d.playerId == playerId) return d;
        return null;
    }

    /** Notverkauf: sell[i] = Anzahl verkaufter Aktien je Firma. Nur so viele, wie zum Begleichen nötig sind. */
    public void settleDebt(int playerId, int[] sell) throws RuleException {
        Debt d = debtOf(playerId);
        if (d == null) throw new RuleException("Du hast keine offene Zahlung.");
        Player p = player(playerId);
        if (sell == null || sell.length != 4) throw new RuleException("Ungültige Eingabe.");
        int value = 0, minPrice = Integer.MAX_VALUE;
        for (int i = 0; i < 4; i++) {
            if (sell[i] < 0 || sell[i] > p.shares[i]) throw new RuleException("So viele Aktien hast du nicht.");
            if (d.locked[i] && sell[i] > 0) throw new RuleException("Nachschusspflichtige Aktien darfst du nicht verkaufen – verkaufe Aktien der anderen Firmen.");
            if (sell[i] > 0) {
                value += sell[i] * prices[i];
                minPrice = Math.min(minPrice, prices[i]);
            }
        }
        if (value < d.owed) throw new RuleException("Das reicht noch nicht: Es fehlen noch " + (d.owed - value) + ".");
        if (value - minPrice >= d.owed) throw new RuleException("Das ist zu viel: Du darfst nur so viele Aktien verkaufen, wie zum Bezahlen nötig sind.");
        debts.remove(d);
        beginLines();
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < 4; i++) {
            if (sell[i] == 0) continue;
            p.shares[i] -= sell[i];
            bank[i] += sell[i];
            if (b.length() > 0) b.append(", ");
            b.append(sell[i]).append(" × ").append(names[i]).append(" zu ").append(prices[i]);
        }
        addCash(p, value - d.owed);
        addPrivate(p.id, p.name + " verkauft im Notverkauf " + b + " (= " + value + "), bezahlt " + d.owed
                + ", Rest " + (value - d.owed) + " bleibt im Guthaben.");
        addLog(cfg.secrecy > 0 ? "Ein Notverkauf wurde abgeschlossen." : p.name + " hat die Zahlung durch Notverkauf beglichen.");
        setEvent("info", "Notverkauf erledigt", "Das Spiel geht weiter.", -1, endLines());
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
        while (log.size() > 3000) log.remove(0);
        if (pendingLines != null) pendingLines.add(s.trim());
    }

    /** Eintrag, den im geheimen Modus nur der betroffene Spieler (und am Ende alle) sieht. */
    private void addPrivate(int owner, String s) {
        addLog(cfg.secrecy > 0 ? "#" + owner + "#" + s : s);
    }

    /** Gibt den Text zurück, wenn dieser Eintrag für das Tablet sichtbar ist, sonst null. */
    private String visible(String entry, String device) {
        if (!entry.startsWith("#")) return entry;
        int end = entry.indexOf('#', 1);
        int owner = Integer.parseInt(entry.substring(1, end));
        String text = entry.substring(end + 1);
        Player p = player(owner);
        if (isOver() || (p != null && p.device.equals(device))) return text;
        return null;
    }

    /** Teilweise geheimer Modus: bei 25 / 50 / 75 % der Karten Zwischenstand aufdecken. */
    private void checkReveal() {
        if (cfg.secrecy != 2 || isOver()) return;
        int pct = 0;
        for (int step : new int[]{25, 50, 75}) if (played * 100 >= cfg.cardLimit * step) pct = step;
        if (pct > revealPct) {
            revealPct = pct;
            revealSeq++;
            for (Player p : players) {
                snapShares.put(p.id, p.shares.clone());
                snapCash.put(p.id, p.cash);
            }
            addLog("Zwischenstand bei " + pct + " %: Alle Aktienbestände werden aufgedeckt.");
        }
    }

    private void setEvent(String kind, String title, String text, int company, List<String> lines) {
        eventSeq++;
        StringBuilder nb = new StringBuilder();
        for (String n : newlyBankrupt) nb.append(nb.length() > 0 ? ", " : "").append(n);
        eventBankrupt = nb.toString();
        newlyBankrupt.clear();
        eventKind = kind;
        eventTitle = title;
        eventText = text;
        eventCompany = company;
        eventLines = lines;
    }

    // ------------------------------------------------------------------ Ansicht für ein Tablet

    /**
     * Baut die Ansicht für ein bestimmtes Tablet. Handkarten anderer Tablets werden nie mitgeschickt.
     * Im geheimen Modus auch keine Bestände/Geld anderer Spieler und keine privaten Protokollzeilen.
     */
    public JSONObject view(String device) throws JSONException {
        boolean over = isOver();
        boolean secret = cfg.secrecy > 0 && !over;
        JSONObject v = new JSONObject();
        v.put("phase", phase);
        v.put("played", played);
        v.put("limit", cfg.cardLimit);
        v.put("deck", deck.size());
        v.put("turnNo", turnNo);
        v.put("current", currentPlayer().id);
        v.put("secrecy", cfg.secrecy);
        v.put("maxBuy", cfg.maxBuy);
        v.put("boughtThisTurn", boughtThisTurn);
        v.put("tradesThisTurn", tradesThisTurn);
        JSONArray ds = new JSONArray();
        for (Debt d : debts) {
            Player dp = player(d.playerId);
            boolean own = dp.device.equals(device);
            JSONObject o = new JSONObject();
            o.put("pid", d.playerId);
            o.put("own", own);
            o.put("name", own || cfg.secrecy == 0 ? dp.name : "Ein Spieler");
            if (own) {
                o.put("company", d.firstLocked());
                JSONArray lk = new JSONArray();
                for (int i = 0; i < 4; i++) lk.put(d.locked[i]);
                o.put("locked", lk);
                o.put("owed", d.owed);
                o.put("why", d.why);
            }
            ds.put(o);
        }
        v.put("debts", ds);
        v.put("revealPct", revealPct);
        v.put("revealSeq", revealSeq);
        JSONArray n = new JSONArray();
        JSONArray pr = new JSONArray();
        JSONArray lp = new JSONArray();
        JSONArray bk = new JSONArray();
        for (int i = 0; i < 4; i++) {
            n.put(names[i]);
            pr.put(prices[i]);
            lp.put(lastPrices[i]);
            bk.put(secret || cfg.bankShares <= 0 ? -1 : bank[i]);
        }
        v.put("names", n);
        v.put("prices", pr);
        v.put("lastPrices", lp);
        v.put("bank", bk);
        JSONArray ps = new JSONArray();
        JSONArray mine = new JSONArray();
        for (Player p : players) {
            boolean own = p.device.equals(device);
            JSONObject o = new JSONObject();
            o.put("id", p.id);
            o.put("name", p.name);
            o.put("connected", p.connected);
            o.put("handCount", p.hand.size());
            o.put("local", own);
            o.put("bot", Bot.isBot(p.device));
            o.put("bankrupt", p.bankrupt);
            JSONArray sh = new JSONArray();
            if (!secret || own) {
                o.put("cash", p.cash);
                for (int i = 0; i < 4; i++) sh.put(p.shares[i]);
                o.put("wealth", p.wealth(prices));
                o.put("hidden", false);
            } else if (snapShares.containsKey(p.id)) {
                int[] ss = snapShares.get(p.id);
                o.put("cash", snapCash.get(p.id));
                for (int i = 0; i < 4; i++) sh.put(ss[i]);
                o.put("wealth", -1);
                o.put("hidden", false);
                o.put("snapPct", revealPct);
            } else {
                o.put("cash", -1);
                for (int i = 0; i < 4; i++) sh.put(-1);
                o.put("wealth", -1);
                o.put("hidden", true);
            }
            o.put("shares", sh);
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
        // Zwischenstand (teilweise geheim) – für die Anzeige als Tabelle
        if (revealPct > 0) {
            JSONArray snap = new JSONArray();
            for (Player p : players) {
                if (!snapShares.containsKey(p.id)) continue;
                JSONObject o = new JSONObject();
                o.put("name", p.name);
                o.put("cash", snapCash.get(p.id));
                JSONArray sh = new JSONArray();
                for (int x : snapShares.get(p.id)) sh.put(x);
                o.put("shares", sh);
                snap.put(o);
            }
            v.put("snapshot", snap);
        }
        JSONArray lg = new JSONArray();
        List<String> vis = new ArrayList<>();
        for (String e : log) {
            String t = visible(e, device);
            if (t != null) vis.add(t);
        }
        int max = over ? vis.size() : 60;
        for (int i = Math.max(0, vis.size() - max); i < vis.size(); i++) lg.put(vis.get(i));
        v.put("log", lg);
        if (over) {
            // Verlauf erst am Spielende (sonst würde er geheime Bestände verraten)
            JSONArray hist = new JSONArray();
            for (int k = 0; k < history.size(); k++) {
                JSONObject h = new JSONObject();
                JSONArray pl = new JSONArray();
                for (int[] r : history.get(k)) {
                    JSONArray x = new JSONArray();
                    for (int val : r) x.put(val);
                    pl.put(x);
                }
                h.put("p", pl);
                JSONArray pz = new JSONArray();
                for (int val : priceHistory.get(k)) pz.put(val);
                h.put("prices", pz);
                hist.put(h);
            }
            v.put("history", hist);
        }
        JSONObject ev = new JSONObject();
        ev.put("seq", eventSeq);
        ev.put("kind", eventKind);
        ev.put("title", eventTitle);
        ev.put("text", eventText);
        ev.put("company", eventCompany);
        ev.put("bankrupt", eventBankrupt);
        JSONArray el = new JSONArray();
        for (String e : eventLines) {
            String t = visible(e, device);
            if (t != null) el.put(t);
        }
        ev.put("lines", el);
        v.put("event", ev);
        return v;
    }
}
