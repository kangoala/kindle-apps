import de.bb6.europafracht.game.MapData;
import de.bb6.europafracht.net.GameSession;
import org.json.JSONArray;
import org.json.JSONObject;

/** Test-Mitspieler: verbindet sich mit dem Gastgeber (z. B. Emulator) und spielt automatisch. */
public class JoinBot {
    public static void main(String[] a) throws Exception {
        GameSession.Poster p = new GameSession.Poster() { public void post(Runnable r) { r.run(); } };
        GameSession s = GameSession.join(a.length > 0 ? a[0] : "127.0.0.1", "Robo", "bot-device", p);
        long end = System.currentTimeMillis() + Long.parseLong(a.length > 1 ? a[1] : "240") * 1000;
        while (System.currentTimeMillis() < end) {
            Thread.sleep(2000);
            JSONObject v = s.view();
            System.out.println("status=" + s.status() + " connected=" + s.isConnected() + " game=" + (v != null)
                    + (v != null ? " phase=" + v.optString("phase") + " current=" + v.optInt("current") : ""));
            if (v == null || "OVER".equals(v.getString("phase"))) continue;
            JSONArray mine = v.getJSONArray("mine");
            if (mine.length() == 0) continue;
            int me = mine.getInt(0);
            if (v.getInt("current") != me) continue;
            JSONObject act = Bot.decide(v, me);
            if (act != null) {
                s.act(act);
                System.out.println("bot: " + act);
            }
        }
        System.exit(0);
    }
}
