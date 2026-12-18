import java.util.Arrays;
import java.util.Random;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

import de.bb6.viehmarkt.game.Ai;
import de.bb6.viehmarkt.game.Game;
import de.bb6.viehmarkt.net.Session;

/** Test-Mitspieler-Tablet für den Emulator-Test: tritt dem WLAN-Spiel bei und spielt selbstständig. */
public class JoinBot {
    public static void main(String[] args) throws Exception {
        final String addr = args[0];
        final int seconds = Integer.parseInt(args[1]);
        final ScheduledExecutorService ui = Executors.newSingleThreadScheduledExecutor();
        final Random rnd = new Random(3);
        final Session[] s = new Session[1];
        final long[] lastSerial = {-1}, lastBid = {0}, lastAct = {0};
        final String[] lastKey = {""};
        s[0] = Session.join(addr, Arrays.asList("Robo"), "bot-device", ui::execute);
        s[0].setListener(new Session.Listener() {
            public void onMessage(String t) {
                System.out.println("MSG " + t);
            }

            public void onChanged() {
                Game g = s[0].view();
                System.out.println("CHANGED status=" + s[0].status()
                        + (g == null ? " lobby" : " phase=" + g.phase + " current=" + g.current + " msg=" + g.message));
            }
        });
        ui.scheduleAtFixedRate(() -> {
            Game g = s[0].view();
            if (g == null || g.phase == Game.OVER) return;
            long now = System.currentTimeMillis();
            if (g.bidSerial != lastSerial[0]) {
                lastSerial[0] = g.bidSerial;
                lastBid[0] = now;
            }
            String key = g.phase + "/" + g.turns + "/" + g.bidSerial + "/" + g.tieRound;
            if (key.equals(lastKey[0]) && now - lastAct[0] < 4000) return;
            if (now - lastAct[0] < 1500) return;
            for (int p = 0; p < g.n; p++) {
                if (!s[0].isMine(p)) continue;
                Ai.Move m = Ai.decide(g, p, rnd);
                if (m == null && g.phase == Game.AUCTION && g.current == p && !g.cdActive && now - lastBid[0] > 4000)
                    m = new Ai.Move("countdown", 0, null);
                if (m != null) {
                    System.out.println("BOT " + g.names[p] + " -> " + m.a + " " + m.v + " " + m.cards);
                    s[0].act(p, m.a, m.v, m.cards);
                    lastKey[0] = key;
                    lastAct[0] = now;
                    return;
                }
            }
        }, 1, 1, TimeUnit.SECONDS);
        Thread.sleep(seconds * 1000L);
        s[0].close();
        Thread.sleep(500);
        System.exit(0);
    }
}
