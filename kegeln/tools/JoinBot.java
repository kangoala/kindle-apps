import java.util.Arrays;
import java.util.List;
import java.util.Random;

import de.bb6.kegeln.game.Game;
import de.bb6.kegeln.game.Rules;
import de.bb6.kegeln.net.Session;

/** Test-Gerät mit zwei Spielern: tritt bei und trägt nach und nach Würfe für seine Spieler ein. */
public class JoinBot {
    public static void main(String[] a) throws Exception {
        Session s = Session.join(a[0], Arrays.asList("Robo", "Rita"), "bot-device", Runnable::run);
        Random rnd = new Random(5);
        for (int i = 0; i < Integer.parseInt(a[1]); i++) {
            Thread.sleep(1000);
            s.connect();
            Game g = s.view();
            if (g == null || g.done) continue;
            Rules r = Rules.of(g);
            for (Game.Player p : g.players) {
                if (!p.dev.equals("bot-device") || r.complete() || !r.canThrow(p.id) || g.count(p.id) >= 6) continue;
                int v = Math.min(r.standing(p.id), 3 + rnd.nextInt(6));
                List<Rules.Choice> c = r.choices(p.id, v);
                System.out.println(p.name + " " + v + " " + s.op(g.opAdd("bot" + i, p.id, v, c == null ? 0 : c.get(0).x)));
                break;
            }
        }
        System.exit(0);
    }
}
