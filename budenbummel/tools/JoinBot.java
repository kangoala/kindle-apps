import java.util.Arrays;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import de.bb6.budenbummel.game.Ai;
import de.bb6.budenbummel.game.Game;
import de.bb6.budenbummel.net.Session;

/**
 * Test-Tablet für den Emulator-Test: tritt dem WLAN-Spiel mit ZWEI Kindern („Robo“ und „Rita“)
 * an einem Tablet bei und spielt deren Züge selbstständig.
 */
public class JoinBot {
    public static void main(String[] args) throws Exception {
        final String addr = args[0];
        final int seconds = Integer.parseInt(args[1]);
        final long delay = args.length > 2 ? Long.parseLong(args[2]) : 1200;
        final ExecutorService ui = Executors.newSingleThreadExecutor();
        final Session[] s = new Session[1];
        final String[] lastKey = {""};
        Session.Poster poster = new Session.Poster() {
            public void post(Runnable r) {
                ui.execute(r);
            }
        };
        s[0] = Session.join(addr, Arrays.asList("Robo", "Rita"), "bot-device", poster);
        s[0].setListener(new Session.Listener() {
            public void onMessage(String t) {
                System.out.println("MSG " + t);
            }

            public void onChanged() {
                Game g = s[0].view();
                System.out.println("CHANGED status=" + s[0].status() + " lobby=" + s[0].lobbyEntries().size()
                        + (g == null ? "" : " phase=" + g.phase + " current=" + g.current + " money=" + Arrays.toString(g.money)));
                if (!s[0].isConnected() && !s[0].wasRejected()) {
                    // wie die App: nach kurzer Pause selbst neu verbinden
                    try {
                        Thread.sleep(4000);
                    } catch (InterruptedException ignored) {
                    }
                    if (!s[0].isConnected()) s[0].connect();
                    return;
                }
                if (g == null || g.phase == Game.OVER || !s[0].isMine(g.current)) return;
                String key = g.turns + "/" + g.phase + "/" + g.message.hashCode();
                if (key.equals(lastKey[0])) return;
                lastKey[0] = key;
                try {
                    Thread.sleep(delay);
                } catch (InterruptedException ignored) {
                }
                Object[] a = Ai.next(g);
                if (a != null) s[0].act((String) a[0], (Integer) a[1]);
            }
        });
        Thread.sleep(seconds * 1000L);
        s[0].close();
        Thread.sleep(500);
        System.exit(0);
    }
}
