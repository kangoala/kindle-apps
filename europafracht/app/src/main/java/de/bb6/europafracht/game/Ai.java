package de.bb6.europafracht.game;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * Computer-Mitspieler. Macht pro Aufruf genau einen Schritt (Auftrag nehmen, würfeln, fahren, Zug beenden),
 * damit man am Tablet zusehen kann.
 * „gemütlich“: nimmt irgendeinen Auftrag, fährt zum nächstgelegenen Ziel und bummelt manchmal.
 * „schlau“: rechnet aus, welche Aufträge sich lohnen (Lohn pro Fahrfeld, Restrunden), und fährt gezielt.
 */
public final class Ai {
    private Ai() {
    }

    /** Ein Schritt: {aktion, wert}. Aktionen: trailer, take, drop, roll, move, end. */
    public static Object[] step(GameEngine e, int pid, boolean smart, Random rnd) {
        GameEngine.Player p = e.players.get(pid);
        MapData map = MapData.get();
        GameConfig cfg = e.config;
        String phase = e.phase;
        if ("START".equals(phase) || "DONE".equals(phase)) {
            // Anhänger kaufen?
            if (cfg.trailerPrice > 0 && !p.trailer) {
                int left = cfg.rounds > 0 ? cfg.rounds - e.round : 20;
                boolean buy = smart ? (p.cash > cfg.trailerPrice + 1500 && left >= 10)
                        : (p.cash > cfg.trailerPrice + 500 && rnd.nextInt(8) == 0);
                if (buy) return new Object[]{"trailer", 0};
            }
            // Aufträge, die nie auf den Lkw passen, zurückgeben
            for (GameEngine.Contract c : p.contracts) {
                if (c.state == GameEngine.ST_WAITING && !e.canEverCarry(p, c)
                        && (cfg.trailerPrice <= 0 || p.cash < cfg.trailerPrice)) return new Object[]{"drop", c.id};
            }
            if (smart) {
                // Aufträge zurückgeben, die bis Spielende nicht mehr zu schaffen sind (nur wenn noch nicht geladen)
                for (GameEngine.Contract c : p.contracts) {
                    if (c.state == GameEngine.ST_WAITING && !reachable(e, p, c) && GameEngine.dropFee(c) < 400) return new Object[]{"drop", c.id};
                }
            }
            int want = smart ? cfg.maxContracts : Math.min(2, cfg.maxContracts);
            if (p.contracts.size() < want && !e.market.isEmpty()) {
                GameEngine.Contract best = null;
                if (smart) {
                    double bv = 0;
                    int[] dist = map.distances(p.pos);
                    for (GameEngine.Contract c : e.market) {
                        if (!reachable(e, p, c) || !e.canEverCarry(p, c)) continue;
                        int trip = map.cityDist[c.from][c.to];
                        int detour = Math.max(0, dist[c.from] - nearestGoalDist(e, p, dist) / 2);
                        double v = (c.pay - trip * cfg.fuel) / (double) (trip + detour + 2);
                        if (v > bv) {
                            bv = v;
                            best = c;
                        }
                    }
                    // nur nehmen, wenn es sich deutlich lohnt oder wir sonst nichts zu tun haben
                    if (best != null && bv < 90 && !p.contracts.isEmpty()) best = null;
                } else if (p.contracts.isEmpty() || rnd.nextInt(3) == 0) {
                    best = e.market.get(rnd.nextInt(e.market.size()));
                    if (!e.canEverCarry(p, best)) best = null;
                }
                if (best != null) return new Object[]{"take", best.id};
            }
            return new Object[]{"START".equals(phase) ? "roll" : "end", 0};
        }
        if ("MOVE".equals(phase)) {
            int die = e.die;
            int[] dist = map.distances(p.pos);
            if (!smart && rnd.nextInt(4) == 0) {
                // bummeln: irgendein erreichbares Feld
                int[] r = e.reachable();
                return new Object[]{"move", r[rnd.nextInt(r.length)]};
            }
            int goal = chooseGoal(e, p, dist, smart);
            if (goal < 0) return new Object[]{"move", p.pos};
            int[] path = map.path(p.pos, goal);
            int target = path[Math.min(die, path.length - 1)];
            if (smart && target != goal) {
                // lieber in einer Stadt auf dem Weg halten als knapp davor (dort kann man laden/liefern) – sonst so weit wie möglich
                for (int k = Math.min(die, path.length - 1); k > 0; k--) {
                    if (map.isCity(path[k]) && usefulCity(e, p, path[k])) {
                        target = path[k];
                        break;
                    }
                }
            }
            return new Object[]{"move", target};
        }
        return new Object[]{"end", 0};
    }

    private static boolean usefulCity(GameEngine e, GameEngine.Player p, int city) {
        for (GameEngine.Contract c : p.contracts) {
            if (c.state == GameEngine.ST_LOADED && c.to == city) return true;
            if (c.state == GameEngine.ST_WAITING && c.from == city && e.fits(p, c)) return true;
        }
        return false;
    }

    private static int nearestGoalDist(GameEngine e, GameEngine.Player p, int[] dist) {
        int best = 0;
        for (GameEngine.Contract c : p.contracts) {
            int g = c.state == GameEngine.ST_LOADED ? c.to : c.from;
            if (best == 0 || dist[g] < best) best = dist[g];
        }
        return best;
    }

    /** Ist der Auftrag bis Spielende ungefähr noch zu schaffen? (3 Felder pro Runde gerechnet) */
    private static boolean reachable(GameEngine e, GameEngine.Player p, GameEngine.Contract c) {
        if (e.config.rounds <= 0) return true;
        int left = e.config.rounds - e.round + 1;
        MapData map = MapData.get();
        int d = map.distances(p.pos)[c.from] + map.cityDist[c.from][c.to];
        if (c.state == GameEngine.ST_LOADED) d = map.distances(p.pos)[c.to];
        return d <= left * 3;
    }

    private static int chooseGoal(GameEngine e, GameEngine.Player p, int[] dist, boolean smart) {
        List<int[]> goals = new ArrayList<>(); // {Stadt, Wert}
        for (GameEngine.Contract c : p.contracts) {
            boolean isLoaded = c.state == GameEngine.ST_LOADED;
            if (!isLoaded && !e.fits(p, c)) continue;
            int g = isLoaded ? c.to : c.from;
            if (g == p.pos) continue;
            int value;
            if (smart) {
                int rest = isLoaded ? dist[g] : dist[g] + MapData.get().cityDist[c.from][c.to];
                value = (int) (c.pay * 100.0 / (rest + 1)) + (isLoaded ? 50 : 0);
            } else {
                value = -dist[g]; // gemütlich: einfach das nächste Ziel
            }
            goals.add(new int[]{g, value});
        }
        int best = -1, bv = Integer.MIN_VALUE;
        for (int[] g : goals) {
            if (g[1] > bv) {
                bv = g[1];
                best = g[0];
            }
        }
        return best;
    }
}
