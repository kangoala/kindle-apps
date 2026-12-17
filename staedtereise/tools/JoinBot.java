import de.bb6.staedtereise.game.Board;
import de.bb6.staedtereise.net.GameSession;
import org.json.JSONArray;
import org.json.JSONObject;

/** Test-Mitspieler: verbindet sich mit dem Gastgeber (z. B. Emulator) und spielt automatisch. */
public class JoinBot {
    public static void main(String[] a) throws Exception {
        GameSession.Poster p = new GameSession.Poster() { public void post(Runnable r) { r.run(); } };
        GameSession s = GameSession.join(a.length > 0 ? a[0] : "127.0.0.1", "Robo\nRobina", "bot-device", p);
        long end = System.currentTimeMillis() + Long.parseLong(a.length > 1 ? a[1] : "240") * 1000;
        Board b = Board.INSTANCE;
        while (System.currentTimeMillis() < end) {
            Thread.sleep(2000);
            JSONObject v = s.view();
            System.out.println("status=" + s.status() + " connected=" + s.isConnected() + " game=" + (v != null)
                    + (v != null ? " phase=" + v.optString("phase") + " msg=" + v.optString("msg") : ""));
            if (v == null || "OVER".equals(v.getString("phase"))) continue;
            JSONArray mine = v.getJSONArray("mine");
            if (mine.length() == 0) continue;
            int me = -1;
            for (int i = 0; i < mine.length(); i++) if (mine.getInt(i) == v.getInt("current")) me = mine.getInt(i);
            if (me < 0) continue;
            JSONObject my = null;
            JSONArray ps = v.getJSONArray("players");
            for (int i = 0; i < ps.length(); i++) if (ps.getJSONObject(i).getInt("id") == me) my = ps.getJSONObject(i);
            if (my.optJSONArray("targets") == null) throw new RuntimeException("eigene Ziele fehlen");
            for (int i = 0; i < ps.length(); i++) {
                JSONObject o = ps.getJSONObject(i);
                boolean own = false;
                for (int j = 0; j < mine.length(); j++) if (mine.getInt(j) == o.getInt("id")) own = true;
                if (!own && o.has("targets")) throw new RuntimeException("fremde Ziele sichtbar!");
            }
            JSONObject act = new JSONObject();
            act.put("pid", me);
            if ("QUIZ".equals(v.getString("phase"))) {
                JSONObject q = v.optJSONObject("quiz");
                if (q == null) throw new RuntimeException("Quizfrage fehlt");
                if (q.has("right") || q.has("correct")) throw new RuntimeException("Lösung sichtbar!");
                act.put("a", "answer");
                act.put("choice", (int) (Math.random() * 4));
                s.act(act);
                System.out.println("bot answered: " + q.optString("q"));
            } else if ("ROLL".equals(v.getString("phase"))) {
                act.put("a", "roll");
                s.act(act);
                System.out.println("bot rolled");
            } else {
                // Ziel: nächstes offenes Ziel, sonst nach Hause
                int pos = my.getInt("pos");
                int[] d0 = b.distances(pos);
                int goal = my.getInt("home");
                JSONArray ts = my.getJSONArray("targets");
                int best = Integer.MAX_VALUE;
                for (int k = 0; k < ts.length(); k++) {
                    JSONObject t = ts.getJSONObject(k);
                    if (!t.getBoolean("ok") && d0[t.getInt("c")] < best) { best = d0[t.getInt("c")]; goal = t.getInt("c"); }
                }
                int[] d = b.distances(goal);
                JSONArray re = v.getJSONArray("reach");
                int node = re.getInt(0);
                for (int i = 1; i < re.length(); i++) if (d[re.getInt(i)] < d[node]) node = re.getInt(i);
                act.put("a", "move");
                act.put("node", node);
                s.act(act);
                System.out.println("bot moved to " + b.where(node));
            }
        }
        System.exit(0);
    }
}
