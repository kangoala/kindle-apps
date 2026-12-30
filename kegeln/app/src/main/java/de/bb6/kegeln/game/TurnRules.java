package de.bb6.kegeln.game;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Random;

import de.bb6.kegeln.game.Game.Throw;

/** Varianten, bei denen streng reihum geworfen wird. In Mannschaften wechseln sich die Mitglieder ab. */
public abstract class TurnRules extends Rules {
    /** Seite, die als Nächste wirft. */
    protected int cur;
    protected final int[] thrown;

    TurnRules(Game g) {
        super(g);
        thrown = new int[sides.size()];
    }

    @Override
    public int turn() {
        if (complete()) return 0;
        Side s = sides.get(cur);
        return s.members.get(thrown[cur] % s.members.size()).id;
    }

    @Override
    public boolean canThrow(int pid) {
        return turn() == pid;
    }

    @Override
    protected void apply(Throw t) {
        int s = cur;
        thrown[s]++;
        cur = (cur + 1) % sides.size();
        notes.add(new Note(t, play(s, t)));
    }

    /** Wertet den Wurf der Seite s; darf cur ändern. Rückgabe: Text fürs Protokoll. */
    protected abstract String play(int s, Throw t);

    @Override
    public String hint(int pid) {
        return "In die Vollen";
    }

    // ================================================================ Ärger-Kegeln, 51er-Partie, 15 ab

    static class Race extends TurnRules {
        private final int[] pts;
        private final int target;
        private boolean over;

        Race(Game g) {
            super(g);
            pts = new int[sides.size()];
            target = g.variant == Variant.PARTIE51 ? 51 : g.variant == Variant.AB15 ? 0 : g.opts[0];
            if (g.variant == Variant.AB15) for (int i = 0; i < pts.length; i++) pts[i] = g.opts[0];
        }

        private static final int[] VALUE51 = {0, 1, 2, 3, 4, 5, 7, 9, 12, 16, 21};

        @Override
        protected String play(int s, Throw t) {
            String extra = "";
            if (g.variant == Variant.PARTIE51) {
                int val = t.v == Game.PUDEL ? 0 : VALUE51[t.v];
                pts[s] += pts[s] > 51 ? -val : val;
                over = pts[s] == 51;
            } else if (g.variant == Variant.AB15) {
                pts[s] = Math.max(0, pts[s] - (t.wood() - 4));
                over = pts[s] == 0;
            } else {
                pts[s] += t.wood();
                over = pts[s] >= target;
                if (!over && t.wood() > 0) {
                    for (Side o : sides) {
                        if (o.index != s && pts[o.index] == pts[s]) {
                            pts[o.index] = 0;
                            extra += ", " + o.name + " fällt auf 0";
                        }
                    }
                }
            }
            return "steht bei " + pts[s] + extra;
        }

        @Override
        public String hint(int pid) {
            int p = pts[sideOf(pid).index];
            if (g.variant == Variant.AB15) return "Noch " + p + " bis 0";
            if (p > target) return (p - target) + " zu viel, der Wurf wird abgezogen";
            return "Noch " + (target - p) + " bis " + target;
        }

        @Override
        public boolean complete() {
            return over;
        }

        @Override
        protected double[] key(Side s) {
            return new double[]{g.variant == Variant.AERGERN ? pts[s.index] : -Math.abs(target - pts[s.index])};
        }

        @Override
        public String score(Side s) {
            return "" + pts[s.index];
        }
    }

    // ================================================================ Immer mehr, immer weniger

    static class Chain extends TurnRules {
        private final int[] pts;
        private final int total;
        private final boolean less;
        private int prev = 4;

        Chain(Game g) {
            super(g);
            pts = new int[sides.size()];
            less = g.opts[0] == 1;
            int max = 0;
            for (Side s : sides) max = Math.max(max, s.members.size());
            total = g.opts[1] * max * sides.size();
        }

        @Override
        protected String play(int s, Throw t) {
            int w = t.wood(), rank = less && w == 0 ? 9 : w;
            boolean ok = less ? rank < prev : rank > prev;
            prev = rank;
            if (ok) pts[s] += w;
            return ok ? "+" + w : "keine Punkte";
        }

        @Override
        public String hint(int pid) {
            return (less ? "Weniger als " : "Mehr als ") + prev + " werfen · Wurf " + (notes.size() + 1) + " von " + total;
        }

        @Override
        public boolean complete() {
            return notes.size() >= total;
        }

        @Override
        protected double[] key(Side s) {
            return new double[]{pts[s.index]};
        }

        @Override
        public String score(Side s) {
            return "" + pts[s.index];
        }
    }

    // ================================================================ Fuchsjagd

    static class Fox extends TurnRules {
        private final int[] pts, asFox;
        private final int target, lead;
        private int fox, hunters, foxThrows, nextHunter;
        private boolean over;

