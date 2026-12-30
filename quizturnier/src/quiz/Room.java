package quiz;

import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import quiz.Bank.Question;

/** Der virtuelle Raum: Teilnehmer, Turnierbaum und Duelle. Alle Zeiten misst der Server. */
class Room {
    static final int COUNTDOWN = 6000, FEEDBACK = 1600, GRACE = 2000, AUTO_PAUSE = 12000;
    static final int ONLINE = 8000, GONE = 20000, TAKEOVER = 15000, MAX_PLAYERS = 120;

    enum State { LOBBY, ROUND, PAUSE, FINISHED }

    static final class Oops extends RuntimeException {
        Oops(String m) {
            super(m);
        }
    }

    static final class Player {
        final int id;
        String name, token, device;
        int bot; // 0 = Mensch, sonst Trefferquote in Prozent
        long lastSeen;
        boolean in, removed;
        String outIn; // Runde, in der der Spieler ausgeschieden ist
        final Set<String> seen = new HashSet<>();
        Run practice;
        boolean fromList;
        int practiceRight, practiceTotal;

        Player(int id) {
            this.id = id;
        }
    }

    static final class Run {
        final Player p;
        final List<Question> qs;
        final List<List<Integer>> perms = new ArrayList<>();
        final boolean practice;
        final int[] result; // 0 offen, 1 richtig, 2 falsch, 3 Zeit abgelaufen
        final int[] choice; // angetippte Antwort in der gezeigten Reihenfolge, -1 = keine
        int idx, correct;
        long timeMs, openAt, shownAt, botAt;
        boolean needStart, done;
        // Rückmeldung zur letzten Frage
        int lastChoice, lastRight;

        Run(Player p, List<Question> qs, long openAt, boolean practice, SecureRandom rnd) {
            this.p = p;
            this.qs = qs;
            this.openAt = openAt;
            this.practice = practice;
            result = new int[qs.size()];
            choice = new int[qs.size()];
            Arrays.fill(choice, -1);
            for (int i = 0; i < qs.size(); i++) {
                List<Integer> l = new ArrayList<>(List.of(0, 1, 2, 3));
                Collections.shuffle(l, rnd);
                perms.add(l);
            }
        }
    }

    static final class Match {
        Player a, b, winner;
        Run ra, rb;
        boolean decided, draw;
        String reason = "";

        Match(Player a, Player b) {
            this.a = a;
            this.b = b;
        }

        Player other(Player p) {
            return p == a ? b : a;
        }

        Run run(Player p) {
            return p == a ? ra : rb;
        }
    }

    static final class Round {
        String name;
        boolean preliminary;
        int day; // Spieltag im Liga-Modus, sonst 0
        final List<Match> matches = new ArrayList<>();
        final List<Player> lucky = new ArrayList<>();
    }

    private final SecureRandom rnd = new SecureRandom();
    final String epoch = token();
    String code = newCode();
    State state = State.LOBBY;
    final List<Player> players = new ArrayList<>();
    final List<Round> rounds = new ArrayList<>();
    Player champion;
    private int nextId = 1;
    private long pauseSince, roundStart;

    // Einstellungen
    int questions = 9, seconds = 20;
    boolean auto, practiceAllowed = true;
    final Set<String> off = new HashSet<>();
    boolean league, finals = true, listOnly;
    int days = 5; // 0 = jeder gegen jeden
    final Set<String> lists = new HashSet<>();
    String ownNames = "";
    final Map<String, String> crests = new LinkedHashMap<>(); // Names.plain(Name) → Bildkennung
    List<Names.Entry> fixedNames = List.of();
    private List<Names.Entry> ownList = List.of();
    private final List<Player> order = new ArrayList<>(); // Auslosung der Liga; null = spielfrei
    private int lastDay;

    Bank bank = new Bank();
    int bankRev = 1;

    long now() {
        return System.nanoTime() / 1_000_000L + 1_000_000L;
    }

    String token() {
        byte[] b = new byte[16];
        rnd.nextBytes(b);
        StringBuilder sb = new StringBuilder();
        for (byte x : b) sb.append(String.format("%02x", x));
        return sb.toString();
    }

    private String newCode() {
        return String.valueOf(1000 + rnd.nextInt(9000));
    }

    // ---------------------------------------------------------------- Teilnehmer

    synchronized Player join(String c, String name, String device) {
        if (!code.equals(c == null ? "" : c.strip())) throw new Oops("Der Raum-Code stimmt nicht.");
        name = name == null ? "" : name.replaceAll("[\\p{Cntrl}\\p{Cf}]", "").replaceAll("\\s+", " ").strip();
        if (name.isEmpty()) throw new Oops("Bitte einen Namen eingeben.");
        if (listOnly) {
            String wanted = name;
            name = names().stream().map(Names.Entry::name).filter(n -> n.equalsIgnoreCase(wanted)).findFirst()
                    .orElseThrow(() -> new Oops("Bitte einen Namen aus der Liste wählen."));
        } else if (name.codePointCount(0, name.length()) > 18) throw new Oops("Der Name ist zu lang (höchstens 18 Zeichen).");
        device = device == null || device.isEmpty() ? token() : device;
        for (Player p : players) {
            if (!p.name.equalsIgnoreCase(name)) continue;
            if (p.bot == 0 && now() - p.lastSeen > TAKEOVER) { // z. B. Handy neu gestartet: Platz zurückbekommen
                p.token = token();
                p.device = device;
                p.lastSeen = now();
                return p;
            }
            throw new Oops(listOnly ? "Dieser Name ist gerade vergeben. Bitte einen anderen wählen." : "Diesen Namen gibt es schon. Bitte einen anderen nehmen.");
        }
        if (players.size() >= MAX_PLAYERS) throw new Oops("Der Raum ist voll.");
        Player p = new Player(nextId++);
        p.name = name;
        p.fromList = listOnly;
        p.token = token();
        p.device = device;
        p.lastSeen = now();
        players.add(p);
        return p;
    }

