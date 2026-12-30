import java.util.Arrays;

import de.bb6.minigolf.game.Round;
import de.bb6.minigolf.net.Session;

/** Test-Tablet mit zwei Spielern: tritt bei und trägt nach und nach Schläge ein. */
public class JoinBot {
    public static void main(String[] a) throws Exception {
        Session s = Session.join(a[0], Arrays.asList("Robo", "Rita"), "bot-device", Runnable::run);
        for (int i = 0; i < Integer.parseInt(a[1]); i++) {
            Thread.sleep(1000);
            s.connect();
            Round r = s.view();
            if (r == null || r.done) continue;
            outer:
            for (int h = 0; h < 8; h++)
                for (Round.Player p : r.players)
                    if (s.mayEdit(p) && p.s[h] == 0) {
                        s.set(p.id, h, 1 + (h * 5 + p.id) % 6);
                        break outer;
                    }
        }
        System.exit(0);
    }
}
