package de.bb6.kegeln.game;

import java.util.ArrayList;
import java.util.List;

import de.bb6.kegeln.game.Game.Player;
import de.bb6.kegeln.game.Game.Throw;

/** Varianten, bei denen jeder Spieler für sich feste Durchgänge wirft. Die Reihenfolge der Spieler ist frei. */
public class RoundRules extends Rules {
    public static final int[] TARGETS = {14, 21, 28, 35, 42, 49};
    private static final String[] PLACE = {"", "Einer", "Zehner", "Hunderter"};

    private final Variant v;
    /** Zahl der Durchgänge und Würfe je Durchgang (0 = offen, Hennefer Treppe). */
    public final int rounds, size;
    private final List<List<List<Throw>>> data = new ArrayList<>(); // Spieler → Durchgang → Würfe

    RoundRules(Game g) {
        super(g);
        v = g.variant;
        for (int i = 0; i < g.players.size(); i++) data.add(new ArrayList<>());
        switch (v) {
            case VOLLE:
            case ABRAEUMEN:
            case WETTKAMPF:
                rounds = g.opts[0];
                size = g.opts[1];
                break;
            case HAUSNR_GROSS:
            case HAUSNR_KLEIN:
                rounds = g.opts[0];
                size = 3;
                break;
            case TREPPE:
                rounds = g.opts[0];
                size = 0;
                break;
            case POKER:
                rounds = g.opts[0];
                size = 5;
                break;
            case SIEBENER:
            case SECHSTAGE:
                rounds = 6;
                size = 2;
                break;
            default: // BERGTAL, FREI
                rounds = g.opts[0];
                size = 1;
        }
    }

    public List<List<Throw>> roundsOf(int pid) {
        for (int i = 0; i < g.players.size(); i++) if (g.players.get(i).id == pid) return data.get(i);
        return new ArrayList<>();
    }

    private boolean full(List<Throw> r) {
        return size == 0 ? !r.isEmpty() && r.get(r.size() - 1).wood() == 0 : r.size() >= size;
    }

    /** Fertige Durchgänge des Spielers. */
    public int finished(int pid) {
        List<List<Throw>> l = roundsOf(pid);
        return l.isEmpty() ? 0 : full(l.get(l.size() - 1)) ? l.size() : l.size() - 1;
    }

    /** Der angefangene Durchgang (leer, wenn der nächste erst beginnt). */
    private List<Throw> open(int pid) {
        List<List<Throw>> l = roundsOf(pid);
        return l.isEmpty() || full(l.get(l.size() - 1)) ? new ArrayList<>() : l.get(l.size() - 1);
    }

    /** true, wenn der Spieler mitten in einem Durchgang ist. */
    public boolean midRound(int pid) {
        return !open(pid).isEmpty();
    }

    @Override
    protected void apply(Throw t) {
        List<List<Throw>> l = roundsOf(t.pid);
        if (l.isEmpty() || full(l.get(l.size() - 1))) l.add(new ArrayList<>());
        l.get(l.size() - 1).add(t);
    }

    @Override
    public boolean canThrow(int pid) {
        return finished(pid) < rounds;
    }

    @Override
    public boolean complete() {
        for (Player p : g.players) if (canThrow(p.id)) return false;
        return true;
    }

    private boolean clearing(int thrown) {
        return v == Variant.ABRAEUMEN || v == Variant.TREPPE || (v == Variant.WETTKAMPF && thrown >= size / 2);
    }

    @Override
    public int standing(int pid) {
        List<Throw> r = open(pid);
        if (!clearing(r.size())) return 9;
        int st = 9;
        for (int i = v == Variant.WETTKAMPF ? size / 2 : 0; i < r.size(); i++) {
            st -= r.get(i).wood();
            if (st <= 0) st = 9;
        }
        return st;
    }