    private List<Names.Entry> names() {
        Map<String, Names.Entry> out = new LinkedHashMap<>();
        for (List<Names.Entry> l : List.of(fixedNames, ownList)) {
            for (Names.Entry e : l) if (lists.contains(e.list())) out.putIfAbsent(e.name().toLowerCase(), e);
        }
        return new ArrayList<>(out.values());
    }

    synchronized List<String> allNames() {
        List<String> l = new ArrayList<>();
        for (Names.Entry e : fixedNames) l.add(e.name());
        for (Names.Entry e : ownList) l.add(e.name());
        return l;
    }

    private Object crest(Names.Entry e) {
        return map("k", e.tag(), "a", e.c1(), "b", e.c2(), "i", crests.get(Names.plain(e.name())));
    }

    private Object crest(Player p) {
        if (p == null || !p.fromList) return null;
        for (List<Names.Entry> l : List.of(fixedNames, ownList)) for (Names.Entry e : l) if (e.name().equalsIgnoreCase(p.name)) return crest(e);
        return null;
    }

    /** Für die Beitrittsseite: freie Eingabe oder Liste mit noch freien Namen. */
    synchronized Map<String, Object> entrance(String c) {
        if (!code.equals(c == null ? "" : c.strip())) throw new Oops("Der Raum-Code stimmt nicht.");
        List<Object> l = new ArrayList<>();
        if (listOnly) for (Names.Entry e : names()) {
            Player p = players.stream().filter(x -> x.name.equalsIgnoreCase(e.name())).findFirst().orElse(null);
            l.add(map("name", e.name(), "list", e.list(), "w", crest(e),
                    "s", p == null ? "frei" : p.bot == 0 && now() - p.lastSeen > TAKEOVER ? "weg" : "da"));
        }
        return map("listOnly", listOnly, "names", l);
    }

    synchronized void addBot(int skill) {
        if (state != State.LOBBY) throw new Oops("Computer-Spieler gehen nur vor dem Start.");
        if (players.size() >= MAX_PLAYERS) throw new Oops("Der Raum ist voll.");
        String[] names = {"Robo", "Pixel", "Bit", "Byte", "Chip", "Data", "Nano", "Turbo", "Volt", "Zahnrad", "Schraube", "Kolben"};
        String n = null;
        for (int i = 0; n == null; i++) {
            String c = "🤖 " + names[i % names.length] + (i < names.length ? "" : " " + (i / names.length + 1));
            if (players.stream().noneMatch(p -> p.name.equalsIgnoreCase(c))) n = c;
        }
        Player p = new Player(nextId++);
        p.name = n;
        p.token = token();
        p.device = "bot" + p.id;
        p.bot = Math.max(10, Math.min(95, skill));
        players.add(p);
    }

    synchronized void remove(int id) {
        Player p = players.stream().filter(x -> x.id == id).findFirst().orElse(null);
        if (p == null) return;
        drop(p);
        tick();
    }

    synchronized void leave(String token) {
        Player p = byToken(token);
        if (p != null) drop(p);
        tick();
    }

    private void drop(Player p) {
        p.removed = true;
        players.remove(p);
        for (Round r : rounds) {
            for (Match m : r.matches) if (!m.decided && m.run(p) != null && (m.a == p || m.b == p)) finish(m.run(p));
        }
    }

    private Player byToken(String t) {
        if (t == null || t.isEmpty()) return null;
        for (Player p : players) if (p.bot == 0 && p.token.equals(t)) return p;
        return null;
    }

    synchronized boolean mayWatch(String c, String t) {
        return code.equals(c) || byToken(t) != null;
    }

    private boolean online(Player p) {
        return p.bot > 0 || now() - p.lastSeen < ONLINE;
    }

    // ---------------------------------------------------------------- Turnier

    private List<Question> pool() {
        List<Question> l = new ArrayList<>();
        for (Question q : bank.all) if (!off.contains(q.topic)) l.add(q);
        return l;
    }

