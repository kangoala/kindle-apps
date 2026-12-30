package quiz;

import java.nio.file.*;
import java.util.*;

/** Prüft Turnierbaum, Wertung, Abbrüche und das Einlesen der Fragen mit künstlicher Uhr. */
public class TurnierTest {
    static long clock = 1_000_000;
    static int checks;

    static void ok(boolean b, String what) {
        checks++;
        if (!b) throw new AssertionError(what);
    }

    static Room room() throws Exception {
        Room r = new Room() {
            @Override long now() { return clock; }
        };
        r.setBank(Bank.parse(Files.readString(Path.of("web/beispiel.txt"))));
        ok(r.bank.errors.isEmpty() && r.bank.all.size() > 250, "Beispiele " + r.bank.errors);
        return r;
    }

    @SuppressWarnings("unchecked")
    static Map<String, Object> m(Object o) { return (Map<String, Object>) o; }

    /** Spielt alle Menschen, bis das Turnier zu Ende ist. skill: Name → Trefferquote und Antwortzeit. */
    static void play(Room r, List<Room.Player> humans, Set<Room.Player> offline, Random rnd, int quitAt) {
        Map<Room.Player, long[]> plan = new HashMap<>();
        int steps = 0;
        while (r.state != Room.State.FINISHED) {
            ok(++steps < 200000, "Turnier endet nicht");
            clock += 100;
            r.tick();
            if (r.state == Room.State.PAUSE) {
                Room.Round last = r.rounds.get(r.rounds.size() - 2), next = r.rounds.get(r.rounds.size() - 1);
                for (Room.Match x : last.matches) if (x.ra != null && !x.a.removed && !x.b.removed) {
                    Room.Player w = x.ra.correct != x.rb.correct ? (x.ra.correct > x.rb.correct ? x.a : x.b)
                            : x.ra.timeMs != x.rb.timeMs ? (x.ra.timeMs < x.rb.timeMs ? x.a : x.b) : x.winner;
                    ok(w == x.winner, "falscher Sieger");
                }
                ok(Integer.bitCount(next.matches.size()) == 1, "Baum geht nicht auf");
                if (quitAt == r.rounds.size() && !humans.isEmpty()) offline.add(humans.get(rnd.nextInt(humans.size())));
                r.next();
            }
            for (Room.Player p : humans) {
                if (offline.contains(p) || p.removed) continue;
                Map<String, Object> v = r.view(p.token, null);
                if ("ready".equals(v.get("view"))) r.ready(p.token);
                if (!"question".equals(v.get("view"))) continue;
                Map<String, Object> q = m(v.get("q"));
                int idx = (Integer) q.get("idx");
                long[] pl = plan.get(p);
                if (pl == null || pl[0] != idx || pl[2] != r.rounds.size()) plan.put(p, pl = new long[]{idx, clock + 500 + rnd.nextInt(24000), r.rounds.size()});
                if (clock >= pl[1]) r.answer(p.token, idx, rnd.nextInt(4), -5);
            }
        }
    }

