package de.bb6.irrgarten.game;

import java.util.Random;

/** Ein einfacher Computer-Mitspieler: probiert alle Einschübe aus und nimmt den besten. */
public final class Ai {
    private Ai() {
    }

    public static final class Plan {
        public int rotations; // wie oft die übrige Platte gedreht wird
        public int slot;      // wo sie eingeschoben wird
        public int cell;      // wohin die Figur danach zieht (nach dem Schieben berechnet)
    }

    /** Plant den Schub für den Spieler, der dran ist. */
    public static Plan plan(Game g, Random rnd, boolean strong) {
        if (!strong && rnd.nextInt(2) == 0) {
            // gemütlicher Computer: jeder zweite Schub ist zufällig
            Plan p = new Plan();
            p.rotations = rnd.nextInt(4);
            do {
                p.slot = rnd.nextInt(12);
            } while (p.slot == g.blockedSlot());
            return p;
        }
        Plan best = null;
        int bestScore = Integer.MIN_VALUE;
        int startSlot = rnd.nextInt(12);
        for (int r = 0; r < 4; r++) {
            for (int s0 = 0; s0 < 12; s0++) {
                int s = (s0 + startSlot) % 12;
                if (s == g.blockedSlot()) continue;
                Game c = g.copy();
                for (int k = 0; k < r; k++) c.rotateSpare();
                if (!c.push(s)) continue;
                int score = score(c) * 10 + rnd.nextInt(10);
                if (score > bestScore) {
                    bestScore = score;
                    best = new Plan();
                    best.rotations = r;
                    best.slot = s;
                }
            }
        }
        return best;
    }

    /** Wertet die Lage nach dem Schieben aus: Ziel erreichbar = sehr gut, sonst möglichst nah dran. */
    private static int score(Game c) {
        int goal = goalCell(c);
        boolean[] reach = c.reachable();
        if (goal < 0) {
            int n = 0;
            for (boolean b : reach) if (b) n++;
            return n; // Ziel liegt auf der übrigen Platte: möglichst viel Bewegungsfreiheit
        }
        if (reach[goal]) return 1000;
        return 100 - minDistance(reach, goal) * 5;
    }

    /** Wohin soll die Figur ziehen? (nach dem Schieben aufrufen) */
    public static int moveTarget(Game g) {
        int goal = goalCell(g);
        boolean[] reach = g.reachable();
        if (goal >= 0 && reach[goal]) return goal;
        if (goal < 0) return g.pos[g.current];
        int best = g.pos[g.current], bd = Integer.MAX_VALUE;
        for (int c = 0; c < Game.CELLS; c++) {
            if (!reach[c]) continue;
            int d = dist(c, goal);
            if (d < bd) {
                bd = d;
                best = c;
            }
        }
        return best;
    }

    private static int goalCell(Game g) {
        int t = g.target(g.current);
        if (t == -2) return Game.HOME[g.current];
        if (t < 0) return -1;
        return g.cellOf(t);
    }

    private static int minDistance(boolean[] reach, int goal) {
        int bd = 99;
        for (int c = 0; c < Game.CELLS; c++) if (reach[c]) bd = Math.min(bd, dist(c, goal));
        return bd;
    }

    private static int dist(int a, int b) {
        return Math.abs(Game.row(a) - Game.row(b)) + Math.abs(Game.col(a) - Game.col(b));
    }
}