    synchronized void start() {
        if (state != State.LOBBY) throw new Oops("Das Turnier läuft schon.");
        if (players.size() < 2) throw new Oops("Es müssen mindestens 2 Spieler im Raum sein.");
        int pool = pool().size();
        if (pool < questions) throw new Oops("In den gewählten Themen sind nur " + pool + " Fragen, gebraucht werden mindestens " + questions + ".");
        for (Player p : players) {
            p.in = true;
            p.outIn = null;
            p.seen.clear();
            p.practice = null;
            p.practiceRight = p.practiceTotal = 0;
        }
        for (Question q : bank.all) q.used = q.asked = q.correct = 0;
        champion = null;
        rounds.clear();
        int n = players.size();
        List<Player> l = new ArrayList<>(players);
        order.clear();
        if (league) {
            order.addAll(l);
            Collections.shuffle(order, rnd);
            if (n % 2 == 1) order.add(null);
            lastDay = days == 0 ? order.size() - 1 : days;
            rounds.add(leagueDay(1));
        } else if (Integer.bitCount(n) == 1) {
            rounds.add(draw(l, false, null));
        } else {
            rounds.add(draw(l, true, null));
        }
        launch();
    }

    /** Spielplan im Kreis: Erst wenn jeder gegen jeden gespielt hat, wiederholen sich Paarungen. */
    private Round leagueDay(int day) {
        Round r = new Round();
        r.day = day;
        r.name = "Spieltag " + day;
        int n = order.size(), m = n - 1;
        List<Player> l = new ArrayList<>();
        l.add(order.get(0));
        for (int i = 0; i < m; i++) l.add(order.get(1 + (i + day - 1) % m));
        for (int i = 0; i < n / 2; i++) {
            Player a = l.get(i), b = l.get(n - 1 - i);
            r.matches.add(a == null ? new Match(b, a) : new Match(a, b));
        }
        return r;
    }

    private static final class Row {
        Player p;
        int games, won, drawn, lost, plus, minus, points, timed;
        long ms;

        double pace() {
            return timed == 0 ? Double.MAX_VALUE : (double) ms / timed;
        }
    }

    /** Punkte, dann Unterschied der richtigen Antworten, dann Gesamtzeit (bei ungleich vielen Spielen je Spiel gerechnet). */
    private List<Row> table() {
        Map<Player, Row> t = new LinkedHashMap<>();
        for (Player p : order) {
            if (!there(p)) continue;
            Row w = new Row();
            w.p = p;
            t.put(p, w);
        }
        for (Round r : rounds) {
            if (r.day == 0) continue;
            for (Match m : r.matches) {
                if (!m.decided) continue;
                for (Player p : new Player[]{m.a, m.b}) {
                    Row w = p == null ? null : t.get(p);
                    if (w == null || !m.draw && m.winner == null) continue;
                    w.games++;
                    if (m.draw) w.drawn++;
                    else if (m.winner == p) w.won++;
                    else w.lost++;
                    w.points += m.draw ? 1 : m.winner == p ? 3 : 0;
                    if (m.ra == null || m.reason.equals(NO_SHOW)) continue; // kampflos: Punkte, aber keine Wertung
                    w.plus += m.run(p).correct;
                    w.minus += m.run(m.other(p)).correct;
                    w.ms += m.run(p).timeMs;
                    w.timed++;
                }
            }
        }
        List<Row> l = new ArrayList<>(t.values());
        l.sort(Comparator.<Row>comparingInt(w -> -w.points).thenComparingInt(w -> w.minus - w.plus)
                .thenComparingDouble(Row::pace).thenComparingInt(w -> -w.plus));
        return l;
    }

    /** Lost die Paare aus. Gleiche Gegner wie in der Vorrunde und Spieler am selben Gerät werden möglichst getrennt. */
    private Round draw(List<Player> l, boolean preliminary, Round before) {
        List<Player> best = null;
        int bestBad = Integer.MAX_VALUE;
        for (int t = 0; t < 200 && bestBad > 0; t++) {
            Collections.shuffle(l, rnd);
            int bad = 0;
            for (int i = 0; i + 1 < l.size(); i += 2) {
                Player a = l.get(i), b = l.get(i + 1);
                if (a == null && b == null) bad += 20;
                if (a == null || b == null) continue;
                if (a.device.equals(b.device)) bad += 5;
                if (before != null) for (Match m : before.matches) if (m.a == a && m.b == b || m.a == b && m.b == a) bad++;
            }
            if (bad < bestBad) {
                bestBad = bad;
                best = new ArrayList<>(l);
            }
        }
        Round r = new Round();
        for (int i = 0; i < best.size(); i += 2) {
            r.matches.add(new Match(best.get(i), i + 1 < best.size() ? best.get(i + 1) : null));
        }
        r.preliminary = preliminary;
        r.name = preliminary ? "Vorrunde" : roundName(r.matches.size());
        return r;
    }

    static String roundName(int matches) {
        return switch (matches) {
            case 1 -> "Finale";
            case 2 -> "Halbfinale";
            case 4 -> "Viertelfinale";
            case 8 -> "Achtelfinale";
            case 16 -> "Sechzehntelfinale";
            default -> "Runde der letzten " + matches * 2;
        };
    }

    private Round current() {
        return rounds.isEmpty() ? null : rounds.get(rounds.size() - 1);
    }

    private static boolean there(Player p) {
        return p != null && !p.removed;
    }

    private static final String NO_SHOW = "Gegner nicht mehr da";

