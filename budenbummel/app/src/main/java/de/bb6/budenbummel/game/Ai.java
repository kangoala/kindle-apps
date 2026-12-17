package de.bb6.budenbummel.game;

import java.util.Random;

/**
 * Computer-Mitspieler. Liefert die nächste Aktion als Paar {Aktion, Wert}.
 * „gemütlich“ entscheidet oft aus dem Bauch, „schlau“ rechnet ein bisschen.
 */
public final class Ai {
    private Ai() {
    }

    private static final Random RND = new Random();

    /** Aktion: "roll", "buy" (v=1 ja, 0 nein), "card", "choose" (v=Feld), "done" – oder null. */
    public static Object[] next(Game g) {
        int p = g.current;
        switch (g.phase) {
            case Game.ROLL:
                return new Object[]{"roll", -1};
            case Game.CARD:
                return new Object[]{"card", -1};
            case Game.DONE:
                return new Object[]{"done", -1};
            case Game.BUY:
                return new Object[]{"buy", wantsBuy(g, p, g.pos[p]) ? 1 : 0};
            case Game.CHOOSE:
                return new Object[]{"choose", bestTarget(g, p)};
            default:
                return null;
        }
    }

    static boolean wantsBuy(Game g, int p, int f) {
        int price = Board.price(f);
        if (g.aiLevel == 0) return RND.nextInt(10) < 7;
        int[] s = Board.stallsOf(Board.GROUP[f]);
        int other = s[0] == f ? s[1] : s[0];
        if (g.owner[other] == p) return true;            // macht das Paar voll: doppelte Miete
        return g.money[p] - price >= 4;                   // etwas Reserve behalten
    }

    static int bestTarget(Game g, int p) {
        if (g.aiLevel == 0) return g.targets.get(RND.nextInt(g.targets.size()));
        int best = g.targets.get(0);
        int bestScore = Integer.MIN_VALUE;
        for (int f : g.targets) {
            int sc;
            int o = g.owner[f];
            int[] s = Board.stallsOf(Board.GROUP[f]);
            int other = s[0] == f ? s[1] : s[0];
            if (o < 0) {
                sc = 10 + Board.price(f) * 2 + (g.owner[other] == p ? 20 : 0);
                if (g.owner[other] >= 0 && g.owner[other] != p) sc += 3; // dem anderen das Paar verderben
            } else if (o == p) {
                sc = 5;
            } else {
                boolean both = g.owner[other] == o;
                sc = -Board.price(f) * (both ? 2 : 1);
            }
            if (sc > bestScore) {
                bestScore = sc;
                best = f;
            }
        }
        return best;
    }

    /** Führt die Aktion direkt am Spiel aus (für ein Tablet und Tests). */
    public static boolean apply(Game g, Object[] a) {
        if (a == null) return false;
        return g.act((String) a[0], (Integer) a[1]);
    }
}
