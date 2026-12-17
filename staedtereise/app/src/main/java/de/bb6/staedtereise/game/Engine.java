package de.bb6.staedtereise.game;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

/** Die Spielregeln. Läuft nur auf dem Gastgeber-Tablet; die anderen bekommen eine Ansicht (view). */
public class Engine {

    public static final String ROLL = "ROLL", MOVE = "MOVE", QUIZ = "QUIZ", OVER = "OVER";
    public static final int MAX_PLAYERS = 6;

    public static class RuleException extends Exception {
        public RuleException(String m) {
            super(m);
        }
    }

    public static class Player {
        public int id;
        public String name;
        public String device;
        public int home;
        public int[] targets;
        public boolean[] visited;
        public int pos;
        public int rank; // 0 = noch unterwegs
        public boolean connected = true;
        public int steps, flights, turns;
        /** 0 = Mensch, 1 = Computer gemütlich, 2 = Computer schlau. */
        public int bot;
        /** Falsche Quizantwort: setzt die nächste Runde aus. */
        public boolean skip;
        public int quizRight, quizWrong;

        public int visitedCount() {
            int n = 0;
            for (boolean v : visited) if (v) n++;
            return n;
        }

        public boolean allVisited() {
            return visitedCount() == targets.length;
        }
    }

    public final Board board = Board.INSTANCE;
    public final Config config;
    public final List<Player> players = new ArrayList<>();
    public String phase = ROLL;
    public int current = 0;
    public int die = 0;
    public String message = "";
    public final List<String> log = new ArrayList<>();
    private final Map<Integer, int[]> reach = new LinkedHashMap<>();
    private int animSeq = 0;
    private int animPid = -1;
    private int[] animPath = new int[0];
    private boolean animFly = false;
    private int nextRank = 1;
    private final Random rnd;
    // Quiz: offene Frage (Stadt, Nummer, Reihenfolge der Antworten) und das letzte Ergebnis
    private int quizCity = -1, quizNo = -1;
    private int[] quizOrder = new int[0];
    private boolean quizAgain;
    private int quizSeq = 0, resPid = -1, resCity = -1, resNo = -1, resChosen = -1;
    private int[] resOrder = new int[0];
    /** Schon gestellte Fragen je Stadt (Bitmaske), damit sich nichts zu schnell wiederholt. */
    private final Map<Integer, Integer> asked = new LinkedHashMap<>();

    public Engine(Config cfg, List<String[]> people, long seed) {
        config = cfg;
        rnd = new Random(seed);
        int regions = Board.regionCount();
        List<List<Integer>> decks = new ArrayList<>();
        for (int r = 0; r < regions; r++) decks.add(new ArrayList<Integer>());
        for (int c = 0; c < board.cityCount; c++) decks.get(board.region(c)).add(c);
        for (List<Integer> d : decks) Collections.shuffle(d, rnd);
        List<Integer> homeRegions = new ArrayList<>();
        for (int r = 0; r < regions; r++) homeRegions.add(r);
        Collections.shuffle(homeRegions, rnd);
        for (int i = 0; i < people.size(); i++) {
            Player p = new Player();
            p.id = i;
            p.name = people.get(i)[0];
            p.device = people.get(i)[1];
            if (people.get(i).length > 2) p.bot = Integer.parseInt(people.get(i)[2]);
            int hr = homeRegions.get(i % regions);
            p.home = decks.get(hr).remove(0);
            p.pos = p.home;
            players.add(p);
        }
        // Zielkarten: reihum aus den anderen Gebieten, damit jeder kreuz und quer reisen muss
        for (Player p : players) {
            int hr = board.region(p.home);
            List<Integer> order = new ArrayList<>();
            List<Integer> targets = new ArrayList<>();
            while (targets.size() < config.targets) {
                if (order.isEmpty()) {
                    for (int r = 0; r < regions; r++) if (r != hr || targets.size() >= regions - 1) order.add(r);
                    Collections.shuffle(order, rnd);
                }
                int r = order.remove(0);
                if (decks.get(r).isEmpty()) {
                    boolean any = false;
                    for (List<Integer> d : decks) if (!d.isEmpty()) any = true;
                    if (!any) break;
                    continue;
                }
                targets.add(decks.get(r).remove(0));
            }
            p.targets = new int[targets.size()];
            for (int k = 0; k < targets.size(); k++) p.targets[k] = targets.get(k);
            p.visited = new boolean[p.targets.length];
        }
        current = 0;
        message = players.get(0).name + " beginnt. Alle starten in ihrer Heimatstadt.";
        addLog("Spielbeginn. " + message);
    }

