package de.bb6.europafracht.game;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Die eigene Europakarte: Städte (echte Lage), Straßen und Fähren.
 * Jede Verbindung ist in Felder aufgeteilt (ungefähr 1 Feld je 110 km Fahrstrecke).
 * Alles wird beim Start aus diesen Tabellen berechnet – Gastgeber und Mitspieler
 * haben dadurch exakt dieselbe Karte, ohne dass sie übertragen werden muss.
 */
public final class MapData {

    public static final double LON_MIN = -10.6, LON_MAX = 24.6, LAT_MIN = 36.2, LAT_MAX = 61.0;
    /** Längengrade werden mit cos(48,5°) gestaucht, damit Europa nicht verzerrt aussieht. */
    public static final double X_SCALE = Math.cos(Math.toRadians(48.5));

    public static final String[] CITY = {
            "Lissabon", "Porto", "Madrid", "Sevilla", "Valencia", "Barcelona", "Bordeaux", "Nantes",
            "Paris", "Lyon", "Marseille", "London", "Manchester", "Edinburgh", "Dublin", "Brüssel",
            "Amsterdam", "Köln", "Hamburg", "Berlin", "Frankfurt", "München", "Zürich", "Mailand",
            "Venedig", "Rom", "Neapel", "Wien", "Prag", "Warschau", "Krakau", "Budapest",
            "Zagreb", "Kopenhagen", "Oslo", "Stockholm", "Danzig", "Göteborg", "Belgrad"};

    /** Länge, Breite je Stadt. */
    private static final double[][] CITY_POS = {
            {-9.14, 38.72}, {-8.61, 41.15}, {-3.70, 40.42}, {-5.98, 37.39}, {-0.38, 39.47}, {2.17, 41.39}, {-0.58, 44.84}, {-1.55, 47.22},
            {2.35, 48.86}, {4.84, 45.76}, {5.37, 43.30}, {-0.13, 51.51}, {-2.24, 53.48}, {-3.19, 55.95}, {-6.26, 53.35}, {4.35, 50.85},
            {4.90, 52.37}, {6.96, 50.94}, {9.99, 53.55}, {13.40, 52.52}, {8.68, 50.11}, {11.58, 48.14}, {8.54, 47.38}, {9.19, 45.46},
            {12.33, 45.44}, {12.50, 41.90}, {14.27, 40.85}, {16.37, 48.21}, {14.42, 50.08}, {21.01, 52.23}, {19.94, 50.06}, {19.04, 47.50},
            {15.98, 45.81}, {12.57, 55.68}, {10.75, 59.91}, {18.07, 59.33}, {18.65, 54.35}, {11.97, 57.71}, {20.46, 44.79}};

