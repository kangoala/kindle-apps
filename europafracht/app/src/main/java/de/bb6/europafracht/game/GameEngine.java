package de.bb6.europafracht.game;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;

/**
 * Die komplette Spiellogik. Läuft nur auf dem Gastgeber-Tablet;
 * die Mitspieler-Tablets bekommen daraus eine Ansicht (view) als JSON.
 * Kennt kein Android, damit sie auch am PC getestet werden kann.
 */
public class GameEngine {

    public static class RuleException extends Exception {
        public RuleException(String m) {
            super(m);
        }
    }

    public static final String[][] CARGO = {
            {"🧀", "Käse"}, {"🍷", "Wein"}, {"🚗", "Autoteile"}, {"💻", "Computer"}, {"🌷", "Blumen"},
            {"🐟", "Fisch"}, {"🌲", "Holz"}, {"👕", "Kleidung"}, {"💊", "Medikamente"}, {"🍫", "Schokolade"},
            {"☕", "Kaffee"}, {"📦", "Pakete"}, {"🍎", "Äpfel"}, {"⚙", "Maschinen"}, {"🎹", "Klaviere"}, {"📚", "Bücher"}};

    public static final int ST_MARKET = 0, ST_WAITING = 1, ST_LOADED = 2, ST_DONE = 3;

    public static class Contract {
        public final int id, cargo, from, to, pay, amount;
        public int state = ST_MARKET;
        public int owner = -1;

        Contract(int id, int cargo, int from, int to, int pay, int amount) {
            this.amount = amount;
            this.id = id;
            this.cargo = cargo;
            this.from = from;
            this.to = to;
            this.pay = pay;
        }

        public String label() {
            return CARGO[cargo][0] + " " + CARGO[cargo][1];
        }

        JSONObject toJson() throws JSONException {
            JSONObject o = new JSONObject();
            o.put("id", id);
            o.put("emoji", CARGO[cargo][0]);
            o.put("cargo", CARGO[cargo][1]);
            o.put("from", from);
            o.put("to", to);
            o.put("pay", pay);
            o.put("amount", amount);
            o.put("state", state);
            return o;
        }
    }

    public static class Player {
        public final int id;
        public final String name;
        public final String device;
        public int cash;
        public int pos;
        public int skip = 0;
        public boolean bonus = false, half = false, trailer = false;
        public boolean connected = true;
        public int delivered = 0, earned = 0, costs = 0, steps = 0;
        public final List<Contract> contracts = new ArrayList<>();

        Player(int id, String name, String device, int cash) {
            this.id = id;
            this.name = name;
            this.device = device;
            this.cash = cash;
        }

        int loaded() {
            int n = 0;
            for (Contract c : contracts) if (c.state == ST_LOADED) n++;
            return n;
        }
    }