    private Engine(Config cfg, long seed) {
        config = cfg;
        rnd = new Random(seed);
    }

    public Player player(int id) {
        return id >= 0 && id < players.size() ? players.get(id) : null;
    }

    public Player currentPlayer() {
        return players.get(current);
    }

    private void addLog(String s) {
        log.add(s);
        while (log.size() > 40) log.remove(0);
    }

    private Player checkTurn(int pid) throws RuleException {
        if (OVER.equals(phase)) throw new RuleException("Das Spiel ist vorbei.");
        Player p = player(pid);
        if (p == null || pid != current) throw new RuleException("Du bist gerade nicht am Zug.");
        return p;
    }

    // ================================================================ Aktionen

    public void roll(int pid) throws RuleException {
        Player p = checkTurn(pid);
        if (!ROLL.equals(phase)) throw new RuleException("Es wurde schon gewürfelt.");
        die = 1 + rnd.nextInt(6);
        p.turns++;
        computeReach(p);
        phase = MOVE;
        message = p.name + " würfelt eine " + die + ". Tippe auf ein grün markiertes Feld.";
    }

    /** Nur für Tests: festen Wurf setzen. */
    public void rollFixed(int pid, int value) throws RuleException {
        Player p = checkTurn(pid);
        if (!ROLL.equals(phase)) throw new RuleException("Es wurde schon gewürfelt.");
        die = value;
        p.turns++;
        computeReach(p);
        phase = MOVE;
        message = p.name + " würfelt eine " + die + ". Tippe auf ein grün markiertes Feld.";
    }

    public void move(int pid, int node) throws RuleException {
        Player p = checkTurn(pid);
        if (!MOVE.equals(phase)) throw new RuleException("Bitte zuerst würfeln.");
        int[] path = reach.get(node);
        if (path == null) throw new RuleException("Dieses Feld kannst du mit der " + die + " nicht erreichen.");
        p.pos = node;
        p.steps += path.length - 1;
        setAnim(p.id, path, false);
        int went = path.length - 1;
        String count = went < die ? went + (went == 1 ? " Feld" : " Felder") + " (von " + die + ")" : die + (die == 1 ? " Feld" : " Felder");
        StringBuilder sb = new StringBuilder(p.name + " fährt " + count
                + (board.isCity(node) ? " nach " + board.name(node) : " und ist jetzt " + board.where(node)) + ".");
        int quiz = arrive(p, sb);
        boolean again = config.sixAgain && die == 6 && p.rank == 0 && !OVER.equals(phase);
        reach.clear();
        die = 0;
        if (quiz >= 0) {
            startQuiz(p, quiz, again, sb);
            return;
        }
        if (again) {
            phase = ROLL;
            sb.append(" Eine 6 – noch einmal würfeln!");
            message = sb.toString();
            addLog(message);
            return;
        }
        message = sb.toString();
        addLog(message);
        nextTurn();
    }

    public boolean canFly(Player p) {
        return config.flights && ROLL.equals(phase) && p.rank == 0 && board.isCity(p.pos) && board.airport[p.pos];
    }

    public void fly(int pid, int city) throws RuleException {
        Player p = checkTurn(pid);
        if (!canFly(p)) throw new RuleException("Fliegen geht nur zu Beginn des Zuges von einem Flughafen aus.");
        if (!board.isCity(city) || !board.airport[city] || city == p.pos)
            throw new RuleException("Bitte einen anderen Flughafen wählen.");
        p.turns++;
        p.flights++;
        setAnim(p.id, new int[]{p.pos, city}, true);
        StringBuilder sb = new StringBuilder(p.name + " fliegt von " + board.name(p.pos) + " nach " + board.name(city) + ".");
        p.pos = city;
        int quiz = arrive(p, sb);
        if (quiz >= 0) {
            startQuiz(p, quiz, false, sb);
            return;
        }
        message = sb.toString();
        addLog(message);
        nextTurn();
    }