    @SuppressWarnings("unchecked")
    static void liga(Random rnd) throws Exception {
        for (int n = 2; n <= 17; n++) for (int days : new int[]{0, 1, 4}) for (int variant = 0; variant < 3; variant++) {
            Room r = room();
            r.league = true;
            r.finals = variant != 1;
            r.days = days;
            r.questions = 3;
            for (int i = 0; i < n; i++) r.addBot(40 + 3 * i);
            r.start();
            int want = days == 0 ? (n % 2 == 0 ? n - 1 : n) : days, steps = 0;
            Map<String, Integer> pairs = new HashMap<>();
            while (r.state != Room.State.FINISHED) {
                ok(++steps < 100000, "Liga endet nicht");
                clock += 200;
                r.tick();
                if (variant == 2 && n > 3 && r.rounds.size() == 2 && r.players.size() == n) r.remove(r.players.get(1).id);
                if (r.state == Room.State.PAUSE) r.next();
            }
            int played = 0;
            for (Room.Round x : r.rounds) {
                if (x.day == 0) continue;
                played++;
                Set<Room.Player> once = new HashSet<>();
                for (Room.Match m : x.matches) for (Room.Player p : new Room.Player[]{m.a, m.b}) if (p != null) ok(once.add(p), "doppelt am Spieltag");
                ok(once.size() == n, "alle eingeteilt");
                for (Room.Match m : x.matches) if (m.a != null && m.b != null) pairs.merge(Math.min(m.a.id, m.b.id) + "-" + Math.max(m.a.id, m.b.id), 1, Integer::sum);
            }
            ok(played == want, "Spieltage " + played + " statt " + want);
            if (days == 0) ok(pairs.size() == n * (n - 1) / 2 && Collections.max(pairs.values()) == 1, "jeder gegen jeden");
            int left = r.players.size(), before = want > 1 ? left : n;
            ok(r.rounds.size() - played == (r.finals ? before > 3 ? 2 : 1 : 0), "Finalrunden bei " + n);
            List<Map<String, Object>> t = (List<Map<String, Object>>) r.board().get("table");
            ok(t.size() == left, "Tabelle " + t.size());
            int plus = 0, minus = 0;
            for (int i = 0; i < t.size(); i++) {
                Map<String, Object> z = t.get(i);
                int s = (Integer) z.get("s"), u = (Integer) z.get("u");
                ok((Integer) z.get("p") == 3 * s + u && (Integer) z.get("g") == s + u + (Integer) z.get("v"), "Punkte");
                plus += (Integer) z.get("plus");
                minus += (Integer) z.get("minus");
                if (i > 0) {
                    Map<String, Object> o = t.get(i - 1);
                    int po = (Integer) o.get("p"), pz = (Integer) z.get("p");
                    int d1 = (Integer) o.get("plus") - (Integer) o.get("minus"), d2 = (Integer) z.get("plus") - (Integer) z.get("minus");
                    ok(po > pz || po == pz && d1 >= d2, "Reihenfolge");
                    if (po == pz && d1 == d2 && n % 2 == 0 && variant != 2) ok((Long) o.get("ms") <= (Long) z.get("ms"), "Zeit entscheidet");
                }
            }
            if (left == n) ok(plus == minus, "Summe der Treffer");
            if (!r.finals) ok(r.champion.name.equals(t.get(0).get("name")), "Tabellenerster gewinnt");
        }
        // Der Lehrer entscheidet erst am letzten Spieltag, dass es doch kein Finale gibt; alte Spieltage bleiben einsehbar
        for (boolean fin : new boolean[]{false, true}) {
            Room q = room();
            Room.Player h = q.join(q.code, "Anna", "1");
            for (int i = 0; i < 5; i++) q.addBot(70);
            q.settings(Map.of("league", "1", "days", "2", "finals", fin ? "0" : "1", "n", "3"));
            for (int d = 0; d < 2; d++) {
                if (d == 0) q.start(); else q.next();
                if (d == 1) q.settings(Map.of("finals", fin ? "1" : "0"));
                q.endRound();
            }
            ok(q.state == (fin ? Room.State.PAUSE : Room.State.FINISHED), "Ende der Liga umgestellt");
            for (int d = 0; d < 2; d++) {
                Map<String, Object> e = q.results(h.token, d);
                ok(((List<?>) e.get("names")).size() == 2 && ((Map<?, ?>) e.get("round")).get("name").equals("Spieltag " + (d + 1)), "früherer Spieltag");
                ok(((List<?>) q.review(h.token, d).get("qs")).size() == 3, "Fragen von Spieltag " + (d + 1));
                Json.of(e);
            }
        }
        // Namensliste
        Room r = room();
        r.fixedNames = Names.parse(Files.readString(Path.of("web/vereine.txt")), "");
        ok(r.fixedNames.size() == 102, "Vereine " + r.fixedNames.size());
        ok(r.fixedNames.stream().filter(e -> e.list().equals("3. Liga")).count() == 20, "3. Liga");
        r.settings(Map.of("listOnly", "1", "lists", "1. Bundesliga\nEigene Liste", "own", "Team Zahnrad\nTeam Ölkanne | ÖLK | #112233\n\nTeam Zahnrad"));
        ok(((List<?>) r.entrance(r.code).get("names")).size() == 20, "Auswahl");
        ok(r.join(r.code, "fc bayern münchen", "1").name.equals("FC Bayern München"), "Verein");
        for (String bad : new String[]{"FC Bayern München", "Hertha BSC", "Otto"}) {
            boolean thrown = false;
            try { r.join(r.code, bad, "2"); } catch (Room.Oops e) { thrown = true; }
            ok(thrown, bad);
        }
        ok(Names.plain("1. FC Köln").equals(Names.plain("1-fc-koeln")), "Wappen-Dateiname");
        Json.of(r.teacher());
    }

