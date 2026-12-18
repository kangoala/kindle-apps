package de.bb6.viehmarkt.game;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;

/** Einfache Computer-Mitspieler (nur beim Spiel an einem Tablet). */
public final class Ai {
    private Ai() {
    }

    /** Eine Aktion, wie sie auch ein Mensch auslösen würde. */
    public static final class Move {
        public final String a;
        public final int v;
        public final String cards;

        public Move(String a, int v, String cards) {
            this.a = a;
            this.v = v;
            this.cards = cards;
        }
    }

    /** Ein Schritt der Computer-Spieler: wer was tut, oder „noch warten“. */
    public static final class Step {
        public final int p;
        public final Move m;

        Step(int p, Move m) {
            this.p = p;
            this.m = m;
        }

        public boolean isWait() {
            return m == null;
        }
    }

    /**
     * Nächster Schritt eines Computer-Spielers, oder null, wenn kein Computer etwas tun muss.
     * Ein Step mit m == null heißt: Computer-Versteigerer wartet noch auf Gebote.
     *
     * @param msSinceBid Millisekunden seit dem letzten Gebot (bzw. Beginn der Versteigerung)
     */
    public static Step next(Game g, Random r, long msSinceBid) {
        if (g.phase == Game.OVER) return null;
        if (g.phase == Game.AUCTION) {
            List<Integer> order = new ArrayList<>();
            for (int p = 0; p < g.n; p++) if (g.cpu[p] && p != g.current) order.add(p);
            Collections.shuffle(order, r);
            for (int p : order) {
                Move m = decide(g, p, r);
                if (m != null) return new Step(p, m);
            }
            if (!g.cpu[g.current]) return null;
            boolean humans = false;
            for (int p = 0; p < g.n; p++) if (!g.cpu[p] && p != g.current) humans = true;
            if (g.cdActive) return new Step(g.current, null); // Countdown läuft, Zuschlag kommt automatisch
            long wait = humans ? 2500 : 1000;
            if (msSinceBid >= wait) return new Step(g.current, new Move("countdown", 0, null));
            return new Step(g.current, null);
        }
        int a = g.actor();
        if (a < 0 || !g.cpu[a]) return null;
        Move m = decide(g, a, r);
        return m == null ? null : new Step(a, m);
    }

    /** Wie viel Taler ist Spieler p dieses Tier wert? (je nach Stärke anders eingeschätzt) */
    static int worth(Game g, int p, int type) {
        boolean smart = g.level[p] >= 2;
        int have = g.animals[p][type];
        double f = smart ? 0.14 + 0.08 * have : 0.10 + 0.06 * have;
        // Schlau: Hat jemand anders schon 3, lohnt es sich, dazwischenzugehen.
        if (smart) for (int o = 0; o < g.n; o++) if (o != p && g.animals[o][type] == 3) f += 0.06;
        int w = (int) (Game.VALUE[type] * f);
        int money = g.total(p);
        int cap = have >= 2 ? money : (int) (money * (smart ? 0.7 : 0.5));
        return Math.max(10, Math.min(cap, w));
    }

    private static boolean smart(Game g, int p) {
        return g.level[p] >= 2;
    }

    /** Was will Computer-Spieler p jetzt tun? null = nichts (abwarten). */
    public static Move decide(Game g, int p, Random r) {
        switch (g.phase) {
            case Game.CHOOSE:
                if (p != g.current) return null;
                return choose(g, p, r);
            case Game.AUCTION:
                if (p == g.current || p == g.highBidder) return null;
                int w = worth(g, p, g.card);
                double noise = smart(g, p) ? 0.3 : 0.6;
                w = w + (int) (w * (r.nextDouble() * noise - noise / 2));
                int step = Math.max(10, (int) (w * 0.12 * r.nextDouble()) / 10 * 10);
                int next = g.highBid + step;
                if (next > w) next = g.highBid + 10;
                if (next <= w && next <= g.total(p)) return new Move("bid", next, null);
                return null;
            case Game.DECIDE:
                if (p != g.current) return null;
                boolean buy = g.total(p) >= g.highBid && g.highBid < worth(g, p, g.card) * 0.9
                        && (smart(g, p) || r.nextInt(3) == 0);
                return new Move(buy ? "buy" : "sell", 0, null);
            case Game.PAY:
                if (p != g.payer) return null;
                return new Move("pay", 0, Game.join(pick(g.money[p], g.amount)));
            case Game.OFFER: {
                if (p != g.current) return null;
                double spread = smart(g, p) ? 0.6 : 1.0;
                int target = (int) (worth(g, p, g.tradeType) * g.tradeCount * (1.0 - spread / 2 + r.nextDouble() * spread));
                return new Move("offer", 0, Game.join(near(g.money[p], target, r)));
            }
            case Game.RESPOND: {
                if (p != g.tradeOpp) return null;
                if (g.total(p) == 0) return new Move("accept", 0, null);
                int own = worth(g, p, g.tradeType) * g.tradeCount;
                int target;
                if (smart(g, p)) {
                    // Schlau: schätzt das verdeckte Angebot über die Kartenzahl
                    int guess = g.offerA.size() * 30;
                    if (guess > own * 1.3 && g.animals[p][g.tradeType] == 1) return new Move("accept", 0, null);
                    target = (int) Math.max(own * (0.7 + r.nextDouble() * 0.4), Math.min(guess * 1.1, own * 1.5));
                } else {
                    if (g.animals[p][g.tradeType] == 1 && g.offerA.size() >= 3 && r.nextInt(3) == 0)
                        return new Move("accept", 0, null);
                    target = (int) (own * (0.4 + r.nextDouble() * 0.9));
                }
                return new Move("counter", 0, Game.join(near(g.money[p], target, r)));
            }
            default:
                return null;
        }
    }

