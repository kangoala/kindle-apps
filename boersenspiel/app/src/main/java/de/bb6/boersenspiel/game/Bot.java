package de.bb6.boersenspiel.game;

import java.util.Random;

/**
 * Computer-Mitspieler. Läuft nur auf dem Gastgeber-Tablet direkt auf der Spiel-Engine.
 * Er benutzt nur, was ein Mensch an seiner Stelle auch wüsste: Kurse, eigene Karten und eigene
 * Bestände – fremde Bestände nur im offenen Modus.
 *
 * Gerätekennung eines Computer-Spielers: "bot:s:<n>" (schlau) oder "bot:g:<n>" (gemütlich).
 */
public final class Bot {

    private Bot() {
    }

    /** Für Tests: wie oft der Computer einen ungültigen Zug versucht hat. */
    public static int fallbacks = 0;
    public static String lastFallback = "";

    public static boolean isBot(String device) {
        return device != null && device.startsWith("bot:");
    }

    public static boolean isSmart(String device) {
        return device != null && device.startsWith("bot:s:");
    }

    public static String device(boolean smart, int n) {
        return "bot:" + (smart ? "s" : "g") + ":" + n;
    }

    /** Welcher Computer-Spieler muss gerade etwas tun? -1 = keiner. */
    public static int whoMustAct(GameEngine e) {
        if (e.isOver()) return -1;
        if (!e.debts.isEmpty()) {
            GameEngine.Player d = e.player(e.debts.get(0).playerId);
            return isBot(d.device) ? d.id : -1;
        }
        GameEngine.Player p = e.currentPlayer();
        return isBot(p.device) ? p.id : -1;
    }

    /** Führt genau einen Schritt für den Computer-Spieler aus. Gibt false zurück, wenn nichts zu tun war. */
    public static boolean step(GameEngine e, int pid, Random rnd) {
        GameEngine.Player p = e.player(pid);
        if (p == null || !isBot(p.device) || e.isOver()) return false;
        boolean smart = isSmart(p.device);
        try {
            if (!e.debts.isEmpty()) {
                GameEngine.Debt d = e.debts.get(0);
                if (d.playerId != pid) return false;
                settle(e, p, d);
                return true;
            }
            if (e.currentPlayer().id != pid) return false;
            switch (e.phase) {
                case GameEngine.PHASE_RISK:
                    e.revealRisk(pid);
                    return true;
                case GameEngine.PHASE_DECIDE:
                    if (wantsToTrade(e, p, smart, rnd)) e.skip(pid);
                    else e.draw(pid);
                    return true;
                case GameEngine.PHASE_CHOOSE:
                    if (p.hand.isEmpty()) {
                        e.endTurn(pid);
                        return true;
                    }
                    Choice c = bestPlay(e, p, smart, rnd);
                    e.playCard(pid, c.card.id, c.target);
                    return true;
                case GameEngine.PHASE_TRADE:
                    if (e.tradesThisTurn == 0) {
                        trade(e, p, smart, rnd);
                        if (e.tradesThisTurn > 0) return true; // Ende im nächsten Schritt, damit man es sieht
                    }
                    e.endTurn(pid);
                    return true;
                default:
                    return false;
            }
        } catch (GameEngine.RuleException ex) {
            fallbacks++;
            lastFallback = e.phase + ": " + ex.getMessage();
            // Sicherheitsnetz: Zug irgendwie zu Ende bringen
            try {
                if (GameEngine.PHASE_TRADE.equals(e.phase)) e.endTurn(pid);
                else if (GameEngine.PHASE_CHOOSE.equals(e.phase) && !p.hand.isEmpty()) {
                    Card c = p.hand.get(0);
                    e.playCard(pid, c.id, c.needsTarget() ? (c.c + 1) % 4 : -1);
                } else if (GameEngine.PHASE_DECIDE.equals(e.phase)) e.draw(pid);
                else if (!e.debts.isEmpty()) e.giveBack(pid);
            } catch (GameEngine.RuleException ignored) {
            }
            return true;
        }
    }

    // ------------------------------------------------------------------ Karten bewerten

    static final class Choice {
        Card card;
        int target;
        double score;
    }

