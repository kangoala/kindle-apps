import de.bb6.boersenspiel.net.GameSession;
import org.json.JSONArray;
import org.json.JSONObject;

/** Test-Mitspieler: verbindet sich mit dem Gastgeber (z. B. Emulator) und spielt automatisch. */
public class JoinBot {
    public static void main(String[] a) throws Exception {
        GameSession.Poster p = new GameSession.Poster() { public void post(Runnable r) { r.run(); } };
        GameSession s = GameSession.join(a.length > 0 ? a[0] : "127.0.0.1", "Robo", "bot-device", p);
        long end = System.currentTimeMillis() + Long.parseLong(a.length > 1 ? a[1] : "240") * 1000;
        int lastTurn = -1, n = 0;
        while (System.currentTimeMillis() < end) {
            Thread.sleep(1500);
            System.out.println("status=" + s.status() + " connected=" + s.isConnected() + " lobby=" + (s.lobbyView() != null) + " game=" + (s.view() != null));
            JSONObject v = s.view();
            if (v == null) continue;
            int cur = v.getInt("current");
            boolean mine = v.getJSONArray("mine").toString().contains(String.valueOf(cur)) && v.getJSONArray("mine").length() > 0
                    && v.getJSONArray("mine").getInt(0) == cur;
            if (!mine || "OVER".equals(v.getString("phase")) || v.getInt("turnNo") == lastTurn) continue;
            Thread.sleep(2500);
            lastTurn = v.getInt("turnNo");
            JSONArray ps = v.getJSONArray("players");
            JSONArray hand = null;
            for (int i = 0; i < ps.length(); i++) if (ps.getJSONObject(i).getInt("id") == cur) hand = ps.getJSONObject(i).getJSONArray("hand");
            JSONObject act = new JSONObject();
            act.put("pid", cur);
            if (n++ % 3 == 2) {
                act.put("a", "skip");
                s.act(act);
                Thread.sleep(800);
                JSONObject t = new JSONObject(); t.put("pid", cur); t.put("a", "trade"); t.put("company", 1); t.put("qty", 3);
                s.act(t);
                Thread.sleep(800);
                JSONObject e = new JSONObject(); e.put("pid", cur); e.put("a", "end");
                s.act(e);
                System.out.println("bot traded");
                continue;
            }
            act.put("a", "draw");
            s.act(act);
            Thread.sleep(1500);
            v = s.view();
            ps = v.getJSONArray("players");
            for (int i = 0; i < ps.length(); i++) if (ps.getJSONObject(i).getInt("id") == cur) hand = ps.getJSONObject(i).getJSONArray("hand");
            JSONObject play = new JSONObject();
            play.put("pid", cur);
            if (hand == null || hand.length() == 0) {
                play.put("a", "end");
                s.act(play);
                continue;
            }
            JSONObject card = hand.getJSONObject(0);
            play.put("a", "play");
            play.put("card", card.getInt("id"));
            play.put("target", 2);
            if (card.optBoolean("split")) {
                JSONArray sp = new JSONArray();
                int c = card.getInt("c");
                int other = (c + 1) % 4;
                for (int i = 0; i < 4; i++) sp.put(i == other ? Math.abs(card.getInt("a")) : 0);
                play.put("split", sp);
            }
            s.act(play);
            System.out.println("bot played " + card);
        }
        System.exit(0);
    }
}