    /** Gibt die Stadt zurück, zu der jetzt eine Quizfrage kommt (sonst -1). */
    private int arrive(Player p, StringBuilder sb) {
        int node = p.pos, quiz = -1;
        for (int k = 0; k < p.targets.length; k++) {
            if (p.targets[k] == node && !p.visited[k]) {
                p.visited[k] = true;
                if (quizActive() && Quiz.get().count(node) > 0) quiz = node;
                sb.append(" Ziel erreicht! (").append(p.visitedCount()).append(" von ").append(p.targets.length).append(")");
                if (p.allVisited()) sb.append(" Jetzt schnell zurück nach ").append(board.name(p.home)).append("!");
            }
        }
        if (node == p.home && p.allVisited() && p.rank == 0) {
            p.rank = nextRank++;
            sb.append(p.rank == 1 ? " 🏆 " + p.name + " ist als Erste(r) wieder zu Hause und gewinnt!"
                    : " " + p.name + " ist zu Hause – Platz " + p.rank + ".");
        }
        return quiz;
    }

    // ================================================================ Quiz

    public boolean quizActive() {
        return config.quiz && Quiz.get() != null;
    }

    private void startQuiz(Player p, int city, boolean again, StringBuilder sb) {
        Quiz qz = Quiz.get();
        int n = qz.count(city);
        int mask = asked.containsKey(city) ? asked.get(city) : 0;
        if (Integer.bitCount(mask) >= n) mask = 0;
        List<Integer> free = new ArrayList<>();
        for (int k = 0; k < n; k++) if ((mask & (1 << k)) == 0) free.add(k);
        quizNo = free.get(rnd.nextInt(free.size()));
        asked.put(city, mask | (1 << quizNo));
        quizCity = city;
        List<Integer> order = new ArrayList<>();
        for (int k = 0; k < 4; k++) order.add(k);
        Collections.shuffle(order, rnd);
        quizOrder = new int[4];
        for (int k = 0; k < 4; k++) quizOrder[k] = order.get(k);
        quizAgain = again;
        phase = QUIZ;
        sb.append(" Quizfrage zu ").append(board.name(city)).append("!");
        message = sb.toString();
        addLog(message);
    }

    /** Nur für den Emulator-Test: der Spieler am Zug landet sofort in seinem ersten offenen Ziel. */
    public void testQuiz() {
        Player p = currentPlayer();
        if (!ROLL.equals(phase) || !quizActive()) return;
        for (int k = 0; k < p.targets.length; k++) {
            if (p.visited[k]) continue;
            setAnim(p.id, new int[]{p.pos, p.targets[k]}, true);
            p.pos = p.targets[k];
            StringBuilder sb = new StringBuilder(p.name + " ist in " + board.name(p.pos) + ".");
            int quiz = arrive(p, sb);
            if (quiz >= 0) startQuiz(p, quiz, false, sb);
            return;
        }
    }

    /** Index der richtigen Antwort in der angezeigten Reihenfolge (nur für Computer-Spieler auf dem Gastgeber). */
    public int quizCorrectChoice() {
        for (int k = 0; k < quizOrder.length; k++) if (quizOrder[k] == 0) return k;
        return -1;
    }

    public void answer(int pid, int choice) throws RuleException {
        Player p = checkTurn(pid);
        if (!QUIZ.equals(phase)) throw new RuleException("Gerade ist keine Quizfrage offen.");
        if (choice < 0 || choice > 3) throw new RuleException("Bitte eine Antwort wählen.");
        boolean ok = quizOrder[choice] == 0;
        Quiz.Question q = Quiz.get().question(quizCity, quizNo);
        quizSeq++;
        resPid = p.id;
        resCity = quizCity;
        resNo = quizNo;
        resOrder = quizOrder;
        resChosen = choice;
        quizCity = -1;
        quizNo = -1;
        quizOrder = new int[0];
        StringBuilder sb = new StringBuilder();
        if (ok) {
            p.quizRight++;
            sb.append("✅ ").append(p.name).append(" antwortet richtig: ").append(q.answers[0]).append(".");
        } else {
            p.quizWrong++;
            if (p.rank == 0) p.skip = true;
            sb.append("❌ ").append(p.name).append(" antwortet falsch (richtig wäre: ").append(q.answers[0]).append(")")
                    .append(p.rank == 0 ? " und muss eine Runde aussetzen." : ".");
        }
        if (ok && quizAgain && p.rank == 0) {
            phase = ROLL;
            sb.append(" Eine 6 – noch einmal würfeln!");
            message = sb.toString();
            addLog(message);
            return;
        }
        message = sb.toString();
        addLog(message);
        nextTurn();
    }