    public static void main(String[] a) throws Exception {
        Random rnd = new Random(5);
        for (int n = 2; n <= 40; n++) {
            for (int variant = 0; variant < 4; variant++) {
                Room r = room();
                r.auto = false;
                List<Room.Player> hs = new ArrayList<>();
                for (int i = 0; i < n; i++) {
                    if (variant == 1 && i % 3 == 0) r.addBot(70);
                    else hs.add(r.join(r.code, "Schüler " + i, variant == 2 ? "geraet" + i / 2 : "g" + i));
                }
                Set<Room.Player> off = new HashSet<>();
                r.start();
                int first = r.rounds.get(0).matches.size();
                ok(first == (n + 1) / 2, "alle spielen in der ersten Runde");
                if (variant == 3) {
                    off.add(hs.get(0));
                    r.remove(hs.get(n - 1).id);
                    if (n > 2) hs.remove(n - 1);
                }
                play(r, hs, off, rnd, variant == 3 ? 2 : -1);
                ok(r.champion != null, "kein Sieger bei " + n + "/" + variant);
                int size = Integer.highestOneBit(n);
                ok(r.rounds.size() == Integer.numberOfTrailingZeros(size) + (size == n ? 0 : 1) || variant == 3, "Rundenzahl " + n + ": " + r.rounds.size());
                Json.of(r.teacher());
                r.lobby(false);
                r.tick();
            }
        }
        liga(rnd);
        // Gleich viele richtig: der Schnellere gewinnt; geschönte Zeit vom Handy zählt nicht
        Room r = room();
        Room.Player x = r.join(r.code, "Anna", "1"), y = r.join(r.code, "Ben", "2");
        r.start();
        clock += Room.COUNTDOWN;
        boolean early = false;
        try { r.review(x.token, 0); early = true; } catch (Room.Oops e) { /* richtig */ }
        ok(!early, "kein Rückblick während des Duells");
        for (int i = 0; i < 9; i++) {
            r.view(x.token, null);
            r.view(y.token, null);
            Room.Match k = r.rounds.get(0).matches.get(0);
            int rx = k.run(x).perms.get(i).indexOf(0), ry = k.run(y).perms.get(i).indexOf(0);
            clock += 2000;
            r.answer(x.token, i, rx, 1900);
            clock += 3000;
            ok(Boolean.FALSE.equals(r.answer(x.token, i, rx, 10).get("ok")), "doppelte Antwort zählt nicht");
            r.answer(y.token, i, ry, 1);
            clock += Room.FEEDBACK;
        }
        ok(r.champion == x, "schneller gewinnt");
        Map<String, Object> rb = r.review(x.token, 0);
        for (Object o : (List<?>) rb.get("qs")) ok(((Map<?, ?>) o).get("choice").equals(((Map<?, ?>) o).get("right")), "Rückblick zeigt eigene Antwort");
        ok(((List<?>) rb.get("qs")).size() == 9 && Boolean.TRUE.equals(r.results(x.token, -1).get("mine")), "Rückblick");
        Json.of(rb);
        ok(r.rounds.get(0).matches.get(0).run(x).timeMs == 9 * 1900 && r.rounds.get(0).matches.get(0).run(y).timeMs == 9 * 5000, "Zeiten");
        // Beitritt
        for (String[] bad : new String[][]{{"0000", "Neu"}, {r.code, "anna"}, {r.code, " "}, {r.code, "abcdefghijklmnopqrstuvw"}}) {
            boolean thrown = false;
            try { r.join(bad[0], bad[1], "3"); } catch (Room.Oops e) { thrown = true; }
            ok(thrown, "Beitritt " + bad[1]);
        }
        clock += Room.TAKEOVER + 1;
        String old = x.token;
        ok(r.join(r.code, "Anna", "9") == x && !old.equals(x.token), "Platz zurückbekommen");
        // Fragen einlesen
        Bank b = Bank.parse("Thema\tFrage\tRichtig\tF\tF\tF\nMetall\tWas rostet?\tEisen\tGold\tHolz\tGlas\n"
                + "\"Was ist; schwer?\";Blei;Feder;Luft;Watte\n\nThema: Technik: Zeichnen\n1. Welche Linie ist breit?\na) Hilfslinie\nb) sichtbare Kante*\nc) Maßlinie\nd) Mittellinie\n"
                + "2. Ohne Stern?\na) 1\nb) 2\nc) 3\nd) 4\n\nKurz | ja | nein\nDoppelt | a | a | b | c\nThema: X\nA|1|2|3|4");
        ok(b.all.size() == 4 && b.errors.size() == 3, b.all.size() + " " + b.errors);
        ok(b.all.get(0).topic.equals("Metall") && b.all.get(1).text.equals("Was ist; schwer?"), "Spalten");
        ok(b.all.get(2).right.equals("sichtbare Kante") && b.all.get(2).text.equals("Welche Linie ist breit?") && b.all.get(2).topic.equals("Technik: Zeichnen"), "Block");
        ok(Bank.parse(b.text()).text().equals(b.text()), "Rundreise");
        // Bilder: Zeit läuft erst, wenn das Handy sie geladen hat
        Bank bb = Bank.parse("Was ist das? [Bild: 0123456789abcdef ] | [bild:aaaaaaaaaaaaaaaa] | [bild:bbbbbbbbbbbbbbbb] Rad | Luft | Öl\nX [bild:rad.jpg]|1|2|3|4");
        ok(bb.all.size() == 1 && bb.errors.size() == 1 && bb.errors.get(0).contains("rad.jpg"), "Bilder " + bb.errors);
        ok(bb.all.get(0).images().size() == 3 && bb.all.get(0).wrong.get(0).equals("Rad [bild:bbbbbbbbbbbbbbbb]"), "Bildkennungen " + bb.all.get(0).images());
        ok(Bank.parse(bb.text()).text().equals(bb.text()), "Rundreise mit Bild");
        Room g = room();
        g.setBank(bb);
        g.questions = 1;
        Room.Player u = g.join(g.code, "Uta", "1"), w = g.join(g.code, "Willi", "2");
        g.start();
        ok(g.view(u.token, null).containsKey("load"), "Bilder schon im Countdown");
        clock += Room.COUNTDOWN;
        ok("load".equals(g.view(u.token, null).get("view")), "wartet auf Bilder");
        clock += 3000;
        ok("question".equals(g.view(u.token, null, 0).get("view")), "Frage nach dem Laden");
        clock += 1000;
        g.answer(u.token, 0, g.rounds.get(0).matches.get(0).run(u).perms.get(0).indexOf(0), 1000);
        ok(g.rounds.get(0).matches.get(0).run(u).timeMs == 1000, "Ladezeit zählt nicht");
        g.view(w.token, null);
        clock += 11100;
        g.view(w.token, null);
        clock += 100;
        g.tick();
        ok("question".equals(g.view(w.token, null).get("view")), "lädt es nie, geht es trotzdem weiter");
        System.out.println("Alles in Ordnung, " + checks + " Prüfungen.");
    }
}
