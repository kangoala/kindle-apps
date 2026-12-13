import de.bb6.staedtereise.game.*;
import java.util.*;

/** Spielt viele Partien mit einfachen Computer-Spielern durch und prüft, dass alles endet. */
public class SimTest {
    public static void main(String[] a) throws Exception {
        int games = a.length > 0 ? Integer.parseInt(a[0]) : 200;
        long totalTurns = 0; int maxTurns = 0; int smartWins = 0, cozyWins = 0;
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
            for (Engine.Player p : e.players) p.bot = 1 + p.id % 2; // abwechselnd gemütlich / schlau
            while (!Engine.OVER.equals(e.phase)) {
                if (++turns > 40000) throw new RuntimeException("endet nicht");
                Ai.act(e);
                e.view("d0");
            }
            turns /= 2;
            for (Engine.Player p : e.players) { if (p.rank == 1) { if (p.bot == 2) smartWins++; else cozyWins++; } }
            int rounds = turns / n;
            totalTurns += rounds; maxTurns = Math.max(maxTurns, rounds);
            if (g < 6) System.out.println("Spiel " + g + ": " + n + " Spieler, " + c.targets + " Ziele, Runden " + rounds);
            Engine.fromJson(e.toJson());
        }
        System.out.println("Siege schlau: " + smartWins + ", gemütlich: " + cozyWins);
        System.out.println("OK – " + games + " Spiele, Runden im Schnitt " + totalTurns / games + ", höchstens " + maxTurns);
    }

}
