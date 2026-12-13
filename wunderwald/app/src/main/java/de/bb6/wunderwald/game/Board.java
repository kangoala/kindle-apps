package de.bb6.wunderwald.game;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Das Spielbrett: ein runder Wald mit zwei Wegringen, Verbindungswegen und dem
 * Schloss in der Mitte. Koordinaten liegen im Bereich 0..1.
 */
public final class Board {
    public static final int NORMAL = 0, TREE = 1, START = 2, CASTLE = 3;

    public final List<float[]> pos = new ArrayList<>();
    public final List<Integer> type = new ArrayList<>();
    /** Baum-Nummer (0..11) eines Feldes oder -1. */
    public final List<Integer> treeIndex = new ArrayList<>();
    public final List<List<Integer>> adj = new ArrayList<>();
    /** Feld-Nummer jedes Baums. */
    public final int[] treeField;
    public final int start;
    public final int castle;

    private static final int OUTER = 40, INNER = 20;
    private static final float R_OUT = 0.43f, R_IN = 0.235f;

    public Board() {
        int[] outer = new int[OUTER];
        int[] inner = new int[INNER];
        for (int i = 0; i < OUTER; i++) outer[i] = node(polar(R_OUT, i * 360.0 / OUTER), NORMAL);
        for (int i = 0; i < OUTER; i++) link(outer[i], outer[(i + 1) % OUTER]);
        for (int j = 0; j < INNER; j++) inner[j] = node(polar(R_IN, j * 360.0 / INNER), NORMAL);
        for (int j = 0; j < INNER; j++) link(inner[j], inner[(j + 1) % INNER]);

        castle = node(new float[]{0.5f, 0.5f}, CASTLE);
        // Wege vom äußeren zum inneren Ring (bei 36°, 126°, 216°, 306°)
        int[][] spokes = {{4, 2}, {14, 7}, {24, 12}, {34, 17}};
        for (int[] s : spokes) {
            double a = s[0] * 360.0 / OUTER;
            int a1 = node(polar(R_IN + (R_OUT - R_IN) * 2 / 3f, a), NORMAL);
            int a2 = node(polar(R_IN + (R_OUT - R_IN) / 3f, a), NORMAL);
            link(outer[s[0]], a1);
            link(a1, a2);
            link(a2, inner[s[1]]);
        }
        // Wege vom inneren Ring zum Schloss (bei 0°, 90°, 180°, 270°)
        for (int j = 0; j < INNER; j += 5) {
            double a = j * 360.0 / INNER;
            int b1 = node(polar(0.165f, a), NORMAL);
            int b2 = node(polar(0.10f, a), NORMAL);
            link(inner[j], b1);
            link(b1, b2);
            link(b2, castle);
        }
        start = outer[10]; // ganz unten
        type.set(start, START);

        int[] outerTrees = {1, 7, 13, 18, 22, 27, 31, 37};
        int[] innerTrees = {3, 8, 13, 18};
        treeField = new int[outerTrees.length + innerTrees.length];
        int t = 0;
        for (int i : outerTrees) treeField[t++] = outer[i];
        for (int j : innerTrees) treeField[t++] = inner[j];
        for (int k = 0; k < treeField.length; k++) {
            type.set(treeField[k], TREE);
            treeIndex.set(treeField[k], k);
        }
    }

    public int size() {
        return pos.size();
    }

    public int trees() {
        return treeField.length;
    }

    private static float[] polar(float r, double deg) {
        double rad = Math.toRadians(deg);
        return new float[]{(float) (0.5 + r * Math.cos(rad)), (float) (0.5 + r * Math.sin(rad))};
    }

    private int node(float[] p, int t) {
        pos.add(p);
        type.add(t);
        treeIndex.add(-1);
        adj.add(new ArrayList<Integer>());
        return pos.size() - 1;
    }

    private void link(int a, int b) {
        adj.get(a).add(b);
        adj.get(b).add(a);
    }

    /**
     * Alle Felder, die man von {@code from} mit genau {@code steps} Schritten
     * erreicht, ohne innerhalb eines Zuges ein Feld zweimal zu betreten.
     */
    public Set<Integer> reachable(int from, int steps) {
        Set<Integer> out = new HashSet<>();
        boolean[] seen = new boolean[size()];
        seen[from] = true;
        walk(from, steps, seen, out);
        return out;
    }

    private void walk(int at, int left, boolean[] seen, Set<Integer> out) {
        if (left == 0) {
            out.add(at);
            return;
        }
        for (int n : adj.get(at)) {
            if (seen[n]) continue;
            seen[n] = true;
            walk(n, left - 1, seen, out);
            seen[n] = false;
        }
    }

    /** Kürzeste Schrittzahl von jedem Feld zu {@code to}. */
    public int[] distancesTo(int to) {
        int[] d = new int[size()];
        java.util.Arrays.fill(d, Integer.MAX_VALUE);
        java.util.ArrayDeque<Integer> q = new java.util.ArrayDeque<>();
        d[to] = 0;
        q.add(to);
        while (!q.isEmpty()) {
            int x = q.poll();
            for (int n : adj.get(x)) {
                if (d[n] == Integer.MAX_VALUE) {
                    d[n] = d[x] + 1;
                    q.add(n);
                }
            }
        }
        return d;
    }
}
