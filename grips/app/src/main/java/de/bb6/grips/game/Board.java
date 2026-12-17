package de.bb6.grips.game;

import java.util.ArrayList;
import java.util.List;

/**
 * Das Spielbrett: ein Sechseck-Rundweg (36 Felder) mit sechs Speichen (je 4 Felder)
 * zur Mitte. Die sechs Ecken sind die Wissensfelder, auf denen es Wissenssteine gibt.
 * Kennt kein Android.
 */
public final class Board {

    public static final int CAT = 0, STONE = 1, AGAIN = 2, CENTER = 3;

    public static final int RING = 36;
    public static final int SPOKE = 4;
    public static final int CENTER_ID = RING + 6 * SPOKE; // 60
    public static final int SIZE = CENTER_ID + 1;

    public static final int[] type = new int[SIZE];
    public static final int[] cat = new int[SIZE];
    /** Lage der Felder, x und y zwischen -1 und 1. */
    public static final float[] x = new float[SIZE];
    public static final float[] y = new float[SIZE];
    @SuppressWarnings("unchecked")
    public static final List<Integer>[] adj = new List[SIZE];

    static {
        for (int i = 0; i < SIZE; i++) adj[i] = new ArrayList<>();
        float[] cx = new float[6], cy = new float[6];
        for (int k = 0; k < 6; k++) {
            double a = Math.toRadians(-90 + 60 * k);
            cx[k] = (float) Math.cos(a);
            cy[k] = (float) Math.sin(a);
        }
        // Rundweg
        int[] sideCat = {0, 1, 3, -1, 5, 2}; // Versatz zur Eckfarbe, -1 = Glücksfeld
        for (int k = 0; k < 6; k++) {
            for (int j = 0; j < 6; j++) {
                int id = 6 * k + j;
                float t = j / 6f;
                x[id] = cx[k] + (cx[(k + 1) % 6] - cx[k]) * t;
                y[id] = cy[k] + (cy[(k + 1) % 6] - cy[k]) * t;
                if (j == 0) {
                    type[id] = STONE;
                    cat[id] = k;
                } else if (sideCat[j] < 0) {
                    type[id] = AGAIN;
                    cat[id] = -1;
                } else {
                    type[id] = CAT;
                    cat[id] = (k + sideCat[j]) % 6;
                }
                link(id, (id + 1) % RING);
            }
        }
        // Speichen
        int[] spokeCat = {4, 2, 5, 3};
        for (int k = 0; k < 6; k++) {
            for (int s = 0; s < SPOKE; s++) {
                int id = RING + SPOKE * k + s;
                float t = (s + 1) / (float) (SPOKE + 1);
                x[id] = cx[k] * (1 - t);
                y[id] = cy[k] * (1 - t);
                type[id] = CAT;
                cat[id] = (k + spokeCat[s]) % 6;
                link(id, s == 0 ? 6 * k : id - 1);
            }
            link(RING + SPOKE * k + SPOKE - 1, CENTER_ID);
        }
        type[CENTER_ID] = CENTER;
        cat[CENTER_ID] = -1;
    }

    private static void link(int a, int b) {
        if (!adj[a].contains(b)) adj[a].add(b);
        if (!adj[b].contains(a)) adj[b].add(a);
    }

    /** Wissensfeld der Kategorie c. */
    public static int stoneField(int c) {
        return 6 * c;
    }

    private Board() {
    }
}