    /**
     * Verbindungen: Stadt A, Stadt B, Fähre (1/0), optional ein Durchfahrtspunkt (Länge, Breite)
     * für Straßen, die nicht gerade verlaufen.
     */
    private static final double[][] EDGES = {
            {0, 1, 0}, {0, 3, 0}, {0, 2, 0}, {1, 2, 0}, {3, 2, 0}, {3, 4, 0, -3.3, 37.6}, {2, 4, 0}, {2, 5, 0, -0.9, 41.65},
            {4, 5, 0, 0.8, 40.7}, {2, 6, 0, -3.1, 42.9}, {5, 10, 0, 3.0, 43.2}, {6, 7, 0}, {6, 9, 0, 2.5, 45.6}, {6, 8, 0, 0.7, 46.9},
            {7, 8, 0}, {8, 9, 0}, {9, 10, 0}, {10, 23, 0, 7.6, 44.1}, {9, 22, 0, 6.2, 46.5}, {8, 15, 0}, {8, 20, 0, 6.0, 49.3},
            {8, 11, 1, 1.75, 50.6}, {11, 12, 0}, {12, 13, 0, -2.6, 54.8}, {12, 14, 1}, {15, 16, 0}, {15, 17, 0}, {16, 18, 0, 7.3, 53.1},
            {16, 17, 0}, {17, 20, 0}, {17, 18, 0, 8.0, 52.4}, {18, 19, 0}, {18, 33, 1, 11.2, 54.6}, {33, 37, 0, 12.85, 56.6},
            {37, 34, 0}, {37, 35, 0}, {34, 35, 0, 14.5, 59.6}, {19, 20, 0, 11.6, 51.4}, {19, 28, 0, 13.7, 51.1}, {19, 29, 0},
            {19, 36, 0, 15.2, 53.8}, {36, 29, 0}, {36, 35, 1, 18.8, 57.2}, {20, 21, 0, 10.0, 49.0}, {20, 22, 0, 7.8, 48.6},
            {22, 21, 0}, {22, 23, 0}, {21, 27, 0}, {21, 24, 0, 11.4, 46.9}, {21, 28, 0}, {28, 27, 0}, {28, 30, 0, 17.6, 49.9},
            {29, 30, 0}, {30, 31, 0, 19.8, 48.8}, {27, 31, 0}, {27, 32, 0, 15.5, 47.1}, {32, 31, 0}, {32, 24, 0, 14.4, 45.9},
            {31, 38, 0}, {32, 38, 0, 18.5, 45.1}, {23, 24, 0}, {23, 25, 0, 11.2, 43.8}, {25, 26, 0}};

