package de.bb6.kreuzwuerfel.game;

/** Das Spielblatt einer Variante: Zahlen, Farben und Sonderfelder. Reihen 0–3, Spalten 0–10 (danach das Schloss). */
public final class Board {

    public static final int STANDARD = 0, MIX_COLORS = 1, MIX_NUMBERS = 2, STEPS = 3, CHAIN = 4, DOUBLE_A = 5, DOUBLE_B = 6;
    public static final int VARIANTS = 7;
    public static final int COLS = 11;
    /** So viele Kreuze zählen höchstens je Reihe (nur bei „Doppelt“ erreichbar). */
    public static final int MAX_COUNT = 16;

    public static final String[] NAME = {"Standard", "Gemischt – Farben", "Gemischt – Zahlen",
            "Verbunden – Treppe", "Verbunden – Kette", "Doppelt – A", "Doppelt – B"};
    public static final String[] INFO = {
            "Das Grundspiel: Rot und Gelb laufen von 2 bis 12, Grün und Blau von 12 bis 2.",
            "In jeder Reihe wechseln sich die Farben ab. Ein Farbwürfel gilt für die Felder seiner Farbe, egal in welcher Reihe.",
            "Jede Reihe hat ihre eigene Farbe, aber die Zahlen stehen durcheinander.",
            "Elf umrahmte Felder bilden eine Treppe. Ihre Kreuze zählen am Ende noch einmal wie eine fünfte Reihe.",
            "Je zwei Felder sind verbunden. Wer eines ankreuzt, bekommt das andere immer geschenkt.",
            "Das zuletzt angekreuzte Feld einer Reihe darf ein zweites Mal angekreuzt werden (kleines Feld darunter).",
            "In jeder Reihe zählen vier Felder doppelt: ein Mal ankreuzen, zwei Kreuze bekommen."};
    public static final String[] COLOR = {"Rot", "Gelb", "Grün", "Blau"};

    public final int variant;
    public final int[][] num = new int[4][COLS];
    public final int[][] color = new int[4][COLS];
    public final boolean[][] step = new boolean[4][COLS];
    public final boolean[][] twice = new boolean[4][COLS];
    /** Verbundenes Feld als Reihe*100+Spalte, sonst -1. */
    public final int[][] link = new int[4][COLS];

    // Eigene Anordnungen für diese App
    private static final int[][] NUMBERS = {
            {5, 9, 2, 12, 7, 4, 10, 6, 3, 8, 11},
            {8, 10, 5, 12, 6, 2, 9, 4, 11, 7, 3},
            {4, 9, 6, 11, 3, 7, 10, 2, 5, 8, 12},
            {10, 5, 8, 3, 7, 12, 6, 9, 4, 11, 2}};
    /** Farbe je Reihe und Zahl (2–12). Jede Farbe hat jede Zahl genau ein Mal. */
    private static final String[] COLORS = {"RRGGGGBBBYY", "YYYYBBGGGRR", "GGRRRRRYYBB", "BBBBYYYRRGG"};
    private static final int[] STEP_ROW = {0, 1, 1, 2, 3, 3, 2, 2, 1, 0, 0};
    /** Verbunden: obere Reihe, Spalte (das Partnerfeld liegt direkt darunter). */
    private static final int[][] LINKS = {{0, 2}, {0, 7}, {1, 4}, {1, 9}, {2, 1}, {2, 6}};
    private static final int[][] TWICE = {{1, 3, 6, 8}, {2, 4, 7, 9}, {1, 4, 6, 9}, {2, 3, 7, 8}};

    private static final Board[] CACHE = new Board[VARIANTS];

    public static synchronized Board of(int variant) {
        int v = variant < 0 || variant >= VARIANTS ? STANDARD : variant;
        if (CACHE[v] == null) CACHE[v] = new Board(v);
        return CACHE[v];
    }

    private Board(int v) {
        variant = v;
        for (int r = 0; r < 4; r++) {
            for (int c = 0; c < COLS; c++) {
                num[r][c] = v == MIX_NUMBERS ? NUMBERS[r][c] : r < 2 ? c + 2 : 12 - c;
                color[r][c] = v == MIX_COLORS ? "RYGB".indexOf(COLORS[r].charAt(num[r][c] - 2)) : r;
                step[r][c] = v == STEPS && STEP_ROW[c] == r;
                link[r][c] = -1;
            }
            if (v == DOUBLE_B) for (int c : TWICE[r]) twice[r][c] = true;
        }
        if (v == CHAIN) {
            for (int[] l : LINKS) {
                link[l[0]][l[1]] = (l[0] + 1) * 100 + l[1];
                link[l[0] + 1][l[1]] = l[0] * 100 + l[1];
            }
        }
    }

    /** Hat das Feld ein kleines zweites Feld darunter? */
    public boolean hasTwin(int c) {
        return variant == DOUBLE_A && c < COLS - 1;
    }

    /** So viele Kreuze braucht man, bevor man die letzte Zahl einer Reihe ankreuzen darf. */
    public int need(boolean lockAfter6) {
        return variant == DOUBLE_A || variant == DOUBLE_B ? 7 : lockAfter6 ? 6 : 5;
    }

    /** Farbe, die das Schloss einer Reihe hat (= Farbe der letzten Zahl). */
    public int lockColor(int row) {
        return color[row][COLS - 1];
    }

    /** „Rot 5“, bei gemischten Farben mit Reihe. */
    public String cellName(int r, int c) {
        return COLOR[color[r][c]] + " " + num[r][c] + (variant == MIX_COLORS ? " (Reihe " + (r + 1) + ")" : "");
    }
}