    // Ereigniskarten: Text, Art, Wert
    private static final int EV_MONEY = 0, EV_SKIP = 1, EV_AGAIN = 2, EV_BONUS = 3, EV_HALF = 4, EV_CONTRACT = 5, EV_MONEY_SKIP = 6;
    private static final Object[][] EVENTS = {
            {"Stau auf der Autobahn", "Nichts geht mehr. Du setzt einmal aus.", EV_SKIP, 1},
            {"Reifenpanne", "Ein neuer Reifen kostet 300 €.", EV_MONEY, -300},
            {"Freie Fahrt", "Die Straße ist leer – du darfst gleich noch einmal würfeln.", EV_AGAIN, 0},
            {"Geblitzt", "Zu schnell gefahren: 150 € Strafe.", EV_MONEY, -150},
            {"Zufriedener Kunde", "Ein Kunde lobt deine Pünktlichkeit und zahlt 600 € Treuebonus.", EV_MONEY, 600},
            {"Tankrabatt", "An der Raststätte gibt es Diesel im Angebot: +200 €.", EV_MONEY, 200},
            {"Motorschaden", "Die Werkstatt kostet 800 € und du setzt einmal aus.", EV_MONEY_SKIP, -800},
            {"Lange Grenzkontrolle", "Die Papiere werden genau geprüft. Du setzt einmal aus.", EV_SKIP, 1},
            {"Eilzuschlag", "Deine nächste Lieferung bringt 50 % mehr Geld.", EV_BONUS, 0},
            {"Ladung verrutscht", "Deine nächste Lieferung bringt nur den halben Lohn.", EV_HALF, 0},
            {"Wartung fällig", "Ölwechsel und Bremsen: 400 €.", EV_MONEY, -400},
            {"Mautstation", "Für diese Strecke werden 250 € Maut fällig.", EV_MONEY, -250},
            {"Neuer Kunde", "Ein Kunde ruft an: Du bekommst sofort einen zusätzlichen Auftrag (wenn du noch Platz hast).", EV_CONTRACT, 0},
            {"Versicherung zahlt", "Ein alter Schaden wird erstattet: +400 €.", EV_MONEY, 400},
            {"Sonntagsfahrverbot", "Heute darf kein Lkw fahren. Du setzt einmal aus.", EV_SKIP, 1},
            {"Gewinnspiel", "Du gewinnst beim Radiosender 1.000 €!", EV_MONEY, 1000},
            {"Rückenwind", "Sparsam gefahren: +150 € Spritgeld zurück.", EV_MONEY, 150},
            {"Falsch abgebogen", "Umweg und Ärger: 200 € Zusatzkosten.", EV_MONEY, -200},
    };

    public final GameConfig config;
    public final List<Player> players = new ArrayList<>();
    public final List<Contract> market = new ArrayList<>();
    private final MapData map = MapData.get();
    private final Random rnd;
    private final List<String> log = new ArrayList<>();
    private final List<JSONObject> notices = new ArrayList<>();
    private final List<Integer> eventDeck = new ArrayList<>();
    private int nextContractId = 1;
    private int seq = 0;

    public String phase = "START"; // START, MOVE, DONE, OVER
    public int current = 0;
    public int round = 1;
    public int die = 0;
    private boolean endAfterRound = false;
    private JSONObject lastMove;

    public GameEngine(GameConfig cfg, List<String[]> names, long seed) {
        config = cfg;
        rnd = new Random(seed);
        List<Integer> starts = new ArrayList<>();
        for (int c = 0; c < MapData.CITY.length; c++) starts.add(c);
        Collections.shuffle(starts, rnd);
        for (int i = 0; i < names.size(); i++) {
            Player p = new Player(i, names.get(i)[0], names.get(i)[1], cfg.startCash);
            p.pos = starts.get(i);
            players.add(p);
        }
        for (Player p : players) {
            Contract c = newContract(p.pos);
            c.state = ST_WAITING;
            c.owner = p.id;
            p.contracts.add(c);
            loadAt(p, false);
        }
        while (market.size() < 4) market.add(newContract(-1));
        log("Das Spiel beginnt. Jeder Lkw steht in seiner Heimatstadt und hat einen ersten Auftrag.");
        startTurn();
    }

    // ================================================================= Hilfen

    private Contract newContract(int from) {
        if (from < 0) from = rnd.nextInt(MapData.CITY.length);
        List<Integer> options = new ArrayList<>();
        for (int c = 0; c < MapData.CITY.length; c++) {
            int d = map.cityDist[from][c];
            if (c != from && d >= 5 && d <= 26) options.add(c);
        }
        int to = options.get(rnd.nextInt(options.size()));
        int d = map.cityDist[from][to];
        int[] path = map.path(from, to);
        boolean ferry = false;
        for (int n : path) if (map.ferry[n]) ferry = true;
        // Menge: meist bis zur Lkw-Größe, gelegentlich mehr (dann braucht man einen Anhänger)
        int maxT = config.truckTons + (config.trailerPrice > 0 ? config.trailerTons : 0);
        int amount = 2 * (1 + rnd.nextInt(Math.max(1, config.truckTons / 2)));
        if (config.trailerPrice > 0 && rnd.nextInt(4) == 0) amount = 2 * (1 + rnd.nextInt(Math.max(1, maxT / 2)));
        amount = Math.max(2, Math.min(maxT, amount));
        double base;
        if (config.tons) {
            // mehr Ladung und längere Strecke = mehr Lohn
            double avg = config.truckTons / 2.0 + 1;
            base = 250 + d * (45 + 65 * amount / avg) + (ferry ? config.ferryFee + 200 : 0) + d * config.fuel;
        } else {
            base = 300 + d * 110 + (ferry ? config.ferryFee + 200 : 0) + d * config.fuel;
        }
        double f = 0.9 + rnd.nextDouble() * 0.35;
        int pay = (int) (Math.round(base * f / 50.0) * 50);
        return new Contract(nextContractId++, rnd.nextInt(CARGO.length), from, to, pay, amount);
    }