    private void setAnim(int pid, int[] path, boolean fly) {
        animSeq++;
        animPid = pid;
        animPath = path;
        animFly = fly;
    }

    private void nextTurn() {
        int open = 0;
        for (Player q : players) if (q.rank == 0) open++;
        if ((config.endAtFirst && nextRank > 1) || open <= 1) {
            finishRanking();
            return;
        }
        while (true) {
            current = (current + 1) % players.size();
            Player q = players.get(current);
            if (q.rank != 0) continue;
            if (q.skip) {
                q.skip = false;
                String s = q.name + " setzt diese Runde aus.";
                message = message.isEmpty() ? s : message + " " + s;
                addLog(s);
                continue;
            }
            break;
        }
        phase = ROLL;
        die = 0;
    }

    /** Wer noch unterwegs ist, wird nach Fortschritt eingeordnet. */
    private void finishRanking() {
        phase = OVER;
        die = 0;
        reach.clear();
        List<Player> open = new ArrayList<>();
        for (Player q : players) if (q.rank == 0) open.add(q);
        final Map<Player, Integer> rest = new LinkedHashMap<>();
        for (Player q : open) rest.put(q, remainingSteps(q));
        Collections.sort(open, new Comparator<Player>() {
            @Override
            public int compare(Player a, Player b) {
                if (a.visitedCount() != b.visitedCount()) return b.visitedCount() - a.visitedCount();
                return rest.get(a) - rest.get(b);
            }
        });
        for (Player q : open) q.rank = nextRank++;
        addLog("Spielende.");
    }

    /** Grobe Restentfernung: nächstes offenes Ziel immer zuerst (für die Wertung bei vorzeitigem Ende). */
    public int remainingSteps(Player p) {
        int pos = p.pos, total = 0;
        List<Integer> open = new ArrayList<>();
        for (int k = 0; k < p.targets.length; k++) if (!p.visited[k]) open.add(p.targets[k]);
        while (!open.isEmpty()) {
            int[] d = board.distances(pos);
            int best = 0;
            for (int k = 1; k < open.size(); k++) if (d[open.get(k)] < d[open.get(best)]) best = k;
            total += d[open.get(best)];
            pos = open.remove(best);
        }
        total += board.distances(pos)[p.home];
        return total;
    }

    public void forceEnd() {
        if (!OVER.equals(phase)) {
            message = "Das Spiel wurde vorzeitig beendet.";
            finishRanking();
        }
    }

    // ================================================================ Zugweite

    /** Alle Felder, auf denen die Figur mit dem Wurf landen darf (kein Feld zweimal im selben Zug). */
    private void computeReach(Player p) {
        reach.clear();
        int[] path = new int[die + 1];
        path[0] = p.pos;
        walk(p, path, 0, new boolean[board.nodeCount]);
        if (reach.isEmpty()) {
            // Sackgasse (kommt auf dieser Karte nicht vor): dann darf man umkehren
            reach.put(p.pos, new int[]{p.pos});
        }
    }

    private void walk(Player p, int[] path, int t, boolean[] used) {
        int v = path[t];
        used[v] = true;
        for (int w : board.neighbors[v]) {
            if (used[w]) continue;
            path[t + 1] = w;
            boolean last = t + 1 == die;
            if (last || mayStop(p, w)) {
                int[] old = reach.get(w);
                if (old == null || old.length > t + 2) {
                    int[] np = new int[t + 2];
                    System.arraycopy(path, 0, np, 0, t + 2);
                    reach.put(w, np);
                }
            }
            if (!last) walk(p, path, t + 1, used);
        }
        used[v] = false;
    }

