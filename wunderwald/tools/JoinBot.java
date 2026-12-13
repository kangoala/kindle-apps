import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import de.bb6.wunderwald.game.Board;
import de.bb6.wunderwald.game.Game;
import de.bb6.wunderwald.net.Session;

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
        List<String> names = new ArrayList<>();
        names.add("Robo");
        if (args.length > 2) names.add(args[2]);
        s[0] = Session.join(addr, names, "bot-device", poster);
        s[0].setListener(new Session.Listener() {
            public void onMessage(String t) {
                System.out.println("MSG " + t);
            }

            public void onChanged() {
                Game g = s[0].view();
                System.out.println("CHANGED status=" + s[0].status() + " lobby=" + s[0].lobbyNames()
                        + (g == null ? "" : " phase=" + g.phase + " current=" + g.current + " me=" + s[0].me()));
                if (g == null || !s[0].isMine(g.current) || g.phase == Game.OVER) return;
                String key = g.phase + "/" + g.current + "/" + g.turns + "/" + g.d1 + g.d2 + "/" + g.pos[g.current] + "/" + g.deck.size();
                if (key.equals(lastKey[0])) return;
                lastKey[0] = key;
                try {
                    Thread.sleep(1500);
                } catch (InterruptedException ignored) {
                }
                Board b = g.board;
                switch (g.phase) {
                    case Game.ROLL:
                        s[0].act("roll", -1);
                        break;
                    case Game.MOVE: {
                        Set<Integer> t = g.targets();
                        int pick = -1;
                        for (int f : t) if (b.type.get(f) == Board.TREE) pick = f;
                        if (t.contains(b.castle)) pick = b.castle;
                        if (pick < 0) {
                            List<Integer> l = new ArrayList<>(t);
                            pick = l.get(rnd.nextInt(l.size()));
                        }
                        s[0].act("move", pick);
                        break;
                    }
                    case Game.PEEK_ANY:
                    case Game.GUESS:
                        s[0].act("tree", rnd.nextInt(b.trees()));
                        break;
                    case Game.PEEK:
                        System.out.println("BOT PEEK sees symbol " + g.treeSymbol[g.peekTree]);
                        s[0].act("done", -1);
                        break;
                    case Game.REVEAL:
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