        Fox(Game g) {
            super(g);
            pts = new int[sides.size()];
            asFox = new int[sides.size()];
            target = g.opts[0];
            lead = g.opts[1];
            nextHunter = 1 % sides.size();
        }

        @Override
        protected String play(int s, Throw t) {
            String text;
            if (s == fox) {
                asFox[fox] += t.wood();
                foxThrows++;
                if (asFox[fox] >= target) {
                    pts[fox] += sides.size() - 1;
                    return end("Der Fuchs ist entkommen");
                }
                text = "Fuchs bei " + asFox[fox];
                cur = foxThrows < lead ? fox : nextHunter;
            } else {
                hunters += t.wood();
                if (hunters >= asFox[fox]) {
                    for (int i = 0; i < pts.length; i++) if (i != fox) pts[i]++;
                    return end("Fuchs gefangen");
                }
                text = "Jäger bei " + hunters;
                do nextHunter = (nextHunter + 1) % sides.size(); while (nextHunter == fox);
                cur = fox;
            }
            return text;
        }

        private String end(String text) {
            fox++;
            hunters = 0;
            foxThrows = 0;
            if (fox >= sides.size()) {
                over = true;
                return text;
            }
            cur = fox;
            nextHunter = (fox + 1) % sides.size();
            return text;
        }

        @Override
        public String hint(int pid) {
            boolean isFox = cur == fox;
            String s = "Fuchs " + sides.get(fox).name + ": " + asFox[fox] + " von " + target + " · Jäger: " + hunters;
            if (isFox && foxThrows < lead) return "🦊 Vorsprung, Wurf " + (foxThrows + 1) + " von " + lead + " · " + s;
            return (isFox ? "🦊 Fuchs wirft · " : "Jäger wirft · ") + s;
        }

        @Override
        public boolean complete() {
            return over;
        }

        @Override
        protected double[] key(Side s) {
            return new double[]{pts[s.index], asFox[s.index]};
        }

        @Override
        public String score(Side s) {
            return "" + pts[s.index];
        }

        @Override
        public String detail(Side s) {
            if (!over && s.index == fox) return "🦊 ist der Fuchs: " + asFox[fox] + " von " + target;
            return s.index < fox || over ? "als Fuchs " + asFox[s.index] + " Holz" : "";
        }
    }

    // ================================================================ Sargkegeln

    public static class Coffin extends TurnRules {
        public final int max;
        public final int[] strokes;
        private final int[] outAt;
        private final boolean beat;
        private int left = 9, prev = -1, alive;

        Coffin(Game g) {
            super(g);
            max = g.opts[0];
            beat = g.opts[1] == 1;
            strokes = new int[sides.size()];
            outAt = new int[sides.size()];
            alive = sides.size();
        }

        @Override
        protected String play(int s, Throw t) {
            int w = t.wood();
            boolean stroke;
            if (beat) {
                stroke = w == 0 || w < prev;
                prev = w;
            } else {
                stroke = w == 0;
                left -= w;
                if (left == 0) left = 9;
            }
            String text = stroke ? "Strich " + (strokes[s] + 1) + " von " + max : beat ? "kein Strich" : left == 9 ? "alles abgeräumt" : "es stehen noch " + left;
            if (stroke && ++strokes[s] >= max) {
                alive--;
                outAt[s] = notes.size() + 1;
                text = "Sarg ist fertig, ausgeschieden";
            }
            while (alive > 0 && strokes[cur] >= max) cur = (cur + 1) % sides.size();
            return text;
        }

        @Override
        public int standing(int pid) {
            return left;
        }

        @Override
        public String hint(int pid) {
            if (beat) return prev <= 0 ? "In die Vollen" : "Mindestens " + prev + " werfen, sonst gibt es einen Strich";
            return left == 9 ? "Volles Bild" : "Es stehen noch " + left + ", mindestens einen treffen";
        }

        @Override
        public boolean complete() {
            return alive <= 1;
        }

        @Override
        protected double[] key(Side s) {
            boolean out = strokes[s.index] >= max;
            return new double[]{out ? 0 : 1, out ? outAt[s.index] : -strokes[s.index]};
        }

        @Override
        public String score(Side s) {
            return strokes[s.index] >= max ? "raus" : strokes[s.index] + "/" + max;
        }
    }

    // ================================================================ Tannenbaum

    public static class Tree extends TurnRules {
        /** Die Zahlen von der Spitze nach unten; Reihe n hat n Zahlen. */
        public final int[] cells;
        public final boolean[][] gone;
        private final boolean help;
        private final int[] left;
        private boolean over;

        private static final int[] ALL = {9, 1, 8, 2, 3, 7, 4, 4, 5, 6, 5, 5, 6, 6, 7, 3, 4, 6, 7, 7, 8};