    /** Vorzeitig anhalten darf man in einer eigenen offenen Zielstadt – und am Ende zu Hause. */
    private boolean mayStop(Player p, int node) {
        if (!board.isCity(node)) return false;
        for (int k = 0; k < p.targets.length; k++) if (p.targets[k] == node && !p.visited[k]) return true;
        return node == p.home && p.allVisited();
    }

    public Map<Integer, int[]> reach() {
        return reach;
    }

    // ================================================================ Ansicht

    public JSONObject view(String device) throws JSONException {
        JSONObject v = new JSONObject();
        v.put("phase", phase);
        v.put("current", current);
        v.put("die", die);
        v.put("msg", message);
        v.put("config", config.toJson());
        JSONArray mine = new JSONArray();
        JSONArray ps = new JSONArray();
        for (Player p : players) {
            boolean own = p.device.equals(device);
            if (own) mine.put(p.id);
            JSONObject o = new JSONObject();
            o.put("id", p.id);
            o.put("name", p.name);
            o.put("home", p.home);
            o.put("pos", p.pos);
            o.put("rank", p.rank);
            o.put("conn", p.connected);
            o.put("done", p.visitedCount());
            o.put("total", p.targets.length);
            o.put("steps", p.steps);
            o.put("turns", p.turns);
            o.put("flights", p.flights);
            o.put("bot", p.bot);
            o.put("skip", p.skip);
            o.put("qr", p.quizRight);
            o.put("qw", p.quizWrong);
            if (own || !config.secret || OVER.equals(phase)) {
                JSONArray ts = new JSONArray();
                for (int k = 0; k < p.targets.length; k++) {
                    JSONObject t = new JSONObject();
                    t.put("c", p.targets[k]);
                    t.put("ok", p.visited[k]);
                    ts.put(t);
                }
                o.put("targets", ts);
            }
            ps.put(o);
        }
        v.put("players", ps);
        v.put("mine", mine);
        JSONArray r = new JSONArray();
        for (int n : reach.keySet()) r.put(n);
        v.put("reach", r);
        v.put("canFly", !OVER.equals(phase) && canFly(currentPlayer()));
        if (QUIZ.equals(phase) && quizCity >= 0) v.put("quiz", quizJson(current, quizCity, quizNo, quizOrder));
        if (resPid >= 0) {
            JSONObject r2 = quizJson(resPid, resCity, resNo, resOrder);
            r2.put("seq", quizSeq);
            r2.put("chosen", resChosen);
            int right = 0;
            for (int k = 0; k < resOrder.length; k++) if (resOrder[k] == 0) right = k;
            r2.put("right", right);
            v.put("quizRes", r2);
        }
        JSONObject a = new JSONObject();
        a.put("seq", animSeq);
        a.put("pid", animPid);
        a.put("fly", animFly);
        JSONArray ap = new JSONArray();
        for (int n : animPath) ap.put(n);
        a.put("path", ap);
        v.put("anim", a);
        JSONArray lg = new JSONArray();
        for (String s : log) lg.put(s);
        v.put("log", lg);
        return v;
    }

    private JSONObject quizJson(int pid, int city, int no, int[] order) throws JSONException {
        Quiz.Question q = Quiz.get().question(city, no);
        JSONObject o = new JSONObject();
        o.put("pid", pid);
        o.put("city", city);
        o.put("q", q.text);
        JSONArray a = new JSONArray();
        for (int k : order) a.put(q.answers[k]);
        o.put("a", a);
        return o;
    }

    // ================================================================ Speichern

