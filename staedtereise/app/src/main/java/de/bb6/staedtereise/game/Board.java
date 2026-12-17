package de.bb6.staedtereise.game;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Das Spielbrett: Felder (Städte und kleine Zwischenfelder) mit ihren Nachbarn.
 * Felder 0 … CITY_COUNT-1 sind die Städte, danach folgen die Zwischenfelder.
 */
public final class Board {

    public static final Board INSTANCE = new Board();

    public final int cityCount;
    public final int nodeCount;
    public final float width, height;
    public final float[] x, y;
    public final int[][] neighbors;
    /** Für Zwischenfelder: die zwei Städte der Strecke; für Städte -1. */
    public final int[] edgeA, edgeB;
    public final boolean[] airport;
    /** Strecken als Paare benachbarter Felder (zum Zeichnen). */
    public final int[][] links;

    private Board() {
        cityCount = MapData.NAMES.length;
        width = MapData.WIDTH;
        height = MapData.HEIGHT;
        int dots = 0;
        for (int[] e : MapData.EDGES) dots += e[2] - 1;
        nodeCount = cityCount + dots;
        x = new float[nodeCount];
        y = new float[nodeCount];
        edgeA = new int[nodeCount];
        edgeB = new int[nodeCount];
        Arrays.fill(edgeA, -1);
        Arrays.fill(edgeB, -1);
        List<List<Integer>> adj = new ArrayList<>();
        for (int i = 0; i < nodeCount; i++) adj.add(new ArrayList<Integer>());
        for (int i = 0; i < cityCount; i++) {
            x[i] = MapData.X[i];
            y[i] = MapData.Y[i];
        }
        List<int[]> l = new ArrayList<>();
        int next = cityCount;
        for (int[] e : MapData.EDGES) {
            int a = e[0], b = e[1], s = e[2];
            int prev = a;
            for (int k = 1; k <= s; k++) {
                int cur;
                if (k == s) {
                    cur = b;
                } else {
                    cur = next++;
                    x[cur] = x[a] + (x[b] - x[a]) * k / s;
                    y[cur] = y[a] + (y[b] - y[a]) * k / s;
                    edgeA[cur] = a;
                    edgeB[cur] = b;
                }
                adj.get(prev).add(cur);
                adj.get(cur).add(prev);
                l.add(new int[]{prev, cur});
                prev = cur;
            }
        }
        links = l.toArray(new int[0][]);
        neighbors = new int[nodeCount][];
        for (int i = 0; i < nodeCount; i++) {
            List<Integer> n = adj.get(i);
            neighbors[i] = new int[n.size()];
            for (int k = 0; k < n.size(); k++) neighbors[i][k] = n.get(k);
        }
        airport = new boolean[cityCount];
        for (String a : MapData.AIRPORTS) airport[city(a)] = true;
    }

    public boolean isCity(int node) {
        return node >= 0 && node < cityCount;
    }

    public String name(int city) {
        return MapData.NAMES[city];
    }

    public int region(int city) {
        return MapData.REGION[city];
    }

    public static String regionName(int r) {
        return MapData.REGIONS[r];
    }

    public static int regionCount() {
        return MapData.REGIONS.length;
    }

    public int label(int city) {
        return MapData.LABEL[city];
    }

    public float[] border() {
        return MapData.BORDER;
    }

    public float[][] rivers() {
        return MapData.RIVERS;
    }

    public int city(String name) {
        for (int i = 0; i < cityCount; i++) if (MapData.NAMES[i].equals(name)) return i;
        throw new IllegalArgumentException(name);
    }

    /** Beschreibung eines Feldes für Meldungen. */
    public String where(int node) {
        if (isCity(node)) return name(node);
        return "unterwegs zwischen " + name(edgeA[node]) + " und " + name(edgeB[node]);
    }

    /** Kürzeste Entfernung in Schritten von einem Feld zu allen anderen. */
    public int[] distances(int from) {
        int[] d = new int[nodeCount];
        Arrays.fill(d, Integer.MAX_VALUE);
        int[] q = new int[nodeCount];
        int h = 0, t = 0;
        d[from] = 0;
        q[t++] = from;
        while (h < t) {
            int v = q[h++];
            for (int w : neighbors[v]) {
                if (d[w] == Integer.MAX_VALUE) {
                    d[w] = d[v] + 1;
                    q[t++] = w;
                }
            }
        }
        return d;
    }
}
