package de.bb6.staedtereise.game;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Random;

/** Computer-Mitspieler. Stufe 1 = gemütlich, Stufe 2 = schlau. */
public final class Ai {
    private Ai() {
    }

    public static final String[] LEVEL_NAME = {"Mensch", "gemütlich", "schlau"};

    private static final Random RND = new Random();

    /** Führt einen Schritt des Computers aus (würfeln/fliegen oder ziehen). */
    public static void act(Engine e) throws Engine.RuleException {
        Engine.Player p = e.currentPlayer();
        Board b = e.board;
        int level = Math.max(1, p.bot);
        if (Engine.QUIZ.equals(e.phase)) {
            int right = e.quizCorrectChoice();
            int chance = level >= 2 ? 85 : 60;
            int choice = right;
            if (RND.nextInt(100) >= chance) choice = (right + 1 + RND.nextInt(3)) % 4;
            e.answer(p.id, choice);
            return;
        }
        if (Engine.ROLL.equals(e.phase)) {
            if (e.canFly(p)) {
                int goal = goal(e, p, level);
                int[] dGoal = b.distances(goal);
                int best = -1;
                for (int c = 0; c < b.cityCount; c++) {
                    if (!b.airport[c] || c == p.pos) continue;
                    if (best < 0 || dGoal[c] < dGoal[best]) best = c;
                }
                // Fliegen lohnt, wenn es mehr spart als ein Wurf bringt
                int need = level >= 2 ? 4 : 12;
                if (best >= 0 && dGoal[best] + need < dGoal[p.pos]) {
                    e.fly(p.id, best);
                    return;
                }
            }
            e.roll(p.id);
            return;
        }
        Map<Integer, int[]> reach = e.reach();
        if (reach.isEmpty()) return;
        List<Integer> options = new ArrayList<>(reach.keySet());
        if (level == 1 && RND.nextInt(100) < 25) {
            e.move(p.id, options.get(RND.nextInt(options.size())));
            return;
        }
        // Erst prüfen: Kann ich ein offenes Ziel (oder am Ende mein Zuhause) direkt erreichen?
        for (int n : options) {
            if (isOpenTarget(p, n) || (n == p.home && p.allVisited())) {
                e.move(p.id, n);
                return;
            }
        }
        int goal = goal(e, p, level);
        int[] d = b.distances(goal);
        int best = options.get(0);
        for (int n : options) if (d[n] < d[best]) best = n;
        e.move(p.id, best);
    }

    private static boolean isOpenTarget(Engine.Player p, int node) {
        for (int k = 0; k < p.targets.length; k++) if (p.targets[k] == node && !p.visited[k]) return true;
        return false;
    }

    /** Nächstes Ziel: gemütlich = nächstgelegenes, schlau = erstes Ziel der kürzesten Rundreise. */
    static int goal(Engine e, Engine.Player p, int level) {
        List<Integer> open = new ArrayList<>();
        for (int k = 0; k < p.targets.length; k++) if (!p.visited[k]) open.add(p.targets[k]);
        if (open.isEmpty()) return p.home;
        Board b = e.board;
        int[] dHere = b.distances(p.pos);
        if (level < 2 || open.size() == 1) {
            int best = open.get(0);
            for (int t : open) if (dHere[t] < dHere[best]) best = t;
            return best;
        }
        // Entfernungen zwischen allen offenen Zielen und dem Zuhause
        int n = open.size();
        int[][] d = new int[n][];
        for (int i = 0; i < n; i++) d[i] = b.distances(open.get(i));
        int[] order = new int[n];
        boolean[] used = new boolean[n];
        int[] bestFirst = {-1};
        int[] bestLen = {Integer.MAX_VALUE};
        search(open, d, dHere, p.home, order, used, 0, 0, bestFirst, bestLen);
        return open.get(bestFirst[0]);
    }

    private static void search(List<Integer> open, int[][] d, int[] dHere, int home, int[] order, boolean[] used,
                               int depth, int len, int[] bestFirst, int[] bestLen) {
        int n = open.size();
        if (len >= bestLen[0]) return;
        if (depth == n) {
            int total = len + d[order[n - 1]][home];
            if (total < bestLen[0]) {
                bestLen[0] = total;
                bestFirst[0] = order[0];
            }
            return;
        }
        for (int i = 0; i < n; i++) {
            if (used[i]) continue;
            used[i] = true;
            order[depth] = i;
            int step = depth == 0 ? dHere[open.get(i)] : d[order[depth - 1]][open.get(i)];
            search(open, d, dHere, home, order, used, depth + 1, len + step, bestFirst, bestLen);
            used[i] = false;
        }
    }
}