    /** Küstenlinien (Länge, Breite …) – stark vereinfacht, nur zur Orientierung. */
    public static final double[][] LAND = {
            // Festland mit Iberien, Italien, Balkan und Baltikum
            {-9.5, 37.0, -7.4, 37.1, -6.4, 36.8, -5.6, 36.0, -4.4, 36.7, -2.0, 36.8, -0.7, 37.6, 0.2, 38.8, -0.3, 39.5, 0.9, 40.8,
                    2.2, 41.4, 3.2, 42.3, 3.1, 43.1, 4.6, 43.4, 5.4, 43.2, 6.9, 43.5, 7.5, 43.8, 8.8, 44.4, 10.2, 43.9, 10.5, 43.0,
                    11.1, 42.4, 12.2, 41.7, 13.6, 41.2, 14.3, 40.7, 15.0, 40.2, 15.6, 40.0, 15.7, 38.9, 15.65, 38.0, 16.1, 38.0,
                    16.6, 38.9, 17.1, 39.4, 16.6, 39.9, 17.2, 40.5, 18.0, 40.1, 18.5, 40.1, 17.9, 40.7, 16.0, 41.5, 16.0, 41.9,
                    14.7, 42.1, 13.6, 43.5, 12.3, 44.5, 12.3, 45.3, 13.1, 45.7, 13.7, 45.6, 13.6, 45.1, 14.0, 44.9, 14.4, 45.3,
                    15.9, 43.6, 17.4, 43.0, 18.1, 42.6, 19.4, 41.8, 19.4, 40.4, 20.0, 39.6, 20.6, 38.9, 21.1, 38.3, 21.6, 37.0,
                    22.6, 36.4, 23.2, 36.5, 23.0, 37.6, 24.0, 37.7, 24.1, 38.2, 22.8, 38.9, 23.3, 39.2, 22.6, 40.3, 23.4, 40.2,
                    24.0, 40.7, 25.0, 40.9, 25.0, 59.5, 23.5, 59.2, 23.5, 58.5, 24.4, 58.3, 24.3, 57.2, 23.5, 57.0, 22.6, 57.7,
                    21.6, 57.4, 21.0, 56.8, 21.0, 56.0, 21.1, 55.3, 20.0, 54.9, 19.4, 54.4, 18.6, 54.4, 18.8, 54.8, 17.0, 54.75,
                    16.0, 54.3, 14.2, 53.95, 13.6, 54.4, 12.4, 54.3, 11.0, 54.0, 10.9, 54.4, 10.2, 54.4, 9.9, 54.8, 10.0, 55.7,
                    10.3, 56.5, 10.6, 57.7, 9.9, 57.5, 8.6, 57.1, 8.1, 56.5, 8.1, 55.5, 8.6, 54.9, 8.8, 54.3, 8.6, 53.9,
                    8.1, 53.6, 7.0, 53.4, 6.0, 53.45, 4.8, 52.9, 4.5, 52.2, 4.0, 51.9, 3.4, 51.4, 2.5, 51.1, 1.6, 50.9, 1.6, 50.2,
                    0.2, 49.7, -1.3, 49.7, -1.9, 49.7, -1.6, 48.6, -3.0, 48.8, -4.7, 48.4, -4.3, 47.8, -2.5, 47.3, -1.2, 46.2,
                    -1.2, 45.5, -1.3, 44.5, -1.5, 43.5, -3.8, 43.45, -5.8, 43.6, -8.0, 43.7, -9.3, 43.1, -8.9, 42.0, -8.7, 41.1,
                    -9.4, 39.4, -9.5, 38.7, -8.8, 38.4, -8.9, 37.9},
            // Skandinavien
            {4.9, 61.6, 5.3, 60.4, 5.2, 59.4, 5.6, 58.9, 6.6, 58.1, 8.0, 58.1, 9.6, 59.0, 10.4, 59.2, 10.7, 59.85, 10.9, 59.2,
                    11.2, 58.4, 11.8, 57.7, 12.5, 56.6, 12.6, 56.0, 12.9, 55.6, 12.9, 55.4, 14.2, 55.4, 14.4, 56.0, 15.6, 56.2,
                    16.4, 56.6, 16.5, 57.0, 16.6, 57.9, 17.6, 58.7, 18.9, 59.4, 18.6, 60.2, 17.4, 60.6, 17.2, 61.6},
            // Finnland
            {21.3, 61.6, 21.5, 61.0, 22.2, 60.4, 23.0, 59.9, 24.5, 60.2, 25.0, 60.2, 25.0, 61.6},
            // Seeland, Fünen
            {10.9, 55.4, 11.1, 55.75, 11.8, 55.95, 12.55, 56.05, 12.6, 55.6, 12.4, 55.25, 11.9, 54.95, 11.2, 55.1},
            {9.7, 55.5, 10.4, 55.6, 10.8, 55.3, 10.6, 55.05, 10.0, 55.1},
            // Großbritannien
            {-5.7, 50.05, -3.5, 50.3, -1.1, 50.8, 0.3, 50.75, 1.4, 51.1, 1.4, 51.4, 0.8, 51.5, 1.6, 52.1, 1.75, 52.6, 0.3, 52.9,
                    0.2, 53.4, -0.1, 53.6, -0.6, 54.5, -1.6, 55.6, -2.0, 55.9, -3.1, 56.0, -2.6, 56.3, -2.1, 57.1, -1.8, 57.5,
                    -3.3, 57.7, -4.0, 57.6, -3.1, 58.6, -5.0, 58.6, -5.6, 57.5, -5.7, 56.5, -5.5, 55.3, -4.9, 55.7, -5.1, 54.8,
                    -3.6, 54.9, -3.6, 54.5, -3.0, 53.9, -3.1, 53.4, -4.6, 53.3, -4.2, 52.9, -4.1, 52.3, -5.2, 51.8, -4.0, 51.6,
                    -3.0, 51.5, -3.4, 51.2, -4.5, 51.0},
            // Irland
            {-6.2, 53.3, -6.0, 54.0, -5.5, 54.4, -6.0, 55.2, -7.3, 55.4, -8.3, 55.1, -8.6, 54.3, -10.0, 54.2, -9.9, 53.5,
                    -9.3, 53.2, -9.9, 52.6, -10.4, 52.1, -9.8, 51.5, -8.5, 51.6, -7.0, 52.1, -6.3, 52.2},
            // Korsika, Sardinien, Sizilien, Mallorca
            {9.4, 43.0, 9.55, 42.6, 9.4, 41.4, 8.8, 41.5, 8.6, 42.3, 8.7, 42.6},
            {9.2, 41.25, 9.8, 40.9, 9.6, 40.1, 9.5, 39.2, 8.6, 38.9, 8.4, 39.6, 8.4, 40.6, 8.2, 40.9, 8.9, 40.95},
            {12.4, 38.0, 13.4, 38.2, 15.6, 38.3, 15.1, 37.3, 15.1, 36.7, 14.3, 37.0, 12.5, 37.6},
            {2.4, 39.6, 3.1, 39.9, 3.5, 39.7, 3.0, 39.3, 2.6, 39.5},
            // Nordafrika
            {-10.8, 34.0, -6.3, 35.8, -5.4, 35.9, -2.0, 35.1, 1.0, 36.5, 3.0, 36.8, 6.0, 37.0, 8.6, 36.9, 9.9, 37.3, 10.3, 36.9,
                    11.1, 37.1, 11.0, 36.4, 10.5, 35.5, 11.2, 35.2, 11.2, 34.0}};