    /** Wie viel passt insgesamt auf den Lkw (Tonnen bzw. Anzahl Ladungen)? */
    public int capacity(Player p) {
        if (config.tons) return config.truckTons + (p.trailer ? config.trailerTons : 0);
        return config.capacity + (p.trailer ? 1 : 0);
    }

    /** Wie viel ist gerade geladen (Tonnen bzw. Anzahl Ladungen)? */
    public int load(Player p) {
        int n = 0;
        for (Contract c : p.contracts) if (c.state == ST_LOADED) n += config.tons ? c.amount : 1;
        return n;
    }

    /** Passt diese Ladung jetzt noch dazu? */
    public boolean fits(Player p, Contract c) {
        return load(p) + (config.tons ? c.amount : 1) <= capacity(p);
    }

    /** Passt diese Ladung überhaupt jemals auf den Lkw (leer)? */
    public boolean canEverCarry(Player p, Contract c) {
        return !config.tons || c.amount <= capacity(p);
    }

    private String amountText(Contract c) {
        return config.tons ? c.amount + " t " : "";
    }

    private void log(String s) {
        log.add(s);
        while (log.size() > 120) log.remove(0);
    }

    private void notice(int pid, String kind, String title, String text) {
        try {
            JSONObject o = new JSONObject();
            o.put("seq", ++seq);
            o.put("pid", pid);
            o.put("kind", kind);
            o.put("title", title);
            o.put("text", text);
            notices.add(o);
            while (notices.size() > 12) notices.remove(0);
        } catch (JSONException ignored) {
        }
    }

    public Player player(int id) {
        return id >= 0 && id < players.size() ? players.get(id) : null;
    }

    private Player check(int pid) throws RuleException {
        if (isOver()) throw new RuleException("Das Spiel ist vorbei.");
        if (pid != current) throw new RuleException("Du bist nicht am Zug.");
        return players.get(pid);
    }

    public boolean isOver() {
        return "OVER".equals(phase);
    }

    private String secretOr(Contract c, String open, String hidden) {
        return config.secret ? hidden : open;
    }

    /** Liefert ab und lädt auf – passiert, wenn der Lkw in einer Stadt steht. */
    private void loadAt(Player p, boolean deliver) {
        if (!map.isCity(p.pos)) return;
        String city = MapData.CITY[p.pos];
        if (deliver) {
            for (Contract c : new ArrayList<>(p.contracts)) {
                if (c.state == ST_LOADED && c.to == p.pos) {
                    int pay = c.pay;
                    String extra = "";
                    if (p.bonus) {
                        pay = pay * 3 / 2;
                        p.bonus = false;
                        extra = " (mit Eilzuschlag)";
                    } else if (p.half) {
                        pay = pay / 2;
                        p.half = false;
                        extra = " (nur halber Lohn – Ladung verrutscht)";
                    }
                    pay = (pay / 10) * 10;
                    c.state = ST_DONE;
                    p.contracts.remove(c);
                    p.cash += pay;
                    p.earned += pay;
                    p.delivered++;
                    log(p.name + " liefert " + c.label() + " in " + city + " ab: +" + GameConfig.money(pay) + extra);
                    notice(p.id, "deliver", "Geliefert!", c.label() + " ist in " + city + " angekommen.\n+" + GameConfig.money(pay) + extra);
                }
            }
        }
        for (Contract c : p.contracts) {
            if (c.state == ST_WAITING && c.from == p.pos) {
                if (fits(p, c)) {
                    c.state = ST_LOADED;
                    log(p.name + secretOr(c, " lädt " + amountText(c) + c.label() + " in " + city + " (Ziel " + MapData.CITY[c.to] + ")", " lädt Fracht in " + city));
                } else if (deliver) {
                    log(p.name + ": " + secretOr(c, amountText(c) + c.label(), "Fracht") + " passt nicht mehr auf den Lkw – erst abliefern.");
                }
            }
        }
    }