    private void launch() {
        Round r = current();
        long at = now() + COUNTDOWN;
        roundStart = at;
        state = State.ROUND;
        for (Match m : r.matches) {
            if (there(m.a)) m.a.practice = null;
            if (there(m.b)) m.b.practice = null;
            if (!there(m.a) || !there(m.b)) {
                m.decided = true;
                m.winner = there(m.a) ? m.a : there(m.b) ? m.b : null;
                m.reason = "Freilos";
                if (r.day > 0) {
                    boolean free = m.a == null || m.b == null;
                    m.reason = free ? "spielfrei" : NO_SHOW;
                    if (free) m.winner = null;
                }
                continue;
            }
            List<Question> qa = pick(List.of(m.a, m.b), Set.of()), qb = qa;
            if (m.a.device.equals(m.b.device)) qb = pick(List.of(m.a, m.b), new HashSet<>(qa)); // sonst kennt der Zweite die Fragen
            m.ra = new Run(m.a, qa, at, false, rnd);
            m.rb = new Run(m.b, qb, at, false, rnd);
        }
        for (Match m : r.matches) {
            for (Run x : runs(m)) {
                x.needStart = x.p.bot == 0 && r.matches.stream().flatMap(y -> runs(y).stream())
                        .anyMatch(y -> y != x && y.p.device.equals(x.p.device));
            }
        }
        tick();
    }

    private static List<Run> runs(Match m) {
        return m.ra == null ? List.of() : List.of(m.ra, m.rb);
    }

    private List<Question> pick(Collection<Player> who, Set<Question> avoid) {
        List<Question> l = pool();
        Collections.shuffle(l, rnd);
        Map<Question, Integer> cost = new LinkedHashMap<>();
        for (Question q : l) {
            int c = q.used;
            if (avoid.contains(q)) c += 100000;
            for (Player p : who) if (p.seen.contains(q.key())) c += 1000;
            cost.put(q, c);
        }
        l.sort(Comparator.comparing(cost::get));
        List<Question> out = new ArrayList<>(l.subList(0, Math.min(questions, l.size())));
        Collections.shuffle(out, rnd);
        for (Question q : out) {
            q.used++;
            for (Player p : who) p.seen.add(q.key());
        }
        return out;
    }

    synchronized void next() {
        tick();
        if (state != State.PAUSE) throw new Oops("Die nächste Runde ist noch nicht bereit.");
        launch();
    }

    /** Der Lehrer bricht die laufende Runde ab: offene Fragen zählen als nicht beantwortet. */
    synchronized void endRound() {
        if (state != State.ROUND) return;
        for (Match m : current().matches) for (Run r : runs(m)) finish(r);
        tick();
    }

    synchronized void lobby(boolean newRoom) {
        state = State.LOBBY;
        rounds.clear();
        champion = null;
        if (newRoom) {
            for (Player p : players) p.removed = true;
            players.clear();
            code = newCode();
        }
        for (Player p : players) {
            p.in = false;
            p.outIn = null;
            p.practice = null;
        }
    }

    // ---------------------------------------------------------------- Ablauf

    synchronized void tick() {
        long now = now();
        for (Player p : players) if (p.practice != null) step(p.practice, now);
        if (state == State.ROUND) {
            boolean all = true;
            for (Match m : current().matches) {
                if (m.decided) continue;
                step(m.ra, now);
                step(m.rb, now);
                if (now > roundStart) {
                    if (m.ra.done && gone(m.b, now)) finish(m.rb);
                    if (m.rb.done && gone(m.a, now)) finish(m.ra);
                }
                if (m.ra.done && m.rb.done) decide(m);
                else all = false;
            }
            if (all) endOfRound(now);
        } else if (state == State.PAUSE && auto && now - pauseSince > AUTO_PAUSE) {
            launch();
        }
    }

    private boolean gone(Player p, long now) {
        return p.removed || p.bot == 0 && now - p.lastSeen > GONE;
    }

    private void step(Run r, long now) {
        if (r.done || now < r.openAt) return;
        if (r.needStart) {
            if (!gone(r.p, now)) return;
            r.needStart = false;
        }
        if (r.shownAt == 0) {
            // Holt das Handy die Frage nicht ab, läuft die Zeit nach kurzer Schonfrist trotzdem.
            if (r.p.bot == 0 && now < r.openAt + (!r.qs.get(r.idx).images().isEmpty() ? 15000 : r.idx == 0 ? 10000 : 4000)) return;
            r.shownAt = now;
            if (r.p.bot > 0) r.botAt = now + 1500 + rnd.nextInt(Math.max(1, Math.min(9000, seconds * 700) - 1500));
        }
        if (r.p.bot > 0) {
            if (now >= r.botAt) {
                boolean ok = rnd.nextInt(100) < r.p.bot;
                int right = r.perms.get(r.idx).indexOf(0);
                record(r, ok ? right : (right + 1 + rnd.nextInt(3)) % 4, now - r.shownAt, now);
            }
        } else if (now > r.shownAt + seconds * 1000L + GRACE) {
            record(r, -1, seconds * 1000L, now);
        }
    }

