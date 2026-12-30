package de.bb6.kreuzwuerfel.game;

import java.util.List;
import java.util.Random;

/** Computer-Mitspieler: „gemütlich“ schaut nur auf übersprungene Felder, „schlau“ schätzt den Wert des ganzen Blatts. */
public final class Ai {
    private Ai() {
    }

    /** Lässt den nächsten wartenden Computer handeln. @return true, wenn einer gehandelt hat. */
    public static boolean step(Game g, Random r) {
        for (int i = 0; i < g.n; i++) {
            int p = (g.current + i) % g.n;
            if (!g.cpu[p] || !g.mustAct(p)) continue;
            return g.act(p, action(g), decide(g, p, r)) == null;
        }
        return false;
    }

    public static String action(Game g) {
        return g.phase == Game.ROLL ? "roll" : g.phase == Game.WHITE ? "white" : "color";
    }

    public static int decide(Game g, int p, Random r) {
        if (g.phase == Game.ROLL) return Sheet.PASS;
        List<Integer> moves = g.moves(p);
        boolean smart = g.level[p] != 1;
        int best = Sheet.PASS;
        double bestV = smart ? passValue(g, p) : easyLimit(g, p) + r.nextDouble();
        for (int m : moves) {
            double v = smart ? gain(g, p, m) : skipped(g.sheets[p], m) + 1.5 * r.nextDouble();
            if (smart ? v > bestV : v < bestV) {
                bestV = v;
                best = m;
            }
        }
        return best;
    }

    // ---- gemütlich: höchstens so viele Felder überspringen
    private static double easyLimit(Game g, int p) {
        if (g.phase == Game.WHITE) return p == g.current ? 3 : 2;
        return g.passIsMiss() ? 6 : 2;
    }

    private static int skipped(Sheet s, int m) {
        return Sheet.second(m) ? 0 : Sheet.col(m) - s.right(Sheet.row(m)) - 1;
    }

    // ---- schlau
    private static double passValue(Game g, int p) {
        if (g.phase == Game.COLOR) return g.passIsMiss() ? (g.sheets[p].miss == 3 ? -12 : -6) : 0;
        if (p != g.current) return 0;
        // Aktiv, weiße Summe: Wer hier passt, braucht gleich einen guten Farbwurf
        double best = -6;
        Sheet s = g.sheets[p];
        for (int r = 0; r < 4; r++) {
            for (int c = 0; c < Board.COLS; c++) {
                int k = g.board.color[r][c];
                if (g.diceOut[k]) continue;
                int num = g.board.num[r][c];
                if (num != g.dice[0] + g.dice[2 + k] && num != g.dice[1] + g.dice[2 + k]) continue;
                for (int m = r * 100 + c; m < 2000; m += Sheet.SECOND)
                    if (s.canCross(m, g.closed, g.lockAfter6)) best = Math.max(best, gain(g, p, m));
            }
        }
        return Math.min(0, best);
    }

    private static double gain(Game g, int p, int move) {
        Sheet a = g.sheets[p], b = a.copy();
        b.cross(move);
        double v = value(g, b) - value(g, a);
        if (Sheet.col(move) == Board.COLS - 1 && g.closedCount() + 1 >= (g.threeRows ? 3 : 2)) {
            // Diese Reihe beendet das Spiel: nur gern, wenn man vorne liegt
            int other = Integer.MIN_VALUE;
            for (int i = 0; i < g.n; i++) if (i != p) other = Math.max(other, g.sheets[i].score());
            v += b.score() > other ? 30 : -30;
        }
        return v;
    }

    /** Punkte jetzt plus geschätzte Punkte für das, was in jeder Reihe noch gehen kann. */
    private static double value(Game g, Sheet s) {
        double sum = 0;
        for (int r = 0; r < 4; r++) {
            int c = s.crosses(r);
            if (g.closed[r] || s.lock[r]) {
                sum += tri(c);
                continue;
            }
            double chance = 0;
            int right = s.right(r);
            for (int k = right + 1; k < Board.COLS; k++) {
                double w = (6 - Math.abs(7 - g.board.num[r][k])) / 6.0;
                chance += (0.2 + 0.8 * w) * (g.board.twice[r][k] ? 2 : g.board.hasTwin(k) ? 1.2 : 1);
            }
            if (right >= 0 && g.board.hasTwin(right) && !s.x2[r][right]) chance += 0.3;
            sum += tri(Math.min(Board.MAX_COUNT, c + chance * 0.6));
        }
        return sum + tri(s.stepCrosses()) * 1.2;
    }

    private static double tri(double x) {
        return x * (x + 1) / 2;
    }
}