    private void startTurn() {
        die = 0;
        phase = "START";
        Player p = players.get(current);
        if (!isOver()) log("— " + p.name + " ist am Zug (Runde " + round + ").");
    }

    // ================================================================= Aktionen

    /** Auftrag vom Markt nehmen. */
    public void take(int pid, int contractId) throws RuleException {
        Player p = check(pid);
        if ("MOVE".equals(phase)) throw new RuleException("Erst fahren, dann Aufträge annehmen.");
        if (p.contracts.size() >= config.maxContracts)
            throw new RuleException("Du hast schon " + config.maxContracts + " Aufträge. Erst einen erledigen oder abgeben.");
        Contract c = null;
        for (Contract m : market) if (m.id == contractId) c = m;
        if (c == null) throw new RuleException("Diesen Auftrag gibt es nicht mehr.");
        if (!canEverCarry(p, c))
            throw new RuleException(c.amount + " t passen nicht auf deinen Lkw (" + capacity(p) + " t)."
                    + (config.trailerPrice > 0 && !p.trailer ? " Mit Anhänger ginge es." : ""));
        market.remove(c);
        c.state = ST_WAITING;
        c.owner = p.id;
        p.contracts.add(c);
        log(p.name + " nimmt den Auftrag " + amountText(c) + c.label() + " " + MapData.CITY[c.from] + " → " + MapData.CITY[c.to] + " (" + GameConfig.money(c.pay) + ")");
        market.add(newContract(-1));
        loadAt(p, false);
    }

    /** Anhänger kaufen (wenn in der Vorauswahl erlaubt). */
    public void buyTrailer(int pid) throws RuleException {
        Player p = check(pid);
        if (config.trailerPrice <= 0) throw new RuleException("In diesem Spiel gibt es keine Anhänger.");
        if ("MOVE".equals(phase)) throw new RuleException("Erst fahren.");
        if (p.trailer) throw new RuleException("Du hast schon einen Anhänger.");
        if (p.cash < config.trailerPrice) throw new RuleException("Dafür reicht dein Geld nicht.");
        p.cash -= config.trailerPrice;
        p.costs += config.trailerPrice;
        p.trailer = true;
        log(p.name + " kauft einen Anhänger für " + GameConfig.money(config.trailerPrice) + " – jetzt passen " + config.capacityText(true) + " drauf.");
        notice(p.id, "trailer", "Anhänger gekauft", "Dein Lkw kann jetzt " + config.capacityText(true) + " laden.");
        loadAt(p, false);
    }

    /** Auftrag zurückgeben – kostet 20 % des Lohns als Vertragsstrafe. */
    public void drop(int pid, int contractId) throws RuleException {
        Player p = check(pid);
        if ("MOVE".equals(phase)) throw new RuleException("Erst fahren.");
        Contract c = null;
        for (Contract m : p.contracts) if (m.id == contractId) c = m;
        if (c == null) throw new RuleException("Diesen Auftrag hast du nicht.");
        int fee = dropFee(c);
        p.contracts.remove(c);
        p.cash -= fee;
        p.costs += fee;
        log(p.name + " gibt einen Auftrag zurück (" + c.label() + ") und zahlt " + GameConfig.money(fee) + " Vertragsstrafe.");
        loadAt(p, false);
    }