    private void record(Run r, int choice, long ms, long now) {
        List<Integer> perm = r.perms.get(r.idx);
        r.lastChoice = r.choice[r.idx] = choice;
        r.lastRight = perm.indexOf(0);
        boolean ok = choice >= 0 && perm.get(choice) == 0;
        r.result[r.idx] = ok ? 1 : choice < 0 ? 3 : 2;
        if (ok) r.correct++;
        r.timeMs += Math.max(0, Math.min(ms, seconds * 1000L));
        Question q = r.qs.get(r.idx);
        if (r.practice) {
            r.p.practiceTotal++;
            if (ok) r.p.practiceRight++;
        } else if (r.p.bot == 0) {
            q.asked++;
            if (ok) q.correct++;
        }
        r.idx++;
        r.shownAt = 0;
        r.openAt = now + FEEDBACK;
        if (r.idx >= r.qs.size()) r.done = true;
    }

    private void finish(Run r) {
        while (!r.done) {
            r.result[r.idx++] = 3;
            r.timeMs += seconds * 1000L;
            r.done = r.idx >= r.qs.size();
        }
    }

    private void decide(Match m) {
        m.decided = true;
        Run a = m.ra, b = m.rb;
        if (m.a.removed || m.b.removed) {
            m.winner = !m.a.removed ? m.a : !m.b.removed ? m.b : null;
            m.reason = NO_SHOW;
        } else if (a.correct != b.correct) {
            m.winner = a.correct > b.correct ? m.a : m.b;
            m.reason = "mehr richtige Antworten";
        } else if (current().day > 0) {
            m.draw = true;
            m.reason = "gleich viele richtige Antworten";
        } else if (a.timeMs != b.timeMs) {
            m.winner = a.timeMs < b.timeMs ? m.a : m.b;
            m.reason = "gleich viele richtig, aber schneller";
        } else {
            m.winner = rnd.nextBoolean() ? m.a : m.b;
            m.reason = "Gleichstand, das Los hat entschieden";
        }
    }

    private void endOfRound(long now) {
        Round r = current();
        if (r.day > 0) {
            endOfDay(r, now);
            return;
        }
        List<Player> ahead = new ArrayList<>();
        for (Match m : r.matches) ahead.add(there(m.winner) ? m.winner : null);
        if (r.matches.size() == 1) {
            champion = m0(r).winner;
            state = State.FINISHED;
            mark(r, champion == null ? List.of() : List.of(champion));
            return;
        }
        Round next;
        if (r.preliminary) {
            ahead.removeIf(p -> p == null);
            int entered = r.matches.stream().mapToInt(m -> m.b == null ? 1 : 2).sum();
            int size = Integer.highestOneBit(entered);
            // Damit der Turnierbaum aufgeht, rücken die besten Verlierer nach.
            List<Run> losers = new ArrayList<>();
            for (Match m : r.matches) for (Run x : runs(m)) if (x.p != m.winner && !x.p.removed && (x.p.bot > 0 || now - x.p.lastSeen < 60000)) losers.add(x);
            losers.sort(Comparator.<Run>comparingInt(x -> -x.correct).thenComparingLong(x -> x.timeMs));
            for (Run x : losers) {
                if (ahead.size() >= size) break;
                ahead.add(x.p);
                r.lucky.add(x.p);
            }
            while (size / 2 >= ahead.size() && size > 2) size /= 2;
            while (ahead.size() < size) ahead.add(null);
            next = draw(ahead, false, r);
        } else {
            next = new Round();
            for (int i = 0; i < ahead.size(); i += 2) next.matches.add(new Match(ahead.get(i), ahead.get(i + 1)));
            next.name = roundName(next.matches.size());
        }
        mark(r, ahead);
        rounds.add(next);
        state = State.PAUSE;
        pauseSince = now;
    }

    private void endOfDay(Round r, long now) {
        List<Row> t = table();
        Round next = null;
        if (r.day < lastDay && t.size() > 1) {
            next = leagueDay(r.day + 1);
        } else if (finals && t.size() > 1) {
            next = new Round();
            if (t.size() > 3) {
                next.matches.add(new Match(t.get(0).p, t.get(3).p));
                next.matches.add(new Match(t.get(1).p, t.get(2).p));
            } else {
                next.matches.add(new Match(t.get(0).p, t.get(1).p));
            }
            next.name = roundName(next.matches.size());
            for (Row w : t.subList(next.matches.size() * 2, t.size())) {
                w.p.in = false;
                w.p.outIn = "Liga";
            }
        }
        if (next == null) {
            champion = t.isEmpty() ? null : t.get(0).p;
            state = State.FINISHED;
            return;
        }
        rounds.add(next);
        state = State.PAUSE;
        pauseSince = now;
    }

    private static Match m0(Round r) {
        return r.matches.get(0);
    }

    private static void mark(Round r, List<Player> ahead) {
        for (Match m : r.matches) {
            for (Player p : new Player[]{m.a, m.b}) {
                if (p == null || ahead.contains(p)) continue;
                p.in = false;
                p.outIn = r.name;
            }
        }
    }

    // ---------------------------------------------------------------- Aktionen der Schüler

    private Run activeRun(Player p) {
        Match m = match(p);
        if (state == State.ROUND && m != null && !m.decided && !m.run(p).done) return m.run(p);
        return p.practice;
    }

    private Match match(Player p) {
        Round r = current();
        if (r == null) return null;
        for (Match m : r.matches) if (m.a == p || m.b == p) return m;
        return null;
    }

    private Player need(String token) {
        Player p = byToken(token);
        if (p == null) throw new Oops("weg");
        p.lastSeen = now();
        return p;
    }

