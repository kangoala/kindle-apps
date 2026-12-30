package de.bb6.kreuzwuerfel.game;

/** Ein ausgefülltes Spielblatt. Züge: Reihe*100+Spalte, plus 1000 für das kleine zweite Feld (Doppelt A). */
public final class Sheet {

    public static final int PASS = -1, SECOND = 1000;
    public static final int MAX_MISS = 4;

    public final Board board;
    public final boolean[][] x = new boolean[4][Board.COLS];
    public final boolean[][] x2 = new boolean[4][Board.COLS];
    /** Schloss selbst angekreuzt (zählt als Kreuz). */
    public final boolean[] lock = new boolean[4];
    public int miss;

    public Sheet(Board b) {
        board = b;
    }

    public Sheet copy() {
        Sheet s = new Sheet(board);
        for (int r = 0; r < 4; r++) {
            System.arraycopy(x[r], 0, s.x[r], 0, Board.COLS);
            System.arraycopy(x2[r], 0, s.x2[r], 0, Board.COLS);
        }
        System.arraycopy(lock, 0, s.lock, 0, 4);
        s.miss = miss;
        return s;
    }

    public static int row(int move) {
        return move % SECOND / 100;
    }

    public static int col(int move) {
        return move % 100;
    }

    public static boolean second(int move) {
        return move >= SECOND;
    }

    /** Am weitesten rechts angekreuzte Spalte (-1 = noch nichts). */
    public int right(int r) {
        for (int c = Board.COLS - 1; c >= 0; c--) if (x[r][c]) return c;
        return -1;
    }

    /** Alle Kreuze einer Reihe, auch doppelte und das Schloss. */
    public int crosses(int r) {
        int n = lock[r] ? 1 : 0;
        for (int c = 0; c < Board.COLS; c++) {
            if (x[r][c]) n += board.twice[r][c] ? 2 : 1;
            if (x2[r][c]) n++;
        }
        return n;
    }

    public static int points(int crosses) {
        int n = Math.min(Board.MAX_COUNT, crosses);
        return n * (n + 1) / 2;
    }

    public int stepCrosses() {
        int n = 0;
        for (int r = 0; r < 4; r++) for (int c = 0; c < Board.COLS; c++) if (board.step[r][c] && x[r][c]) n++;
        return n;
    }

    public int score() {
        int s = points(stepCrosses()) - 5 * miss;
        for (int r = 0; r < 4; r++) s += points(crosses(r));
        return s;
    }

    /** Darf dieses Feld angekreuzt werden (ohne Blick auf die Würfel)? */
    public boolean canCross(int move, boolean[] closed, boolean lockAfter6) {
        if (move < 0) return false;
        int r = row(move), c = col(move);
        if (r > 3 || c >= Board.COLS || closed[r]) return false;
        if (second(move)) return board.hasTwin(c) && x[r][c] && !x2[r][c] && right(r) == c;
        if (c <= right(r)) return false;
        return c < Board.COLS - 1 || crosses(r) >= board.need(lockAfter6);
    }

    /**
     * Kreuzt an (vorher canCross prüfen!). Die letzte Zahl nimmt das Schloss mit.
     *
     * @return das mitgekreuzte verbundene Feld oder -1
     */
    public int cross(int move) {
        int r = row(move), c = col(move);
        if (second(move)) {
            x2[r][c] = true;
            return -1;
        }
        x[r][c] = true;
        if (c == Board.COLS - 1) lock[r] = true;
        int l = board.link[r][c];
        if (l < 0 || x[row(l)][col(l)]) return -1;
        // Verbundenes Feld: immer, auch wenn die Reihe zu oder das Feld übersprungen ist
        x[row(l)][col(l)] = true;
        return l;
    }

    // ---- Speichern: je Reihe 11 Ziffern (0 leer, 1 Kreuz, 3 beide Kreuze) + Schloss, dann Fehlwürfe
    @Override
    public String toString() {
        StringBuilder b = new StringBuilder();
        for (int r = 0; r < 4; r++) {
            for (int c = 0; c < Board.COLS; c++) b.append((x[r][c] ? 1 : 0) + (x2[r][c] ? 2 : 0));
            b.append(lock[r] ? 1 : 0);
        }
        return b.append(miss).toString();
    }

    public static Sheet parse(Board board, String s) {
        Sheet h = new Sheet(board);
        for (int r = 0; r < 4; r++) {
            for (int c = 0; c < Board.COLS; c++) {
                int d = s.charAt(r * 12 + c) - '0';
                h.x[r][c] = (d & 1) != 0;
                h.x2[r][c] = (d & 2) != 0;
            }
            h.lock[r] = s.charAt(r * 12 + 11) == '1';
        }
        h.miss = s.charAt(48) - '0';
        return h;
    }
}