    @Override
    public List<Choice> choices(int pid, int val) {
        List<Choice> c = new ArrayList<>();
        if (v == Variant.HAUSNR_GROSS || v == Variant.HAUSNR_KLEIN) {
            boolean[] used = new boolean[4];
            for (Throw t : open(pid)) used[t.x] = true;
            for (int i = 3; i >= 1; i--) if (!used[i]) c.add(new Choice(i, PLACE[i]));
            return c;
        }
        if (v == Variant.SIEBENER && open(pid).size() == 1) {
            boolean[] used = new boolean[50];
            for (List<Throw> r : roundsOf(pid)) if (r.size() == 2) used[r.get(1).x] = true;
            int prod = open(pid).get(0).wood() * new Throw("", pid, val, 0).wood();
            for (int t : TARGETS) if (!used[t]) c.add(new Choice(t, t + " (Abstand " + Math.abs(t - prod) + ")"));
            return c;
        }
        return null;
    }

    private int digit(Throw t) {
        return v == Variant.HAUSNR_KLEIN && t.wood() == 0 ? 9 : t.wood();
    }

    private static int wood(List<Throw> r) {
        int s = 0;
        for (Throw t : r) s += t.wood();
        return s;
    }

    /** Punkte eines Durchgangs (index ab 0). */
    public int points(List<Throw> r, int index) {
        switch (v) {
            case TREPPE: {
                int hits = 0;
                for (Throw t : r) if (t.wood() > 0) hits++;
                return wood(r) * hits;
            }
            case BERGTAL:
                return index % 2 == 0 ? wood(r) : wood(r) == 0 ? -9 : -wood(r);
            case HAUSNR_GROSS:
            case HAUSNR_KLEIN: {
                int s = 0;
                for (Throw t : r) s += digit(t) * (t.x == 3 ? 100 : t.x == 2 ? 10 : 1);
                return s;
            }
            case SIEBENER:
                return r.size() < 2 ? 0 : Math.abs(r.get(1).x - r.get(0).wood() * r.get(1).wood());
            case SECHSTAGE:
                return g.opts[0] == 1 ? wood(r) * (index + 1) : wood(r);
            case POKER:
                return full(r) ? poker(r) : 0;
            case FREI:
                return r.get(0).x;
            default:
                return wood(r);
        }
    }

    static final String[] HANDS = {"nichts", "Zwilling", "2 Zwillinge", "Drilling", "Straße", "volles Haus", "Vierling", "Fünfling"};

    static int poker(List<Throw> r) {
        int[] n = new int[10];
        for (Throw t : r) n[t.wood()]++;
        int run = 0, best = 0;
        int[] c = new int[6]; // c[k] = wie viele Zahlen genau k-mal vorkommen
        for (int k : n) {
            run = k > 0 ? run + 1 : 0;
            best = Math.max(best, run);
            c[k]++;
        }
        if (c[5] > 0) return 7;
        if (c[4] > 0) return 6;
        if (c[3] > 0) return c[2] > 0 ? 5 : 3;
        if (best >= 5) return 4;
        return c[2];
    }

    public int total(int pid) {
        int s = 0, i = 0;
        for (List<Throw> r : roundsOf(pid)) s += points(r, i++);
        return s;
    }

    /** Überschrift eines Durchgangs in der Tabelle. */
    public String roundTitle(int i) {
        return v == Variant.BERGTAL ? (i + 1) + (i % 2 == 0 ? " ▲" : " ▼") : v == Variant.SECHSTAGE ? "Tag " + (i + 1)
                : v == Variant.WETTKAMPF ? "Bahn " + (i + 1) : "" + (i + 1);
    }

    /** Ergebnis eines Durchgangs in Worten. */
    public String roundText(List<Throw> r, int index) {
        switch (v) {
            case HAUSNR_GROSS:
            case HAUSNR_KLEIN: {
                char[] c = {'_', '_', '_'};
                for (Throw t : r) c[3 - t.x] = (char) ('0' + digit(t));
                return new String(c);
            }
            case SIEBENER:
                return r.size() < 2 ? "…" : r.get(0).wood() * r.get(1).wood() + " bei " + r.get(1).x + ": −" + points(r, index);
            case POKER:
                return full(r) ? HANDS[poker(r)] : texts(r);
            case WETTKAMPF: {
                int half = Math.min(size / 2, r.size());
                return wood(r.subList(0, half)) + " + " + wood(r.subList(half, r.size())) + " = " + wood(r);
            }
            default:
                return ("" + points(r, index)).replace('-', '−');
        }
    }

    private boolean low() {
        return v == Variant.HAUSNR_KLEIN || v == Variant.SIEBENER || (v == Variant.FREI && g.opts[1] == 1);
    }