    synchronized void ready(String token) {
        Player p = need(token);
        Run r = activeRun(p);
        if (r != null && r.needStart) {
            r.needStart = false;
            r.openAt = Math.max(r.openAt, now() + 3000);
        }
    }

    synchronized void practise(String token) {
        Player p = need(token);
        if (!practiceAllowed) throw new Oops("Üben ist ausgeschaltet.");
        if (state == State.LOBBY) throw new Oops("Üben geht erst, wenn das Turnier läuft.");
        Match m = match(p);
        if (p.in && state == State.ROUND && m != null && !m.decided) throw new Oops("Dein Duell läuft noch.");
        if (p.practice != null && !p.practice.done) return;
        Set<Question> live = new HashSet<>();
        for (Match x : current().matches) if (!x.decided) for (Run r : runs(x)) live.addAll(r.qs);
        List<Question> qs = pick(List.of(p), live);
        if (qs.isEmpty()) throw new Oops("Es gibt keine Fragen.");
        p.practice = new Run(p, qs, now() + 1500, true, rnd);
    }

    synchronized void stopPractice(String token) {
        need(token).practice = null;
    }

    synchronized Map<String, Object> answer(String token, int idx, int choice, long clientMs) {
        Player p = need(token);
        Run r = activeRun(p);
        long now = now();
        if (r == null || r.done || r.idx != idx || r.shownAt == 0 || choice > 3) return map("ok", false);
        long ms = now - r.shownAt;
        // Funkverzögerung bis 1 s wird zugunsten des Schülers herausgerechnet.
        if (clientMs >= 0 && ms - clientMs >= 0 && ms - clientMs <= 1000) ms = clientMs;
        long limit = seconds * 1000L;
        if (choice < 0 && ms < limit - 1000) return map("ok", false);
        if (choice < 0 || ms > limit + 300) {
            choice = -1;
            ms = limit;
        }
        record(r, choice, ms, now);
        Map<String, Object> out = map("ok", true, "right", r.lastRight, "choice", choice, "wait", FEEDBACK, "done", r.done);
        tick();
        return out;
    }

    // ---------------------------------------------------------------- Ansichten

    static Map<String, Object> map(Object... kv) {
        Map<String, Object> m = new LinkedHashMap<>();
        for (int i = 0; i < kv.length; i += 2) m.put((String) kv[i], kv[i + 1]);
        return m;
    }

    Map<String, Object> view(String token, String also) {
        return view(token, also, -1);
    }

    /** loaded: Nummer der Frage, deren Bilder das Handy schon geladen hat. */
    synchronized Map<String, Object> view(String token, String also, int loaded) {
        for (String t : also == null ? new String[0] : also.split(",")) {
            Player q = byToken(t);
            if (q != null) q.lastSeen = now();
        }
        tick();
        Player p = byToken(token);
        if (p == null) return map("view", "gone");
        long now = now();
        p.lastSeen = now;
        Map<String, Object> v = map("view", "", "name", p.name, "w", crest(p), "state", state.name(), "players", players.size(),
                "practiceOk", practiceAllowed, "practice", map("right", p.practiceRight, "total", p.practiceTotal));
        if (state == State.LOBBY) return with(v, "view", "lobby");
        Round r = current();
        Match m = match(p);
        v.put("round", r.name);
        v.put("played", played());
        if (state == State.ROUND && m != null && !m.decided) {
            Player o = m.other(p);
            Run mine = m.run(p), theirs = m.run(o);
            v.put("opp", map("name", o.name, "w", crest(o), "done", theirs.idx, "right", theirs.correct, "n", theirs.qs.size()));
            if (mine.done) return with(with(v, "view", "wait"), "me", score(mine));
            return run(v, mine, now, loaded);
        }
        if (p.practice != null) {
            if (!p.practice.done) return run(v, p.practice, now, loaded);
            v.put("practiceRun", score(p.practice));
        }
        if (!order.isEmpty()) {
            List<Row> t = table();
            for (int i = 0; i < t.size(); i++) if (t.get(i).p == p) v.put("place", map("nr", i + 1, "of", t.size(), "points", t.get(i).points));
        }
        // Letztes entschiedenes Duell des Spielers
        for (int i = rounds.size() - 1; i >= 0; i--) {
            Round x = rounds.get(i);
            for (Match y : x.matches) {
                if (!y.decided || y.a != p && y.b != p) continue;
                Map<String, Object> last = map("i", i, "round", x.name, "liga", x.day > 0, "draw", y.draw, "won", y.winner == p, "reason", y.reason,
                        "lucky", x.lucky.contains(p),
                        "open", x.preliminary && x == r && state == State.ROUND && y.winner != p, "opp", y.other(p) == null ? null : y.other(p).name);
                if (y.ra != null) {
                    last.put("me", score(y.run(p)));
                    last.put("them", score(y.run(y.other(p))));
                }
                v.put("last", last);
                i = -1;
                break;
            }
        }
        if (state == State.PAUSE && m != null && p.in) {
            v.put("next", map("round", r.name, "opp", there(m.other(p)) ? m.other(p).name : null, "liga", r.day > 0,
                    "w", crest(m.other(p))));
        }
        if (state == State.FINISHED) {
            v.put("champion", champion == null ? null : champion.name);
            v.put("isChampion", champion == p);
        }
        v.put("in", p.in);
        v.put("outIn", p.outIn);
        return with(v, "view", "between");
    }

