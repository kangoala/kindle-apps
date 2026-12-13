package de.bb6.budenbummel.game;

/**
 * Das Spielbrett: 28 Felder im Kreis (8 x 8 Kästchen, nur der Rand).
 * Feld 0 ist der Start unten rechts, gelaufen wird im Uhrzeigersinn
 * (nach links, hoch, nach rechts, runter).
 */
public final class Board {
    private Board() {
    }

    public static final int SIZE = 28;

    public static final int START = 0, STALL = 1, SURPRISE = 2, FEE = 3, BENCH = 4, CHEST = 5, GO_BENCH = 6;

    public static final int BENCH_FIELD = 7;
    public static final int CHEST_FIELD = 14;
    public static final int GO_BENCH_FIELD = 21;

    /** Feldart je Feld. */
    public static final int[] TYPE = new int[SIZE];
    /** Budengruppe (0–7) je Feld, sonst -1. */
    public static final int[] GROUP = new int[SIZE];

    /** Gruppen: Name der Farbe, Preis (= Miete) in Talern. */
    public static final String[] GROUP_NAME = {"Braun", "Hellblau", "Rosa", "Orange", "Rot", "Gelb", "Grün", "Blau"};
    public static final int[] GROUP_PRICE = {1, 1, 2, 2, 3, 3, 4, 5};
    public static final String[] GROUP_COLOR = {"#9A6B43", "#6EC6EA", "#F08CC0", "#F59A3A", "#E04848", "#F5D33A", "#4DB45A", "#3F6FD8"};

    /** Name und Bildchen je Feld. */
    public static final String[] NAME = new String[SIZE];
    public static final String[] ICON = new String[SIZE];

    static {
        for (int i = 0; i < SIZE; i++) {
            TYPE[i] = STALL;
            GROUP[i] = -1;
        }
        set(0, START, "Start", "🚩");
        set(BENCH_FIELD, BENCH, "Brunnenbank", "⛲");
        set(CHEST_FIELD, CHEST, "Fundkiste", "🎁");
        set(GO_BENCH_FIELD, GO_BENCH, "Ab zur Bank!", "👉");
        for (int f : new int[]{3, 10, 13, 17, 24, 27}) set(f, SURPRISE, "Überraschung", "❓");
        set(6, FEE, "Eintritt", "🎫");
        set(20, FEE, "Eintritt", "🎫");
        stall(1, 0, "Nussbude", "🌰");
        stall(2, 0, "Pilzstand", "🍄");
        stall(4, 1, "Fischbude", "🐟");
        stall(5, 1, "Muschelladen", "🐚");
        stall(8, 2, "Bonbonbude", "🍬");
        stall(9, 2, "Krapfenstand", "🍩");
        stall(11, 3, "Saftbar", "🍊");
        stall(12, 3, "Eisdiele", "🍦");
        stall(15, 4, "Apfelstand", "🍎");
        stall(16, 4, "Erdbeerhütte", "🍓");
        stall(18, 5, "Honigladen", "🍯");
        stall(19, 5, "Zitronenbude", "🍋");
        stall(22, 6, "Blumenstand", "🌻");
        stall(23, 6, "Melonenstand", "🍉");
        stall(25, 7, "Ballonbude", "🎈");
        stall(26, 7, "Zirkuszelt", "🎪");
    }

    private static void set(int f, int type, String name, String icon) {
        TYPE[f] = type;
        NAME[f] = name;
        ICON[f] = icon;
    }

    private static void stall(int f, int group, String name, String icon) {
        set(f, STALL, name, icon);
        GROUP[f] = group;
    }

    public static int price(int field) {
        return GROUP[field] < 0 ? 0 : GROUP_PRICE[GROUP[field]];
    }

    /** Die beiden Buden einer Farbe. */
    public static int[] stallsOf(int group) {
        int[] r = new int[2];
        int k = 0;
        for (int f = 0; f < SIZE; f++) if (GROUP[f] == group) r[k++] = f;
        return r;
    }

    /** Spalte und Zeile (0–7) im 8x8-Raster. */
    public static int[] cell(int f) {
        if (f == 0) return new int[]{7, 7};
        if (f < 7) return new int[]{7 - f, 7};
        if (f == 7) return new int[]{0, 7};
        if (f < 14) return new int[]{0, 14 - f};
        if (f == 14) return new int[]{0, 0};
        if (f < 21) return new int[]{f - 14, 0};
        if (f == 21) return new int[]{7, 0};
        return new int[]{7, f - 21};
    }
}