    public static int dropFee(Contract c) {
        return Math.max(100, (c.pay / 5 / 50) * 50);
    }

    public void roll(int pid) throws RuleException {
        Player p = check(pid);
        if (!"START".equals(phase)) throw new RuleException("Du hast schon gewürfelt.");
        die = 1 + rnd.nextInt(6);
        phase = "MOVE";
        log(p.name + " würfelt eine " + die + ".");
    }

    /** Nur für automatische Tests: feste Augenzahl. */
    public void rollFixed(int pid, int value) throws RuleException {
        roll(pid);
        die = value;
    }

    public int[] reachable() {
        if (!"MOVE".equals(phase)) return new int[0];
        int[] dist = map.distances(players.get(current).pos);
        List<Integer> r = new ArrayList<>();
        for (int n = 0; n < map.nodeCount; n++) if (dist[n] <= die) r.add(n);
        int[] a = new int[r.size()];
        for (int i = 0; i < a.length; i++) a[i] = r.get(i);
        return a;
    }

    public void move(int pid, int target) throws RuleException {
        Player p = check(pid);
        if (!"MOVE".equals(phase)) throw new RuleException("Erst würfeln.");
        if (target < 0 || target >= map.nodeCount) throw new RuleException("Unbekanntes Feld.");
        int[] path = map.path(p.pos, target);
        int steps = path.length - 1;
        if (path[path.length - 1] != target || steps > die) throw new RuleException("So weit kommst du mit einer " + die + " nicht.");
        int cost = steps * config.fuel;
        boolean ferry = false;
        for (int i = 1; i < path.length; i++) if (map.ferry[path[i]] && !map.ferry[path[i - 1]]) ferry = true;
        if (ferry) cost += config.ferryFee;
        p.cash -= cost;
        p.costs += cost;
        p.steps += steps;
        p.pos = target;
        try {
            JSONObject m = new JSONObject();
            m.put("seq", ++seq);
            m.put("pid", pid);
            JSONArray a = new JSONArray();
            for (int n : path) a.put(n);
            m.put("path", a);
            lastMove = m;
        } catch (JSONException ignored) {
        }
        String where = map.placeName(target);
        if (steps == 0) log(p.name + " bleibt stehen (" + where + ").");
        else log(p.name + " fährt " + steps + (steps == 1 ? " Feld" : " Felder") + " – jetzt " + where
                + (cost > 0 ? " (Kosten " + GameConfig.money(cost) + (ferry ? ", mit Fähre" : "") + ")" : ""));
        phase = "DONE";
        loadAt(p, true);
        if (config.events && map.event[target] && steps > 0) drawEvent(p);
    }

    private void drawEvent(Player p) {
        if (eventDeck.isEmpty()) {
            for (int i = 0; i < EVENTS.length; i++) eventDeck.add(i);
            Collections.shuffle(eventDeck, rnd);
        }
        Object[] e = EVENTS[eventDeck.remove(0)];
        String title = (String) e[0];
        String text = (String) e[1];
        int kind = (Integer) e[2];
        int val = (Integer) e[3];
        switch (kind) {
            case EV_MONEY:
                p.cash += val;
                if (val < 0) p.costs -= val;
                else p.earned += val;
                break;
            case EV_MONEY_SKIP:
                p.cash += val;
                p.costs -= val;
                p.skip++;
                break;
            case EV_SKIP:
                p.skip += val;
                break;
            case EV_AGAIN:
                phase = "START";
                die = 0;
                break;
            case EV_BONUS:
                p.bonus = true;
                p.half = false;
                break;
            case EV_HALF:
                p.half = true;
                p.bonus = false;
                break;
            case EV_CONTRACT:
                if (p.contracts.size() < config.maxContracts) {
                    Contract c = newContract(-1);
                    c.state = ST_WAITING;
                    c.owner = p.id;
                    p.contracts.add(c);
                    text += "\nNeu: " + c.label() + " von " + MapData.CITY[c.from] + " nach " + MapData.CITY[c.to] + " (" + GameConfig.money(c.pay) + ").";
                    loadAt(p, false);
                } else {
                    text += "\nLeider hast du keinen Platz mehr für einen weiteren Auftrag.";
                }
                break;
        }
        log(p.name + " – Ereignis: " + title + ". " + text.replace('\n', ' '));
        notice(p.id, "event", title, text);
    }