    /** Summe der Seite; bei verschieden großen Mannschaften der Durchschnitt je Spieler. */
    private double sum(Side s) {
        double t = 0;
        for (Player p : s.members) t += total(p.id);
        if (uneven) t /= s.members.size();
        if (v == Variant.SECHSTAGE && g.opts[0] == 0) for (int d = 0; d < rounds; d++) if (dayWinner(s, d)) t += 2;
        return t;
    }

    private double day(Side s, int d) {
        double t = 0;
        for (Player p : s.members) t += wood(roundsOf(p.id).get(d));
        return t / s.members.size();
    }

    /** Tagessieger stehen erst fest, wenn alle diesen Tag gespielt haben. Bei Gleichstand bekommen alle Besten die Punkte. */
    private boolean dayWinner(Side s, int d) {
        if (sides.size() < 2) return false;
        for (Player p : g.players) if (finished(p.id) <= d) return false;
        for (Side o : sides) if (day(o, d) > day(s, d) + 1e-9) return false;
        return true;
    }

    @Override
    protected double[] key(Side s) {
        double thrown = 0, wood = 0;
        for (Player p : s.members) {
            for (List<Throw> r : roundsOf(p.id)) {
                thrown += r.size();
                wood += wood(r);
            }
        }
        thrown /= s.members.size();
        // Gewinnt die kleinste Zahl, steht vorn, wer schon mehr geworfen hat; sonst führte, wer noch gar nicht dran war
        if (low()) return new double[]{thrown, -sum(s)};
        if (v == Variant.POKER) return new double[]{sum(s), wood / s.members.size()};
        return new double[]{sum(s)};
    }

    @Override
    public String score(Side s) {
        return (uneven ? "Ø " : "") + num(sum(s));
    }

    @Override
    public String detail(Side s) {
        StringBuilder b = new StringBuilder();
        if (s.members.size() > 1) {
            for (Player p : s.members) b.append(b.length() > 0 ? " · " : "").append(p.name).append(" ").append(total(p.id));
        } else {
            List<List<Throw>> l = roundsOf(s.members.get(0).id);
            for (int i = Math.max(0, l.size() - 5); i < l.size(); i++) {
                if (b.length() > 0) b.append(" · ");
                else if (i > 0) b.append("… ");
                b.append(roundText(l.get(i), i));
            }
        }
        if (v == Variant.SECHSTAGE && g.opts[0] == 0) {
            int n = 0;
            for (int d = 0; d < rounds; d++) if (dayWinner(s, d)) n++;
            if (n > 0) b.append(" · ").append(n == 1 ? "1 Tagessieg" : n + " Tagessiege");
        }
        return b.toString();
    }

    @Override
    public String hint(int pid) {
        List<Throw> r = open(pid);
        int n = finished(pid) + 1;
        if (v == Variant.FREI) return "Runde " + n + " von " + rounds;
        if (v == Variant.BERGTAL) return "Runde " + n + " von " + rounds + (n % 2 == 1 ? " · ▲ Berg: möglichst viel" : " · ▼ Tal: möglichst wenig");
        String s = (v == Variant.WETTKAMPF ? "Bahn " : v == Variant.SECHSTAGE ? "Tag " : "Durchgang ") + n + " von " + rounds
                + " · Wurf " + (r.size() + 1) + (size > 0 ? " von " + size : "");
        if (v == Variant.WETTKAMPF) s += clearing(r.size()) ? " · Abräumen" : " · Volle";
        if (clearing(r.size())) s += standing(pid) == 9 ? " · volles Bild" : " · es stehen noch " + standing(pid);
        if (!r.isEmpty() && (v == Variant.HAUSNR_GROSS || v == Variant.HAUSNR_KLEIN)) s += " · bisher " + roundText(r, n - 1);
        if (!r.isEmpty() && (v == Variant.POKER || v == Variant.SIEBENER || v == Variant.VOLLE || v == Variant.SECHSTAGE)) s += " · bisher " + texts(r);
        return s;
    }

    public static String texts(List<Throw> r) {
        StringBuilder b = new StringBuilder();
        for (Throw t : r) b.append(b.length() > 0 ? " " : "").append(t.text());
        return b.toString();
    }
}
