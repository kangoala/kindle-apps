import java.util.Arrays;
import java.util.Random;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

import de.bb6.kreuzwuerfel.game.Ai;
import de.bb6.kreuzwuerfel.game.Game;
import de.bb6.kreuzwuerfel.net.Session;

/** Test-Mitspieler-Tablet mit zwei Spielern: tritt dem WLAN-Spiel bei und spielt selbstständig. */
public class JoinBot {
    public static void main(String[] args) throws Exception {
        final int seconds = Integer.parseInt(args[1]);
        final ScheduledExecutorService ui = Executors.newSingleThreadScheduledExecutor();
        final Random rnd = new Random(3);
        final Session[] s = new Session[1];
        s[0] = Session.join(args[0], Arrays.asList("Robo", "Rita"), "bot-device", ui::execute);
        s[0].setListener(new Session.Listener() {
            public void onMessage(String t) {
                System.out.println("MSG " + t);
            }

            public void onChanged() {
                Game g = s[0].view();
                System.out.println("CHANGED " + s[0].status() + (g == null ? " lobby" : " phase=" + g.phase + " " + g.message));
            }
        });
        ui.scheduleAtFixedRate(() -> {
            Game g = s[0].view();
            if (g == null || g.phase == Game.OVER) return;
            for (int p = 0; p < g.n; p++) {
                if (s[0].isMine(p) && g.mustAct(p)) {
                    s[0].act(p, Ai.action(g), Ai.decide(g, p, rnd));
                    return;
                }
            }
        }, 500, 500, TimeUnit.MILLISECONDS);
        Thread.sleep(seconds * 1000L);
        s[0].close();
        Thread.sleep(500);
        System.exit(0);
    }
}