    public void endTurn(int pid) throws RuleException {
        check(pid);
        if (!"DONE".equals(phase)) throw new RuleException("Erst würfeln und fahren.");
        advance();
    }

    private void advance() {
        for (Player q : players) if (config.target > 0 && q.cash >= config.target) endAfterRound = true;
        int guard = 0;
        while (true) {
            current++;
            if (current >= players.size()) {
                current = 0;
                if (endAfterRound || (config.rounds > 0 && round >= config.rounds)) {
                    finish();
                    return;
                }
                round++;
                // Der älteste Marktauftrag verschwindet, ein neuer kommt dazu
                if (!market.isEmpty()) market.remove(0);
                while (market.size() < 4) market.add(newContract(-1));
            }
            Player p = players.get(current);
            if (p.skip > 0 && guard++ < players.size() * 4) {
                p.skip--;
                log(p.name + " setzt diese Runde aus.");
                continue;
            }
            break;
        }
        startTurn();
    }

    /** Gastgeber beendet das Spiel vorzeitig. */
    public void forceEnd() {
        if (!isOver()) finish();
    }

    private void finish() {
        phase = "OVER";
        List<Player> rank = ranking();
        log("Spielende! Gewonnen hat " + rank.get(0).name + " mit " + GameConfig.money(rank.get(0).cash) + ".");
        notice(-1, "over", "Spielende", rank.get(0).name + " hat gewonnen!");
    }

    public List<Player> ranking() {
        List<Player> r = new ArrayList<>(players);
        Collections.sort(r, (a, b) -> b.cash - a.cash);
        return r;
    }

    // ================================================================= Ansicht

    public JSONObject view(String device) throws JSONException {
        JSONObject v = new JSONObject();
        v.put("phase", phase);
        v.put("current", current);
        v.put("round", round);
        v.put("die", die);
        v.put("config", config.toJson());
        JSONArray reach = new JSONArray();
        for (int n : reachable()) reach.put(n);
        v.put("reach", reach);
        JSONArray mk = new JSONArray();
        for (Contract c : market) mk.put(c.toJson());
        v.put("market", mk);
        JSONArray ps = new JSONArray();
        JSONArray mine = new JSONArray();
        for (Player p : players) {
            boolean own = p.device.equals(device);
            if (own) mine.put(p.id);
            JSONObject o = new JSONObject();
            o.put("id", p.id);
            o.put("name", p.name);
            o.put("bot", p.device.startsWith("computer-"));
            o.put("cash", p.cash);
            o.put("pos", p.pos);
            o.put("skip", p.skip);
            o.put("bonus", p.bonus);
            o.put("half", p.half);
            o.put("connected", p.connected);
            o.put("delivered", p.delivered);
            o.put("earned", p.earned);
            o.put("costs", p.costs);
            o.put("steps", p.steps);
            o.put("count", p.contracts.size());
            o.put("loaded", p.loaded());
            o.put("load", load(p));
            o.put("capacity", capacity(p));
            o.put("trailer", p.trailer);
            if (own || !config.secret || isOver()) {
                JSONArray cs = new JSONArray();
                for (Contract c : p.contracts) cs.put(c.toJson());
                o.put("contracts", cs);
            }
            ps.put(o);
        }
        v.put("players", ps);
        v.put("mine", mine);
        JSONArray lg = new JSONArray();
        for (int i = Math.max(0, log.size() - 40); i < log.size(); i++) lg.put(log.get(i));
        v.put("log", lg);
        JSONArray nt = new JSONArray();
        for (JSONObject n : notices) nt.put(n);
        v.put("notices", nt);
        if (lastMove != null) v.put("move", lastMove);
        return v;
    }
}