    /** Große Flüsse: Name, dann Länge/Breite-Paare von der Quelle zur Mündung (vereinfacht). */
    public static final String[] RIVER_NAME = {"Donau", "Rhein", "Elbe", "Weichsel", "Loire", "Rhône"};
    /** Wo der Name steht (Länge, Breite – linke Kante der Schrift). */
    public static final double[][] RIVER_LABEL = {{17.4, 48.55}, {6.0, 50.15}, {11.9, 52.75}, {21.7, 51.7}, {0.4, 47.05}, {3.3, 44.5}};
    public static final double[][] RIVER = {
            {8.5, 47.95, 9.99, 48.4, 11.42, 48.76, 12.1, 49.02, 13.46, 48.57, 14.29, 48.31, 15.6, 48.35, 16.37, 48.21,
                    17.1, 48.14, 17.6, 47.75, 18.75, 47.8, 19.04, 47.5, 18.95, 46.8, 18.68, 45.99, 19.0, 45.35, 19.84, 45.25,
                    20.46, 44.82, 21.4, 44.75, 22.5, 44.65, 22.88, 43.99, 23.8, 43.8, 24.6, 43.7},
            {9.2, 46.7, 9.53, 46.85, 9.6, 47.5, 9.0, 47.68, 8.63, 47.68, 7.59, 47.56, 7.8, 48.58, 8.3, 49.0, 8.46, 49.49,
                    8.27, 50.0, 7.9, 49.97, 7.6, 50.36, 7.1, 50.73, 6.96, 50.94, 6.77, 51.23, 6.73, 51.43, 6.25, 51.83,
                    5.86, 51.85, 4.9, 51.9, 4.4, 51.9, 4.05, 51.98},
            {15.54, 50.78, 15.83, 50.21, 15.2, 50.03, 14.47, 50.35, 14.04, 50.66, 13.74, 51.05, 13.47, 51.16, 13.0, 51.56,
                    12.65, 51.87, 11.63, 52.13, 11.9, 52.6, 11.75, 53.0, 10.9, 53.3, 9.99, 53.55, 9.3, 53.75, 8.7, 53.87},
            {18.95, 49.6, 19.94, 50.05, 20.8, 50.3, 21.75, 50.68, 21.95, 51.42, 21.4, 52.0, 21.01, 52.23, 20.3, 52.4,
                    19.7, 52.55, 18.6, 53.01, 18.75, 53.48, 18.85, 54.0, 18.95, 54.35},
            {4.2, 44.85, 4.08, 45.5, 4.07, 46.04, 3.98, 46.48, 3.16, 46.99, 2.9, 47.6, 1.9, 47.9, 1.33, 47.59, 0.69, 47.39,
                    -0.08, 47.26, -0.55, 47.4, -1.55, 47.22, -2.2, 47.27},
            {8.38, 46.58, 7.36, 46.23, 6.9, 46.38, 6.5, 46.45, 6.14, 46.2, 5.8, 45.9, 5.3, 45.8, 4.84, 45.76, 4.89, 44.93,
                    4.81, 43.95, 4.63, 43.68, 4.85, 43.33}};

