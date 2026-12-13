import de.bb6.staedtereise.game.*;
import java.util.*;

/** Spielt viele Partien mit einfachen Computer-Spielern durch und prüft, dass alles endet. */
public class SimTest {
    public static void main(String[] a) throws Exception {
        int games = a.length > 0 ? Integer.parseInt(a[0]) : 200;
        long totalTurns = 0; int maxTurns = 0;
        Board b = Board.INSTANCE;
        for (int g = 0; g < games; g++) {
            Config c = new Config();
            c.targets = Config.TARGET_CHOICES[g % Config.TARGET_CHOICES.length];
            c.flights = g % 2 == 0; c.sixAgain = g % 3 == 0;
            List<String[]> ps = new ArrayList<>();
            int n = 2 + g % 5;
            for (int i = 0; i < n; i++) ps.add(new String[]{"P" + i, "d" + i});
            Engine e = new Engine(c, ps, g);
            Set<Integer> used = new HashSet<>();
            for (Engine.Player p : e.players) { if (!used.add(p.home)) throw new RuntimeException("doppelt"); for (int t : p.targets) if (!used.add(t)) throw new RuntimeException("doppelt"); if (p.targets.length != c.targets) throw new RuntimeException("zu wenig"); }
            int turns = 0;
            while (!Engine.OVER.equals(e.phase)) {
                if (++turns > 20000) throw new RuntimeException("endet nicht");
                Engine.Player p = e.currentPlayer();
                int goal = nextGoal(e, p);
                if (e.canFly(p)) {
                    int[] dHere = b.distances(goal);
                    int best = -1;
                    for (int ci = 0; ci < b.cityCount; ci++) if (b.airport[ci] && ci != p.pos && dHere[ci] + 8 < dHere[p.pos] && (best < 0 || dHere[ci] < dHere[best])) best = ci;
                    if (best >= 0) { e.fly(p.id, best); continue; }
                }
                e.roll(p.id);
                if (e.reach().isEmpty()) throw new RuntimeException("keine Züge");
                int[] d = b.distances(goal);
                int bestN = -1;
                for (int node : e.reach().keySet()) if (bestN < 0 || d[node] < d[bestN]) bestN = node;
                e.move(p.id, bestN);
                e.view("d0");
            }
            int rounds = turns / n;
            totalTurns += rounds; maxTurns = Math.max(maxTurns, rounds);
            if (g < 6) System.out.println("Spiel " + g + ": " + n + " Spieler, " + c.targets + " Ziele, Runden " + rounds);
            Engine.fromJson(e.toJson());
        }
        System.out.println("OK – " + games + " Spiele, Runden im Schnitt " + totalTurns / games + ", höchstens " + maxTurns);
    }

    static int nextGoal(Engine e, Engine.Player p) {
        int[] d = e.board.distances(p.pos);
        int best = -1;
        for (int k = 0; k < p.targets.length; k++) if (!p.visited[k] && (best < 0 || d[p.targets[k]] < d[best])) best = p.targets[k];
        return best < 0 ? p.home : best;
    }
}
