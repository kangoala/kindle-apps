package de.bb6.kegeln.game;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

import de.bb6.kegeln.game.Game.Player;
import de.bb6.kegeln.game.Game.Throw;

/** Rechnet ein Spiel aus seiner Wurfliste durch: wer ist dran, was ist erlaubt, wie steht es. */
public abstract class Rules {
    /** Eine Mannschaft oder, ohne Mannschaften, ein einzelner Spieler. */
    public static class Side {
        public final int index;
        /** Nummer für die Farbe. */
        public final int color;
        public final String name;
        public final List<Player> members = new ArrayList<>();

        Side(int index, int color, String name) {
            this.index = index;
            this.color = color;
            this.name = name;
        }
    }

    public static class Choice {
        public final int x;
        public final String label;

        Choice(int x, String label) {
            this.x = x;
            this.label = label;
        }
    }

    /** Ein Wurf im Protokoll mit dem, was er bewirkt hat. */
    public static class Note {
        public final Throw t;
        public final String text;

        Note(Throw t, String text) {
            this.t = t;
            this.text = text;
        }
    }

    public final Game g;
    public final List<Side> sides = new ArrayList<>();
    public final List<Note> notes = new ArrayList<>();
    /** Erster Fehler in der Wurfliste, sonst null. */
    public String error;
    protected final boolean uneven;

    protected Rules(Game g) {
        this.g = g;
        if (g.teams == 0) {
            for (int i = 0; i < g.players.size(); i++) {
                Side s = new Side(i, i, g.players.get(i).name);
                s.members.add(g.players.get(i));
                sides.add(s);
            }
        } else {
            for (int t = 0; t < g.teams; t++) {
                Side s = new Side(sides.size(), t, g.teamNames[t]);
                for (Player p : g.players) if (p.team == t) s.members.add(p);
                if (!s.members.isEmpty()) sides.add(s);
            }
        }
        boolean u = false;
        for (Side s : sides) if (s.members.size() != sides.get(0).members.size()) u = true;
        uneven = u;
    }

    public static Rules of(Game g) {
        Rules r;
        switch (g.variant) {
            case AERGERN:
            case PARTIE51:
            case AB15:
                r = new TurnRules.Race(g);
                break;
            case FUCHSJAGD:
                r = new TurnRules.Fox(g);
                break;
            case IMMERMEHR:
                r = new TurnRules.Chain(g);
                break;
            case SARG:
                r = new TurnRules.Coffin(g);
                break;
            case TANNENBAUM:
                r = new TurnRules.Tree(g);
                break;
            case BINGO:
                r = new TurnRules.Bingo(g);
                break;
            default:
                r = new RoundRules(g);
        }
        for (Throw t : g.log) {
            r.error = r.check(t);
            if (r.error != null) break;
            r.apply(t);
        }
        return r;
    }

    private String check(Throw t) {
        if (g.player(t.pid) == null) return "Diesen Spieler gibt es nicht mehr.";
        if (complete()) return "Das Spiel ist schon entschieden.";
        if (!canThrow(t.pid)) return g.variant.ordered ? g.player(t.pid).name + " ist gerade nicht dran." : g.player(t.pid).name + " hat schon alle Würfe.";
        if (g.variant == Variant.FREI) return t.v == Game.POINTS && Math.abs(t.x) <= 9999 ? null : "Ungültige Punkte.";
        int st = standing(t.pid);
        if (t.v < 0 || t.v > Game.PUDEL || (t.v <= 9 && t.v > st) || (t.v == Game.KRANZ && st < 9)) return "So viele Kegel stehen nicht mehr.";
        List<Choice> c = choices(t.pid, t.v);
        if (c == null) return null;
        for (Choice k : c) if (k.x == t.x) return null;
        return "Diese Auswahl ist nicht mehr frei.";
    }

    protected abstract void apply(Throw t);

    public abstract boolean canThrow(int pid);

    /** Wer reihum als Nächster wirft; 0 = freie Reihenfolge oder Spiel vorbei. */
    public int turn() {
        return 0;
    }

    /** Wie viele Kegel für den nächsten Wurf stehen. */
    public int standing(int pid) {
        return 9;
    }

    /** Muss man sich nach diesem Wurf entscheiden? null = nein. */
    public List<Choice> choices(int pid, int v) {
        return null;
    }

    /** Kurzer Hinweis zum nächsten Wurf dieses Spielers. */
    public abstract String hint(int pid);

    public abstract boolean complete();

    /** Wertung zum Sortieren, das Wichtigste zuerst; größer ist besser. */
    protected abstract double[] key(Side s);

    public abstract String score(Side s);

    /** Zusatz unter dem Namen, darf leer sein. */
    public String detail(Side s) {
        return "";
    }

    public final Side sideOf(int pid) {
        for (Side s : sides) for (Player p : s.members) if (p.id == pid) return s;
        return null;
    }

    public final int compare(Side a, Side b) {
        double[] x = key(a), y = key(b);
        for (int i = 0; i < x.length; i++) {
            if (Math.abs(x[i] - y[i]) > 1e-9) return x[i] > y[i] ? -1 : 1;
        }
        return 0;
    }

    public final List<Side> ranking() {
        List<Side> l = new ArrayList<>(sides);
        Collections.sort(l, this::compare);
        return l;
    }

    /** Platz mit Gleichstand (1, 1, 3 …). */
    public final int rank(Side s) {
        int r = 1;
        for (Side o : sides) if (compare(o, s) < 0) r++;
        return r;
    }

    protected static String num(double d) {
        return Math.abs(d - Math.rint(d)) < 1e-9 ? "" + Math.round(d) : String.format(Locale.GERMANY, "%.1f", d);
    }

    // ---------------------------------------------------------------- Statistik

    /** Würfe, Holz, Neuner, Kränze, Pudel. */
    public final int[] stats(int pid) {
        int[] s = new int[5];
        for (Throw t : g.log) {
            if (t.pid != pid) continue;
            s[0]++;
            s[1] += t.wood();
            if (t.v == 9) s[2]++;
            if (t.v == Game.KRANZ) s[3]++;
            if (t.v == Game.PUDEL) s[4]++;
        }
        return s;
    }
}