    private static Map<String, Object> with(Map<String, Object> m, String k, Object v) {
        m.put(k, v);
        return m;
    }

    private static Map<String, Object> score(Run r) {
        List<Integer> l = new ArrayList<>();
        for (int x : r.result) l.add(x);
        return map("right", r.correct, "n", r.qs.size(), "done", r.idx, "ms", r.timeMs, "res", l);
    }

    private Map<String, Object> run(Map<String, Object> v, Run r, long now, int loaded) {
        v.put("me", score(r));
        v.put("isPractice", r.practice);
        if (r.needStart && now >= r.openAt - 1000) return with(v, "view", "ready");
        // Bilder werden vorab geladen; erst danach erscheint die Frage und die Zeit beginnt.
        List<String> images = new ArrayList<>(r.qs.get(r.idx).images());
        Collections.sort(images); // verrät die richtige Antwort nicht
        if (!images.isEmpty() && r.shownAt == 0) v.put("load", map("idx", r.idx, "images", images));
        if (now < r.openAt) {
            v.put("startIn", r.openAt - now);
            return with(v, "view", r.idx == 0 ? "countdown" : "soon");
        }
        if (r.shownAt == 0 && !images.isEmpty() && loaded != r.idx) return with(v, "view", "load");
        if (r.shownAt == 0) r.shownAt = now;
        Question q = r.qs.get(r.idx);
        v.put("q", map("idx", r.idx, "n", r.qs.size(), "topic", q.topic, "text", q.text, "a", four(r, r.idx),
                "left", Math.max(0, r.shownAt + seconds * 1000L - now), "limit", seconds * 1000L));
        return with(v, "view", "question");
    }

    /** Turnierbaum für Beamer, Lehrer und Zuschauer. Enthält nie Fragen oder Lösungen. */
    synchronized Map<String, Object> board() {
        tick();
        List<Object> rs = new ArrayList<>();
        for (Round r : rounds) {
            if (r.day > 0 && r != current()) continue; // frühere Spieltage stecken in der Tabelle
            rs.add(round(r));
        }
        List<Object> names = new ArrayList<>();
        for (Player p : players) names.add(map("id", p.id, "name", p.name, "w", crest(p), "on", online(p), "bot", p.bot, "in", p.in));
        List<Object> t = new ArrayList<>();
        if (!order.isEmpty() && state != State.LOBBY) {
            for (Row w : table()) {
                t.add(map("name", w.p.name, "w", crest(w.p), "g", w.games, "s", w.won, "u", w.drawn, "v", w.lost,
                        "plus", w.plus, "minus", w.minus, "p", w.points, "ms", w.ms));
            }
        }
        long now = now();
        return map("table", t, "lastDay", lastDay, "finals", finals, "state", state.name(), "code", code, "players", names, "rounds", rs,
                "champion", champion == null ? null : champion.name,
                "startIn", state == State.ROUND ? Math.max(0, roundStart - now) : 0,
                "autoIn", state == State.PAUSE && auto ? Math.max(0, pauseSince + AUTO_PAUSE - now) : -1,
                "n", questions, "seconds", seconds, "practice", ranking());
    }

    private Map<String, Object> round(Round r) {
        List<Object> ms = new ArrayList<>();
        for (Match m : r.matches) {
            ms.add(map("a", side(m, m.a), "b", side(m, m.b), "decided", m.decided, "draw", m.draw, "reason", m.decided ? m.reason : ""));
        }
        List<String> lucky = new ArrayList<>();
        for (Player p : r.lucky) lucky.add(p.name);
        return map("name", r.name, "day", r.day, "pre", r.preliminary, "matches", ms, "lucky", lucky);
    }

    /** So viele Runden sind gespielt oder laufen gerade. */
    private int played() {
        return state == State.LOBBY ? 0 : state == State.PAUSE ? rounds.size() - 1 : rounds.size();
    }

    /** Ergebnisse einer gespielten Runde zum Nachschlagen; i = -1 ist die letzte. */
    synchronized Map<String, Object> results(String token, int i) {
        Player p = need(token);
        tick();
        int n = played();
        if (n == 0) throw new Oops("Es gibt noch keine Ergebnisse.");
        if (i < 0 || i >= n) i = n - 1;
        List<String> names = new ArrayList<>();
        for (Round r : rounds.subList(0, n)) names.add(r.name);
        boolean mine = false;
        for (Match m : rounds.get(i).matches) if ((m.a == p || m.b == p) && m.decided && m.ra != null) mine = true;
        return map("i", i, "names", names, "live", state == State.ROUND && i == n - 1, "round", round(rounds.get(i)), "mine", mine);
    }

