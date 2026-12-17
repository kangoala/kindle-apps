import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import de.bb6.grips.game.Board;
import de.bb6.grips.game.Game;
import de.bb6.grips.net.Session;

/** Test-Mitspieler (zwei Spieler an einem Tablet) für den Emulator-Test: tritt dem WLAN-Spiel bei und spielt selbstständig. */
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
        s[0] = Session.join(addr, java.util.Arrays.asList("Robo", "Robi"), "bot-device", poster);
        s[0].setListener(new Session.Listener() {
            public void onMessage(String t) {
                System.out.println("MSG " + t);
            }

            public void onChanged() {
                Game g = s[0].view();
                System.out.println("CHANGED status=" + s[0].status() + " lobby=" + s[0].lobbyNames()
                        + (g == null ? "" : " phase=" + g.phase + " current=" + g.current + " me=" + s[0].me()
                        + " q=" + g.qText + " right=" + g.qRight + " answer=" + g.qAnswer));
                if (g == null || g.phase == Game.OVER) return;
                                boolean chooseByMe = g.phase == Game.CHOOSE_CAT && s[0].owns(g.chooser >= 0 ? g.chooser : g.current);
                if (!s[0].owns(g.current) && !chooseByMe) return;
                String key = g.phase + "/" + g.current + "/" + g.turns + "/" + g.die + "/" + g.pos[g.current] + "/" + g.qRevealed;
                if (key.equals(lastKey[0])) return;
                lastKey[0] = key;
                try {
                    Thread.sleep(Integer.getInteger("botdelay", 1500));
                } catch (InterruptedException ignored) {
                }
                switch (g.phase) {
                    case Game.ROLL:
                        s[0].act("roll", -1);
                        break;
                    case Game.MOVE: {
                        List<Integer> t = new ArrayList<>(g.targets());
                        int pick = t.get(rnd.nextInt(t.size()));
                        for (int f : t) if (Board.type[f] == Board.STONE) pick = f;
                        s[0].act("move", pick);
                        break;
                    }
                    case Game.CHOOSE_CAT:
                        s[0].act("cat", rnd.nextInt(6));
                        break;
                    case Game.QUESTION:
                        if (g.choice) s[0].act("answer", rnd.nextInt(4));
                        else if (!g.qRevealed) s[0].act("reveal", -1);
                        else s[0].act("judge", rnd.nextInt(2));
                        break;
                    case Game.RESULT:
                        s[0].act("done", -1);
                        break;
                }
            }
        });
        Thread.sleep(seconds * 1000L);
        s[0].close();
        Thread.sleep(500);
        System.exit(0);
    }
}