    /** Wertänderung je Aktie, wenn der Kurs von old auf np gesetzt wird (inkl. Ausschüttung/Nachschuss). */
    static int delta(int old, int np) {
        if (np < GameEngine.MIN_PRICE) return GameEngine.MIN_PRICE - old - GameEngine.PENALTY;
        return np - old; // über 250: der Überschuss wird ausgeschüttet, zählt also voll
    }

    /** Kursänderungen je Firma (pro Aktie), wenn die Karte mit diesem Ziel gespielt wird. */
    static int[] effect(int[] prices, Card card, int target) {
        int[] d = new int[4];
        switch (card.type) {
            case Card.KURS:
                d[card.c] = delta(prices[card.c], prices[card.c] + card.a);
                if (target >= 0 && target != card.c) d[target] = delta(prices[target], prices[target] + card.counter());
                break;
            case Card.WAHL:
                d[target] = delta(prices[target], prices[target] + card.a);
                break;
            case Card.DOPPEL:
                d[card.c] = delta(prices[card.c], prices[card.c] * 2);
                if (target >= 0 && target != card.c) d[target] = delta(prices[target], GameEngine.half(prices[target]));
                break;
            case Card.HALB:
                d[card.c] = delta(prices[card.c], GameEngine.half(prices[card.c]));
                if (target >= 0 && target != card.c) d[target] = delta(prices[target], prices[target] * 2);
                break;
            case Card.TREND:
                d[card.c] = delta(prices[card.c], prices[card.c] + card.a);
                for (int i = 0; i < 4; i++) if (i != card.c) d[i] = delta(prices[i], prices[i] + card.counter());
                break;
            default:
                break;
        }
        return d;
    }

    static int gain(int[] shares, int[] d) {
        int g = 0;
        for (int i = 0; i < 4; i++) g += shares[i] * d[i];
        return g;
    }

    static double score(GameEngine e, GameEngine.Player p, Card card, int target, boolean smart) {
        int[] d = effect(e.prices, card, target);
        double s = gain(p.shares, d);
        if (smart && e.cfg.secrecy == 0) {
            // Im offenen Spiel: den stärksten Mitspieler möglichst nicht beschenken
            int best = Integer.MIN_VALUE;
            for (GameEngine.Player o : e.players) if (o.id != p.id) best = Math.max(best, gain(o.shares, d));
            if (best != Integer.MIN_VALUE) s -= 0.5 * best;
        }
        if (smart) {
            // Kleine Vorliebe: Firmen, von denen er nichts hat, eher nach unten bewegen (billiger einkaufen)
            for (int i = 0; i < 4; i++) if (p.shares[i] == 0) s -= 0.05 * d[i];
        }
        return s;
    }

    static Choice bestPlay(GameEngine e, GameEngine.Player p, boolean smart, Random rnd) {
        Choice best = null;
        java.util.List<Choice> ok = new java.util.ArrayList<>();
        for (Card card : p.hand) {
            for (int t = -1; t < 4; t++) {
                if (card.needsTarget() ? t < 0 : t >= 0) continue;
                if (card.needsOtherTarget() && t == card.c) continue;
                Choice c = new Choice();
                c.card = card;
                c.target = t;
                c.score = score(e, p, card, t, smart);
                if (best == null || c.score > best.score) best = c;
                if (c.score >= 0) ok.add(c);
            }
        }
        if (!smart && !ok.isEmpty() && rnd.nextInt(10) < 4) return ok.get(rnd.nextInt(ok.size()));
        return best;
    }

    private static boolean wantsToTrade(GameEngine e, GameEngine.Player p, boolean smart, Random rnd) {
        int minPrice = Integer.MAX_VALUE;
        for (int i = 0; i < 4; i++) minPrice = Math.min(minPrice, e.prices[i]);
        int held = 0;
        for (int i = 0; i < 4; i++) held += p.shares[i];
        boolean canBuy = p.cash >= minPrice;
        if (held == 0) return canBuy;
        if (p.hand.isEmpty()) return true;
        if (!smart) return rnd.nextInt(10) < (canBuy ? 3 : 1);
        double best = bestPlay(e, p, true, rnd).score;
        int wealth = p.wealth(e.prices);
        if (best <= 0) return true;
        // Viel Bargeld herumliegen lassen lohnt sich nicht
        return canBuy && p.cash > wealth * 0.45 && best < wealth * 0.08;
    }

    // ------------------------------------------------------------------ Handeln