    // ----------------------------------------------------------------- berechnete Felder

    /** Anzahl Felder (Städte zuerst: Feld i = Stadt i für i < CITY.length). */
    public final int nodeCount;
    /** Position jedes Feldes in Kartenkoordinaten (x nach rechts, y nach unten, 0..width / 0..height). */
    public final float[] x, y;
    /** Ereignisfeld? */
    public final boolean[] event;
    /** Feld liegt auf einer Fährstrecke? */
    public final boolean[] ferry;
    /** Nachbarn je Feld. */
    public final int[][] adj;
    /** Für das Zeichnen: Straßen als Feldfolgen (Stadt A … Stadt B). */
    public final List<int[]> roads = new ArrayList<>();
    public final List<Boolean> roadFerry = new ArrayList<>();
    public final float width, height;
    /** Entfernung in Feldern zwischen zwei Städten. */
    public final int[][] cityDist;

    private static MapData instance;

    public static synchronized MapData get() {
        if (instance == null) instance = new MapData();
        return instance;
    }

    public static float px(double lon) {
        return (float) ((lon - LON_MIN) * X_SCALE);
    }

    public static float py(double lat) {
        return (float) (LAT_MAX - lat);
    }

    private MapData() {
        width = px(LON_MAX);
        height = py(LAT_MIN);
        List<float[]> pos = new ArrayList<>();
        List<Boolean> ev = new ArrayList<>();
        List<Boolean> fe = new ArrayList<>();
        List<List<Integer>> nb = new ArrayList<>();
        for (double[] c : CITY_POS) {
            pos.add(new float[]{px(c[0]), py(c[1])});
            ev.add(false);
            fe.add(false);
            nb.add(new ArrayList<Integer>());
        }
        for (int e = 0; e < EDGES.length; e++) {
            double[] d = EDGES[e];
            int a = (int) d[0], b = (int) d[1];
            boolean isFerry = d[2] > 0;
            float ax = pos.get(a)[0], ay = pos.get(a)[1], bx = pos.get(b)[0], by = pos.get(b)[1];
            float cx = (ax + bx) / 2, cy = (ay + by) / 2;
            if (d.length >= 5) { // Kontrollpunkt so, dass die Kurve durch den Durchfahrtspunkt läuft
                cx = 2 * px(d[3]) - (ax + bx) / 2;
                cy = 2 * py(d[4]) - (ay + by) / 2;
            }
            double km = haversine(CITY_POS[a], CITY_POS[b]);
            if (d.length >= 5) {
                double[] via = {d[3], d[4]};
                km = haversine(CITY_POS[a], via) + haversine(via, CITY_POS[b]);
            }
            int steps = Math.max(2, (int) Math.round(km * 1.2 / 110.0));
            int[] road = new int[steps + 1];
            road[0] = a;
            int prev = a;
            for (int i = 1; i < steps; i++) {
                float t = i / (float) steps;
                float u = 1 - t;
                float x0 = u * u * ax + 2 * u * t * cx + t * t * bx;
                float y0 = u * u * ay + 2 * u * t * cy + t * t * by;
                int id = pos.size();
                pos.add(new float[]{x0, y0});
                ev.add(!isFerry && steps >= 3 && ((e * 7 + i * 3) % 4 == 0));
                fe.add(isFerry);
                nb.add(new ArrayList<Integer>());
                nb.get(prev).add(id);
                nb.get(id).add(prev);
                road[i] = id;
                prev = id;
            }
            nb.get(prev).add(b);
            nb.get(b).add(prev);
            road[steps] = b;
            roads.add(road);
            roadFerry.add(isFerry);
        }
        nodeCount = pos.size();
        x = new float[nodeCount];
        y = new float[nodeCount];
        event = new boolean[nodeCount];
        ferry = new boolean[nodeCount];
        adj = new int[nodeCount][];
        for (int i = 0; i < nodeCount; i++) {
            x[i] = pos.get(i)[0];
            y[i] = pos.get(i)[1];
            event[i] = ev.get(i);
            ferry[i] = fe.get(i);
            List<Integer> l = nb.get(i);
            adj[i] = new int[l.size()];
            for (int k = 0; k < l.size(); k++) adj[i][k] = l.get(k);
        }
        cityDist = new int[CITY.length][CITY.length];
        for (int c = 0; c < CITY.length; c++) {
            int[] dist = distances(c);
            for (int k = 0; k < CITY.length; k++) cityDist[c][k] = dist[k];
        }
    }

