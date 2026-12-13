package de.bb6.grips.game;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Random;

/**
 * Computer-Mitspieler. Stufe 1 = leicht, 2 = mittel, 3 = schwer (Trefferquote).
 * Kennt kein Android; wird vom Tablet ausgeführt, das den echten Spielstand hat.
 */
public final class BotBrain {

    public static final String[] LEVEL_NAME = {"Mensch", "Computer leicht", "Computer mittel", "Computer schwer"};
    /** Wahrscheinlichkeit für eine richtige Antwort je Stufe. */
    public static final double[] HIT = {0, 0.5, 0.7, 0.85};

    private BotBrain() {
    }

    /** Welcher Computer-Spieler muss gerade handeln? -1 = keiner. */
    public static int actor(Game g) {
        if (g == null || g.phase == Game.OVER) return -1;
        int who = g.phase == Game.CHOOSE_CAT && g.chooser >= 0 ? g.chooser : g.current;
        return g.isBot(who) ? who : -1;
    }

    /** Wie lange der Computer „überlegt“ (ms), damit man zuschauen kann. */
    public static int delay(Game g) {
        switch (g.phase) {
            case Game.ROLL:
                return 900;
            case Game.MOVE:
                return 1300;
            case Game.CHOOSE_CAT:
                return 1500;
            case Game.QUESTION:
                return g.qRevealed ? 1500 : 3500;
            default:
                return 3000;
        }
    }

    /** Nächster Schritt: {Aktion, Wert}. null = nichts zu tun. */
    public static Object[] next(Game g, Random r) {
        int p = actor(g);
        if (p < 0) return null;
        int level = g.bot[p];
        switch (g.phase) {
            case Game.ROLL:
                return new Object[]{"roll", -1};
            case Game.MOVE:
                return new Object[]{"move", pickMove(g, p, r)};
            case Game.CHOOSE_CAT:
                return new Object[]{"cat", r.nextInt(Questions.CATS)};
            case Game.QUESTION: {
                boolean right = r.nextDouble() < HIT[level];
                if (g.choice) {
                    int a = g.qRight;
                    if (!right || a < 0) {
                        List<Integer> wrong = new ArrayList<>();
                        for (int i = 0; i < g.qOpts.length; i++) if (i != g.qRight) wrong.add(i);
                        a = wrong.get(r.nextInt(wrong.size()));
                    }
                    return new Object[]{"answer", a};
                }
                if (!g.qRevealed) return new Object[]{"reveal", -1};
                return new Object[]{"judge", right ? 1 : 0};
            }
            case Game.RESULT:
                return new Object[]{"done", -1};
            default:
                return null;
        }
    }

    /** Zieht möglichst nah an ein Wissensfeld, das noch fehlt (oder in die Mitte zum Finale). */
    private static int pickMove(Game g, int p, Random r) {
        List<Integer> goals = new ArrayList<>();
        if (g.readyForFinal(p) && g.finale) {
            goals.add(Board.CENTER_ID);
        } else {
            for (int c = 0; c < Questions.CATS; c++) if (!g.hasStone(p, c)) goals.add(Board.stoneField(c));
        }
        int[] dist = distances(goals);
        int best = -1, bestD = Integer.MAX_VALUE;
        List<Integer> t = new ArrayList<>(g.targets());
        java.util.Collections.shuffle(t, r);
        for (int f : t) {
            int d = dist[f] * 2;
            if (Board.type[f] == Board.AGAIN) d -= 1; // Glücksfeld ist ein kleiner Bonus
            if (d < bestD) {
                bestD = d;
                best = f;
            }
        }
        return best;
    }

    private static int[] distances(List<Integer> from) {
        int[] d = new int[Board.SIZE];
        Arrays.fill(d, 999);
        List<Integer> q = new ArrayList<>();
        for (int f : from) {
            d[f] = 0;
            q.add(f);
        }
        for (int i = 0; i < q.size(); i++) {
            int f = q.get(i);
            for (int n : Board.adj[f]) {
                if (d[n] > d[f] + 1) {
                    d[n] = d[f] + 1;
                    q.add(n);
                }
            }
        }
        return d;
    }
}