    public JSONObject toJson() throws JSONException {
        JSONObject o = new JSONObject();
        o.put("config", config.toJson());
        o.put("phase", phase);
        o.put("current", current);
        o.put("die", die);
        o.put("msg", message);
        o.put("nextRank", nextRank);
        JSONArray ps = new JSONArray();
        for (Player p : players) {
            JSONObject q = new JSONObject();
            q.put("name", p.name);
            q.put("device", p.device);
            q.put("home", p.home);
            q.put("pos", p.pos);
            q.put("rank", p.rank);
            q.put("steps", p.steps);
            q.put("turns", p.turns);
            q.put("flights", p.flights);
            q.put("bot", p.bot);
            q.put("skip", p.skip);
            q.put("qr", p.quizRight);
            q.put("qw", p.quizWrong);
            JSONArray t = new JSONArray(), vi = new JSONArray();
            for (int k = 0; k < p.targets.length; k++) {
                t.put(p.targets[k]);
                vi.put(p.visited[k]);
            }
            q.put("targets", t);
            q.put("visited", vi);
            ps.put(q);
        }
        o.put("players", ps);
        JSONArray lg = new JSONArray();
        for (String s : log) lg.put(s);
        o.put("log", lg);
        JSONObject as = new JSONObject();
        for (Map.Entry<Integer, Integer> en : asked.entrySet()) as.put(String.valueOf(en.getKey()), en.getValue());
        o.put("asked", as);
        if (QUIZ.equals(phase)) {
            o.put("qCity", quizCity);
            o.put("qNo", quizNo);
            JSONArray qo = new JSONArray();
            for (int k : quizOrder) qo.put(k);
            o.put("qOrder", qo);
            o.put("qAgain", quizAgain);
        }
        return o;
    }

    public static Engine fromJson(JSONObject o) throws JSONException {
        Engine e = new Engine(Config.fromJson(o.getJSONObject("config")), System.nanoTime());
        e.phase = o.getString("phase");
        e.current = o.getInt("current");
        e.message = o.optString("msg");
        e.nextRank = o.getInt("nextRank");
        JSONArray ps = o.getJSONArray("players");
        for (int i = 0; i < ps.length(); i++) {
            JSONObject q = ps.getJSONObject(i);
            Player p = new Player();
            p.id = i;
            p.name = q.getString("name");
            p.device = q.getString("device");
            p.home = q.getInt("home");
            p.pos = q.getInt("pos");
            p.rank = q.getInt("rank");
            p.steps = q.optInt("steps");
            p.turns = q.optInt("turns");
            p.flights = q.optInt("flights");
            p.bot = q.optInt("bot");
            p.skip = q.optBoolean("skip");
            p.quizRight = q.optInt("qr");
            p.quizWrong = q.optInt("qw");
            JSONArray t = q.getJSONArray("targets"), vi = q.getJSONArray("visited");
            p.targets = new int[t.length()];
            p.visited = new boolean[t.length()];
            for (int k = 0; k < t.length(); k++) {
                p.targets[k] = t.getInt(k);
                p.visited[k] = vi.getBoolean(k);
            }
            e.players.add(p);
        }
        JSONArray lg = o.optJSONArray("log");
        for (int i = 0; lg != null && i < lg.length(); i++) e.log.add(lg.getString(i));
        JSONObject as = o.optJSONObject("asked");
        if (as != null) {
            JSONArray keys = as.names();
            for (int i = 0; keys != null && i < keys.length(); i++)
                e.asked.put(Integer.parseInt(keys.getString(i)), as.getInt(keys.getString(i)));
        }
        if (QUIZ.equals(e.phase)) {
            e.quizCity = o.optInt("qCity", -1);
            e.quizNo = o.optInt("qNo", -1);
            JSONArray qo = o.optJSONArray("qOrder");
            e.quizAgain = o.optBoolean("qAgain");
            if (qo != null && qo.length() == 4 && Quiz.get() != null && e.quizCity >= 0
                    && e.quizNo >= 0 && e.quizNo < Quiz.get().count(e.quizCity)) {
                e.quizOrder = new int[4];
                for (int k = 0; k < 4; k++) e.quizOrder[k] = qo.getInt(k);
            } else {
                e.quizCity = -1;
                e.phase = ROLL;
                e.nextTurn();
            }
        }
        // Ein angefangener Wurf wird wiederholt, damit nichts Halbes übrig bleibt
        if (MOVE.equals(e.phase)) {
            e.die = o.optInt("die");
            if (e.die > 0) e.computeReach(e.currentPlayer());
            else e.phase = ROLL;
        }
        return e;
    }
}