    private static Move choose(Game g, int p, Random r) {
        int bestOpp = -1, bestType = -1, bestScore = -1;
        for (int o = 0; o < g.n; o++) {
            for (int t : g.types) {
                if (!g.canTrade(p, o, t)) continue;
                int s = smart(g, p)
                        ? g.animals[p][t] * 1000 + Game.VALUE[t] - g.money[o].size() * 20 + r.nextInt(50)
                        : r.nextInt(1000);
                if (s > bestScore) {
                    bestScore = s;
                    bestOpp = o;
                    bestType = t;
                }
            }
        }
        boolean wantTrade = bestOpp >= 0 && (g.deck.isEmpty()
                || (smart(g, p) ? g.animals[p][bestType] >= 2 && g.total(p) >= 60 && r.nextInt(3) == 0
                : r.nextInt(6) == 0));
        if (wantTrade) return new Move("challenge", bestOpp * 100 + bestType, null);
        if (!g.deck.isEmpty()) return new Move("auction", 0, null);
        return null;
    }

    /** Geldkarten mit Summe >= amount, möglichst wenig Überzahlung, dann möglichst wenige Karten. */
    public static List<Integer> pick(List<Integer> money, int amount) {
        List<Integer> cards = new ArrayList<>();
        for (int v : money) if (v > 0) cards.add(v);
        int total = 0;
        for (int v : cards) total += v;
        if (amount <= 0) return new ArrayList<>();
        if (total < amount) return cards;
        int m = total / 10;
        int goal = (amount + 9) / 10;
        for (int s = goal; s <= m; s++) {
            List<Integer> res = subsetFor(cards, s * 10);
            if (res != null) return res;
        }
        return cards;
    }

    /** Findet eine Teilmenge mit genau dieser Summe (mit wenigen Karten), sonst null. */
    private static List<Integer> subsetFor(List<Integer> cards, int sum) {
        List<Integer> sorted = new ArrayList<>(cards);
        Collections.sort(sorted, Collections.<Integer>reverseOrder());
        int m = sum / 10;
        int[] best = new int[m + 1];
        java.util.Arrays.fill(best, Integer.MAX_VALUE);
        best[0] = 0;
        int[][] choice = new int[sorted.size()][m + 1];
        for (int i = 0; i < sorted.size(); i++) {
            int c = sorted.get(i) / 10;
            for (int s = m; s >= c; s--) {
                if (best[s - c] != Integer.MAX_VALUE && best[s - c] + 1 < best[s]) {
                    best[s] = best[s - c] + 1;
                    choice[i][s] = 1;
                }
            }
        }
        if (best[m] == Integer.MAX_VALUE) return null;
        // Rückwärts rekonstruieren
        List<Integer> res = new ArrayList<>();
        int s = m;
        for (int i = sorted.size() - 1; i >= 0 && s > 0; i--) {
            if (choice[i][s] == 1) {
                res.add(sorted.get(i));
                s -= sorted.get(i) / 10;
            }
        }
        if (s != 0) return null;
        return res;
    }

    /** Geldkarten mit einer Summe möglichst nah an target (nicht darüber, wenn es geht); dazu ab und zu eine 0 zum Bluffen. */
    static List<Integer> near(List<Integer> money, int target, Random r) {
        List<Integer> res = new ArrayList<>();
        List<Integer> pos = new ArrayList<>();
        boolean hasZero = false;
        for (int v : money) {
            if (v > 0) pos.add(v);
            else hasZero = true;
        }
        Collections.sort(pos, Collections.<Integer>reverseOrder());
        int s = 0;
        for (int v : pos) {
            if (s + v <= target) {
                res.add(v);
                s += v;
            }
        }
        if (res.isEmpty() && !pos.isEmpty() && target > 0) res.add(pos.get(pos.size() - 1));
        if (hasZero && (res.isEmpty() || r.nextInt(3) == 0)) res.add(0);
        if (res.isEmpty() && !money.isEmpty()) res.add(money.get(0));
        return res;
    }
}
