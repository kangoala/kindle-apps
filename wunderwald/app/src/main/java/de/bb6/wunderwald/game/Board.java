package de.bb6.wunderwald.game;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Das Spielbrett: die Wunderwald-Karte mit ihren Wegen. Die Felder kommen aus
 * {@link BoardData} (erzeugt aus tools/karte/wege.py). Koordinaten im Bereich 0..1,
 * bezogen auf Breite bzw. Höhe der Karte.
 */
public final class Board {
    public static final int NORMAL = 0, TREE = 1, START = 2, CASTLE = 3;

    /** Seitenverhältnis der Karte (Breite / Höhe). */
    public static final float ASPECT = BoardData.ASPECT;

    public final List<float[]> pos = new ArrayList<>();
    public final List<Integer> type = new ArrayList<>();
    /** Baum-Nummer eines Feldes oder -1. */
    public final List<Integer> treeIndex = new ArrayList<>();
    public final List<List<Integer>> adj = new ArrayList<>();
    /** Feld-Nummer jedes Baums. */
    public final int[] treeField;
    public final int start;
    public final int castle;

    public Board() {
        for (int i = 0; i < BoardData.X.length; i++) {
            pos.add(new float[]{BoardData.X[i], BoardData.Y[i]});
            type.add(NORMAL);
            treeIndex.add(-1);
            adj.add(new ArrayList<Integer>());
        }
        for (int e = 0; e < BoardData.EDGE_A.length; e++) {
            adj.get(BoardData.EDGE_A[e]).add(BoardData.EDGE_B[e]);
            adj.get(BoardData.EDGE_B[e]).add(BoardData.EDGE_A[e]);
        }
        start = BoardData.START;
        castle = BoardData.GOAL;
        type.set(start, START);
        type.set(castle, CASTLE);
        treeField = BoardData.TREES.clone();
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