    /** Fragen und eigene Antworten eines Duells, erst wenn es entschieden ist: Bis dahin spielt der Gegner vielleicht noch dieselben Fragen. */
    synchronized Map<String, Object> review(String token, int i) {
        Player p = need(token);
        tick();
        if (i >= 0 && i < played()) for (Match m : rounds.get(i).matches) {
            if (m.a != p && m.b != p || !m.decided || m.ra == null) continue;
            Run r = m.run(p);
            List<Object> l = new ArrayList<>();
            for (int k = 0; k < r.qs.size(); k++) {
                Question q = r.qs.get(k);
                l.add(map("topic", q.topic, "text", q.text, "a", four(r, k), "right", r.perms.get(k).indexOf(0), "choice", r.choice[k]));
            }
            return map("i", i, "round", rounds.get(i).name, "opp", m.other(p).name, "me", score(r), "them", score(m.run(m.other(p))), "qs", l);
        }
        throw new Oops("Dieses Duell kann man nicht ansehen.");
    }

    private static List<String> four(Run r, int k) {
        List<String> l = new ArrayList<>();
        for (int i : r.perms.get(k)) l.add(i == 0 ? r.qs.get(k).right : r.qs.get(k).wrong.get(i - 1));
        return l;
    }

    private Object side(Match m, Player p) {
        if (p == null) return null;
        Run r = m.run(p);
        return map("name", p.name, "w", crest(p), "right", r == null ? -1 : r.correct, "done", r == null ? 0 : r.idx,
                "ms", r == null ? 0 : r.timeMs, "won", m.winner == p, "gone", p.removed);
    }

    private List<Object> ranking() {
        List<Player> l = new ArrayList<>(players);
        l.removeIf(p -> p.practiceTotal == 0);
        l.sort(Comparator.comparingInt((Player p) -> -p.practiceRight).thenComparingInt(p -> p.practiceTotal));
        List<Object> out = new ArrayList<>();
        for (Player p : l.subList(0, Math.min(5, l.size()))) out.add(map("name", p.name, "right", p.practiceRight, "total", p.practiceTotal));
        return out;
    }

    synchronized Map<String, Object> teacher() {
        Map<String, Object> v = board();
        List<Object> t = new ArrayList<>();
        bank.topics().forEach((k, qs) -> t.add(map("name", k, "count", qs.size(), "on", !off.contains(k))));
        List<Question> hard = new ArrayList<>(bank.all);
        hard.removeIf(q -> q.asked == 0 || q.correct == q.asked);
        hard.sort(Comparator.comparingDouble((Question q) -> (double) q.correct / q.asked).thenComparingInt(q -> -q.asked));
        List<Object> h = new ArrayList<>();
        for (Question q : hard.subList(0, Math.min(10, hard.size()))) {
            h.add(map("text", q.text, "right", q.right, "asked", q.asked, "correct", q.correct));
        }
        v.putAll(map("topics", t, "rev", bankRev, "epoch", epoch, "auto", auto, "practiceOk", practiceAllowed, "hard", h,
                "pool", pool().size(), "league", league, "days", days, "listOnly", listOnly, "own", ownNames, "crests", crests));
        Map<String, Integer> count = new LinkedHashMap<>();
        for (Names.Entry e : fixedNames) count.merge(e.list(), 1, Integer::sum);
        count.put(Names.OWN, ownList.size());
        List<Object> ls = new ArrayList<>();
        count.forEach((k, c) -> ls.add(map("name", k, "count", c, "on", lists.contains(k))));
        v.put("lists", ls);
        v.put("free", names().size());
        return v;
    }

    synchronized void settings(Map<String, String> p) {
        auto = "1".equals(p.get("auto"));
        practiceAllowed = "1".equals(p.get("practice"));
        ownNames = p.getOrDefault("own", "");
        if (ownNames.length() > 20000) ownNames = ownNames.substring(0, 20000);
        ownList = Names.parse(ownNames, Names.OWN).stream().map(e -> new Names.Entry(Names.OWN, e.name(), e.tag(), e.c1(), e.c2())).toList();
        crests.clear();
        for (String l : p.getOrDefault("crests", "").split("\n")) {
            int i = l.indexOf('=');
            if (i > 0 && crests.size() < 500 && Bank.IMAGE_ID.matcher(l.substring(i + 1)).matches()) crests.put(Names.plain(l.substring(0, i)), l.substring(i + 1));
        }
        // Ob es Halbfinale und Finale gibt, darf sich der Lehrer bis zum Ende des letzten Spieltags überlegen.
        if (state == State.LOBBY || state != State.FINISHED && current().day > 0) finals = "1".equals(p.get("finals"));
        if (state != State.LOBBY) return; // Spielregeln bleiben während des Turniers gleich
        questions = Math.max(3, Math.min(20, Integer.parseInt(p.getOrDefault("n", "9"))));
        seconds = Math.max(5, Math.min(120, Integer.parseInt(p.getOrDefault("seconds", "20"))));
        off.clear();
        off.addAll(List.of(p.getOrDefault("off", "").split("\n")));
        league = "1".equals(p.get("league"));
        days = Math.max(0, Math.min(38, Integer.parseInt(p.getOrDefault("days", "5"))));
        lists.clear();
        lists.addAll(List.of(p.getOrDefault("lists", "").split("\n")));
        listOnly = "1".equals(p.get("listOnly"));
        if (listOnly && names().isEmpty()) {
            listOnly = false;
            throw new Oops("Die gewählte Namensliste ist leer.");
        }
    }

    synchronized void setBank(Bank b) {
        bank = b;
        bankRev++;
    }
}