    private static double haversine(double[] p, double[] q) {
        double r = 6371;
        double dLat = Math.toRadians(q[1] - p[1]), dLon = Math.toRadians(q[0] - p[0]);
        double h = Math.sin(dLat / 2) * Math.sin(dLat / 2)
                + Math.cos(Math.toRadians(p[1])) * Math.cos(Math.toRadians(q[1])) * Math.sin(dLon / 2) * Math.sin(dLon / 2);
        return 2 * r * Math.asin(Math.sqrt(h));
    }

    public boolean isCity(int node) {
        return node >= 0 && node < CITY.length;
    }

    /** Kürzeste Entfernung (in Feldern) von einem Feld zu allen anderen. */
    public int[] distances(int from) {
        int[] dist = new int[nodeCount];
        Arrays.fill(dist, Integer.MAX_VALUE);
        dist[from] = 0;
        ArrayDeque<Integer> q = new ArrayDeque<>();
        q.add(from);
        while (!q.isEmpty()) {
            int n = q.poll();
            for (int m : adj[n]) {
                if (dist[m] == Integer.MAX_VALUE) {
                    dist[m] = dist[n] + 1;
                    q.add(m);
                }
            }
        }
        return dist;
    }

    /** Kürzester Weg (Feldfolge inkl. Start und Ziel); bevorzugt bei Gleichstand Wege ohne Fähre. */
    public int[] path(int from, int to) {
        int[] prev = new int[nodeCount];
        int[] dist = new int[nodeCount];
        int[] ferries = new int[nodeCount];
        Arrays.fill(dist, Integer.MAX_VALUE);
        Arrays.fill(prev, -1);
        dist[from] = 0;
        ArrayDeque<Integer> q = new ArrayDeque<>();
        q.add(from);
        while (!q.isEmpty()) {
            int n = q.poll();
            for (int m : adj[n]) {
                int f = ferries[n] + (ferry[m] ? 1 : 0);
                if (dist[m] == Integer.MAX_VALUE) {
                    dist[m] = dist[n] + 1;
                    ferries[m] = f;
                    prev[m] = n;
                    q.add(m);
                } else if (dist[m] == dist[n] + 1 && f < ferries[m]) {
                    ferries[m] = f;
                    prev[m] = n;
                }
            }
        }
        if (dist[to] == Integer.MAX_VALUE) return new int[]{from};
        int[] p = new int[dist[to] + 1];
        int cur = to;
        for (int i = p.length - 1; i >= 0; i--) {
            p[i] = cur;
            cur = prev[cur];
        }
        return p;
    }

    /** Nächstgelegene Stadt zu einem Feld (für Anzeigen wie „bei Lyon“). */
    public int nearestCity(int node) {
        if (isCity(node)) return node;
        int best = 0;
        float bd = Float.MAX_VALUE;
        for (int c = 0; c < CITY.length; c++) {
            float dx = x[c] - x[node], dy = y[c] - y[node];
            float d = dx * dx + dy * dy;
            if (d < bd) {
                bd = d;
                best = c;
            }
        }
        return best;
    }

    public String placeName(int node) {
        if (isCity(node)) return CITY[node];
        if (ferry[node]) return "auf der Fähre";
        return "unterwegs bei " + CITY[nearestCity(node)];
    }
}
