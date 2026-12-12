import de.bb6.boersenspiel.net.GameSession;
import org.json.JSONArray;
import org.json.JSONObject;

/** Test-Mitspieler: verbindet sich mit dem Gastgeber (z. B. Emulator) und spielt automatisch. */
public class JoinBot {
    public static void main(String[] a) throws Exception {
        GameSession.Poster p = new GameSession.Poster() { public void post(Runnable r) { r.run(); } };
        GameSession s = GameSession.join(a.length > 0 ? a[0] : "127.0.0.1", "Robo", "bot-device", p);
        long end = System.currentTimeMillis() + Long.parseLong(a.length > 1 ? a[1] : "240") * 1000;
        int n = 0;
        while (System.currentTimeMillis() < end) {
            Thread.sleep(2500);
            JSONObject v = s.view();
            System.out.println("status=" + s.status() + " connected=" + s.isConnected() + " game=" + (v != null)
                    + (v != null ? " phase=" + v.optString("phase") : ""));
            if (v == null || "OVER".equals(v.getString("phase"))) continue;
            JSONArray mine = v.getJSONArray("mine");
            if (mine.length() == 0) continue;
            int me = mine.getInt(0);
            JSONArray debts = v.getJSONArray("debts");
            for (int i = 0; i < debts.length(); i++) {
                if (debts.getJSONObject(i).optBoolean("own")) {
                    JSONObject g = new JSONObject(); g.put("pid", me); g.put("a", "giveback");
                    s.act(g);
                    System.out.println("bot gave back");
                }
            }
            if (debts.length() > 0 || v.getInt("current") != me) continue;
            JSONObject act = new JSONObject();
            act.put("pid", me);
            String phase = v.getString("phase");
            JSONArray hand = null;
            JSONArray ps = v.getJSONArray("players");
            for (int i = 0; i < ps.length(); i++) if (ps.getJSONObject(i).getInt("id") == me) hand = ps.getJSONObject(i).getJSONArray("hand");
            if ("DECIDE".equals(phase)) {
                if (n++ % 3 == 2) {
                    act.put("a", "skip");
                    s.act(act);
                    Thread.sleep(800);
                    JSONObject t = new JSONObject(); t.put("pid", me); t.put("a", "trade"); t.put("company", 1); t.put("qty", 3);
                    s.act(t);
                    Thread.sleep(800);
                    JSONObject e = new JSONObject(); e.put("pid", me); e.put("a", "end");
                    s.act(e);
                    System.out.println("bot traded");
                } else {
                    act.put("a", "draw");
                    s.act(act);
                    System.out.println("bot drew");
                }
            } else if ("RISK".equals(phase)) {
                act.put("a", "reveal");
                s.act(act);
                System.out.println("bot revealed risk");
            } else if ("CHOOSE".equals(phase)) {
                if (hand == null || hand.length() == 0) {
                    act.put("a", "end");
                    s.act(act);
                    continue;
                }
                JSONObject card = hand.getJSONObject(0);
                act.put("a", "play");
                act.put("card", card.getInt("id"));
                act.put("target", "KURS".equals(card.getString("type")) ? (card.getInt("c") + 1) % 4 : 2);
                s.act(act);
                System.out.println("bot played " + card.getString("text"));
            } else if ("TRADE".equals(phase)) {
                act.put("a", "end");
                s.act(act);
            }
        }
        System.exit(0);
    }
}