        Tree(Game g) {
            super(g);
            cells = Arrays.copyOf(ALL, g.opts[0]);
            help = g.opts[1] == 1;
            gone = new boolean[sides.size()][cells.length];
            left = new int[sides.size()];
            for (int i = 0; i < left.length; i++) left[i] = cells.length;
        }

        private boolean strike(int s, int number) {
            for (int i = 0; i < cells.length; i++) {
                if (cells[i] == number && !gone[s][i]) {
                    gone[s][i] = true;
                    if (--left[s] == 0) over = true;
                    return true;
                }
            }
            return false;
        }

        @Override
        public List<Choice> choices(int pid, int v) {
            if (v != 9 && v != Game.KRANZ) return null;
            List<Choice> c = new ArrayList<>();
            int s = sideOf(pid).index;
            for (int n = 1; n <= 9; n++) {
                for (int i = 0; i < cells.length; i++) {
                    if (cells[i] == n && !gone[s][i]) {
                        c.add(new Choice(n, "" + n));
                        break;
                    }
                }
            }
            return c;
        }

        @Override
        protected String play(int s, Throw t) {
            boolean joker = t.v == 9 || t.v == Game.KRANZ;
            int n = joker ? t.x : t.wood();
            if (n == 0) return "nichts gestrichen";
            if (strike(s, n)) return (joker ? "Joker: " : "") + n + " gestrichen";
            if (help) {
                for (int k = 1; k < sides.size(); k++) {
                    int o = (s + k) % sides.size();
                    if (strike(o, n)) return n + " bei " + sides.get(o).name + " gestrichen";
                }
            }
            return n + " war schon weg";
        }

        @Override
        public String hint(int pid) {
            return "In die Vollen · alle neun oder Kranz ist ein Joker";
        }

        @Override
        public boolean complete() {
            return over;
        }

        @Override
        protected double[] key(Side s) {
            return new double[]{-left[s.index]};
        }

        @Override
        public String score(Side s) {
            return "" + left[s.index];
        }

        @Override
        public String detail(Side s) {
            return left[s.index] == 1 ? "noch 1 Zahl" : "noch " + left[s.index] + " Zahlen";
        }
    }

    // ================================================================ Bingo

    public static class Bingo extends TurnRules {
        public final int[][] card;
        public final boolean[][] marked;
        private static final int[][] LINES = {{0, 1, 2}, {3, 4, 5}, {6, 7, 8}, {0, 3, 6}, {1, 4, 7}, {2, 5, 8}, {0, 4, 8}, {2, 4, 6}};
        private final int need;
        private boolean over;

        Bingo(Game g) {
            super(g);
            need = g.opts[0];
            card = new int[sides.size()][9];
            marked = new boolean[sides.size()][9];
            for (Side s : sides) {
                List<Integer> n = new ArrayList<>();
                for (int i = 1; i <= 9; i++) n.add(i);
                // Dieselbe Karte auf allen Geräten: hängt nur vom Spiel und vom Platz ab
                Collections.shuffle(n, new Random(g.id * 31 + s.index * 7919L));
                for (int i = 0; i < 9; i++) card[s.index][i] = n.get(i);
            }
        }

        public int lines(int s) {
            int n = 0;
            for (int[] l : LINES) if (marked[s][l[0]] && marked[s][l[1]] && marked[s][l[2]]) n++;
            return n;
        }

        private int marks(int s) {
            int n = 0;
            for (boolean b : marked[s]) if (b) n++;
            return n;
        }

        @Override
        public List<Choice> choices(int pid, int v) {
            if (v != Game.KRANZ) return null;
            int s = sideOf(pid).index;
            List<Choice> c = new ArrayList<>();
            for (int n = 1; n <= 9; n++) for (int i = 0; i < 9; i++) if (card[s][i] == n && !marked[s][i]) c.add(new Choice(n, "" + n));
            return c;
        }

        @Override
        protected String play(int s, Throw t) {
            int n = t.v == Game.KRANZ ? t.x : t.wood();
            if (n == 0) return "nichts angekreuzt";
            for (int i = 0; i < 9; i++) {
                if (card[s][i] != n) continue;
                if (marked[s][i]) return n + " war schon angekreuzt";
                int before = lines(s);
                marked[s][i] = true;
                over = lines(s) >= need;
                return (t.v == Game.KRANZ ? "Joker: " : "") + n + " angekreuzt" + (lines(s) > before ? ", Bingo!" : "");
            }
            return "";
        }

        @Override
        public String hint(int pid) {
            return "In die Vollen · Kranz ist ein Joker";
        }

        @Override
        public boolean complete() {
            return over;
        }

        @Override
        protected double[] key(Side s) {
            return new double[]{lines(s.index), marks(s.index)};
        }

        @Override
        public String score(Side s) {
            int n = lines(s.index);
            return n == 1 ? "1 Reihe" : n + " Reihen";
        }

        @Override
        public String detail(Side s) {
            return marks(s.index) + " von 9 Zahlen";
        }
    }
}