    /** Wie gut sieht es für Firma i aus, gemessen an den eigenen Handkarten (pro Aktie)? */
    static double outlook(GameEngine e, GameEngine.Player p, int i) {
        double s = 0;
        int price = e.prices[i];
        for (Card c : p.hand) {
            switch (c.type) {
                case Card.KURS:
                    if (c.c == i && c.a > 0) s += c.a;
                    else if (c.c != i && c.a < 0) s += c.b * 0.5;
                    break;
                case Card.WAHL:
                    if (c.a > 0) s += c.a * 0.5;
                    break;
                case Card.DOPPEL:
                    if (c.c == i) s += price;
                    break;
                case Card.HALB:
                    if (c.c != i) s += price * 0.4;
                    break;
                case Card.TREND:
                    if (c.c == i && c.a > 0) s += c.a;
                    else if (c.c != i && c.a < 0) s += c.b;
                    break;
                default:
                    break;
            }
        }
        // Spielraum nach oben, Gefahr nach unten
        s += (GameEngine.MAX_PRICE - price) * 0.1;
        if (price <= 30) s -= 25;
        return s / price;
    }

    private static void trade(GameEngine e, GameEngine.Player p, boolean smart, Random rnd) throws GameEngine.RuleException {
        double[] o = new double[4];
        int bestC = 0;
        for (int i = 0; i < 4; i++) {
            o[i] = smart ? outlook(e, p, i) : rnd.nextDouble();
            if (o[i] > o[bestC]) bestC = i;
        }
        // Verkaufen: schwache Firmen abstoßen (schlau), gelegentlich zufällig (gemütlich)
        for (int i = 0; i < 4; i++) {
            if (p.shares[i] <= 0 || i == bestC) continue;
            boolean sell = smart ? o[i] < o[bestC] * 0.35 : rnd.nextInt(4) == 0;
            if (sell) e.trade(p.id, i, -p.shares[i]);
        }
        // Kaufen
        int budget = (int) (p.cash * (smart ? 0.85 : 0.5));
        int[] order = smart ? top2(o) : new int[]{bestC};
        for (int k = 0; k < order.length; k++) {
            int c = order[k];
            int part = order.length == 2 ? (k == 0 ? budget * 2 / 3 : budget - spent(budget, 2, 3)) : budget;
            int qty = Math.min(part, p.cash) / e.prices[c];
            if (e.cfg.maxBuy > 0) qty = Math.min(qty, e.cfg.maxBuy - e.boughtThisTurn);
            if (e.cfg.bankShares > 0) qty = Math.min(qty, e.bank[c]);
            if (qty > 0) e.trade(p.id, c, qty);
        }
    }

    private static int spent(int budget, int num, int den) {
        return budget * num / den;
    }

    private static int[] top2(double[] o) {
        int a = 0;
        for (int i = 1; i < 4; i++) if (o[i] > o[a]) a = i;
        int b = a == 0 ? 1 : 0;
        for (int i = 0; i < 4; i++) if (i != a && o[i] > o[b]) b = i;
        return o[b] > o[a] * 0.75 ? new int[]{a, b} : new int[]{a};
    }

    // ------------------------------------------------------------------ Notverkauf

    private static void settle(GameEngine e, GameEngine.Player p, GameEngine.Debt d) throws GameEngine.RuleException {
        // Teuerste Aktien zuerst verkaufen, bis die Schuld gedeckt ist (so wenige Aktien wie möglich)
        int[] sell = new int[4];
        int val = 0;
        while (val < d.owed) {
            int best = -1;
            for (int i = 0; i < 4; i++) {
                if (i != d.company && p.shares[i] - sell[i] > 0 && (best < 0 || e.prices[i] > e.prices[best])) best = i;
            }
            if (best < 0) break;
            sell[best]++;
            val += e.prices[best];
        }
        // Überflüssige Verkäufe wieder herausnehmen (billigste zuerst)
        for (int i = 0; i < 4; i++) {
            while (sell[i] > 0 && val - e.prices[i] >= d.owed) {
                sell[i]--;
                val -= e.prices[i];
            }
        }
        if (val >= d.owed) {
            try {
                e.settleDebt(p.id, sell);
                return;
            } catch (GameEngine.RuleException ignored) {
            }
        }
        e.giveBack(p.id);
    }
}
