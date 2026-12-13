import java.util.Random;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import de.bb6.irrgarten.game.Ai;
import de.bb6.irrgarten.game.Game;
import de.bb6.irrgarten.net.Session;

/** Test-Mitspieler für den Emulator-Test: tritt dem WLAN-Spiel bei und spielt selbstständig. */
public class JoinBot {
    public static void main(String[] args) throws Exception {
        final String addr = args[0];
        final int seconds = Integer.parseInt(args[1]);
        final ExecutorService ui = Executors.newSingleThreadExecutor();
        final Random rnd = new Random(3);
        final Session[] s = new Session[1];
        final String[] lastKey = {""};
        Session.Poster poster = new Session.Poster() {
            public void post(Runnable r) {
                ui.execute(r);
            }
        };
        s[0] = Session.join(addr, "Robo", "bot-device", poster);
        s[0].setListener(new Session.Listener() {
            public void onMessage(String t) {
                System.out.println("MSG " + t);
            }

            public void onChanged() {
                Game g = s[0].view();
                System.out.println("CHANGED status=" + s[0].status() + " lobby=" + s[0].lobbyNames()
                        + (g == null ? "" : " phase=" + g.phase + " current=" + g.current + " me=" + s[0].me()));
                if (g == null) return;
                StringBuilder cards = new StringBuilder();
                for (int p = 0; p < g.players(); p++) cards.append(g.cards.get(p)).append(' ');
                System.out.println("  sichtbare Karten: " + cards);
                if (g.current != s[0].me() || g.phase == Game.OVER) return;
                String key = g.phase + "/" + g.turns + "/" + g.pushCount;
                if (key.equals(lastKey[0])) return;
                lastKey[0] = key;
                try {
                    Thread.sleep(1500);
                } catch (InterruptedException ignored) {
                }
                if (g.phase == Game.PUSH) {
                    Ai.Plan p = Ai.plan(g, rnd, true);
                    for (int k = 0; k < p.rotations; k++) s[0].act("rot", -1);
                    s[0].act("push", p.slot);
                } else if (g.phase == Game.MOVE) {
                    s[0].act("move", Ai.moveTarget(g));
                }
            }
        });
        Thread.sleep(seconds * 1000L);
        s[0].close();
        Thread.sleep(500);
        System.exit(0);
    }
}
