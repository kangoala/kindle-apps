import de.bb6.europafracht.game.MapData;
import org.json.JSONArray;
import org.json.JSONObject;

/** Einfache Spielstrategie für Tests. */
public class Bot {
    public static JSONObject decide(JSONObject v, int me) throws Exception {
        MapData map = MapData.get();
        JSONObject cfg = v.getJSONObject("config");
        JSONObject self = null;
        JSONArray ps = v.getJSONArray("players");
        for (int i = 0; i < ps.length(); i++) if (ps.getJSONObject(i).getInt("id") == me) self = ps.getJSONObject(i);
        JSONArray cs = self.getJSONArray("contracts");
        String phase = v.getString("phase");
        JSONObject act = new JSONObject();
        act.put("pid", me);
        int pos = self.getInt("pos");
        if (("START".equals(phase) || "DONE".equals(phase)) && cs.length() < Math.min(2, cfg.getInt("maxContracts"))) {
            JSONArray mk = v.getJSONArray("market");
            int[] dist = map.distances(pos);
            int best = -1; double bv = -1;
            for (int i = 0; i < mk.length(); i++) {
                JSONObject c = mk.getJSONObject(i);
                if (cfg.optBoolean("tons") && c.optInt("amount") > self.optInt("capacity")) continue;
                double val = c.getInt("pay") / (double) (dist[c.getInt("from")] + map.cityDist[c.getInt("from")][c.getInt("to")] + 1);
                if (val > bv) { bv = val; best = c.getInt("id"); }
            }
            if (best >= 0) {
                act.put("a", "take");
                act.put("contract", best);
                return act;
            }
        }
        if ("START".equals(phase)) { act.put("a", "roll"); return act; }
        if ("DONE".equals(phase)) { act.put("a", "end"); return act; }
        if ("MOVE".equals(phase)) {
            int die = v.getInt("die");
            int goal = -1, gd = Integer.MAX_VALUE;
            int[] dist = map.distances(pos);
            boolean tons = cfg.optBoolean("tons");
            int load = self.optInt("load"), cap = self.optInt("capacity", cfg.getInt("capacity"));
            for (int i = 0; i < cs.length(); i++) {
                JSONObject c = cs.getJSONObject(i);
                if (c.getInt("state") != 2 && load + (tons ? c.optInt("amount") : 1) > cap) continue;
                int t = c.getInt("state") == 2 ? c.getInt("to") : c.getInt("from");
                if (dist[t] < gd) { gd = dist[t]; goal = t; }
            }
            int target = pos;
            if (goal >= 0) {
                int[] path = map.path(pos, goal);
                target = path[Math.min(die, path.length - 1)];
            }
            act.put("a", "move");
            act.put("node", target);
            return act;
        }
        return null;
    }
}
