import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Random;
import java.util.function.BooleanSupplier;

import org.json.JSONObject;

import de.bb6.kegeln.game.Game;
import de.bb6.kegeln.game.RoundRules;
import de.bb6.kegeln.game.Rules;
import de.bb6.kegeln.game.TurnRules;
import de.bb6.kegeln.game.Variant;
import de.bb6.kegeln.net.Session;

/** Prüft alle Spielregeln, Verbessern, Speichern und den WLAN-Abgleich ohne Android (json.jar nötig). */
public class Test {
    static final int K = Game.KRANZ, P = Game.PUDEL;
    static int uid;

    static void ok(boolean b, String what) {
        System.out.println((b ? "ok    " : "FEHLER ") + what);
        if (!b) System.exit(1);
    }

    static void await(BooleanSupplier c, String what) throws Exception {
        for (int i = 0; i < 100 && !c.getAsBoolean(); i++) Thread.sleep(50);
        ok(c.getAsBoolean(), what);
    }

    static Game game(Variant v, int teams, int players, int... opts) {
        Game g = new Game(1000, v, opts.length == 0 ? v.defaults() : opts, teams);
        for (int i = 0; i < players; i++) g.add("" + (char) ('A' + i), "h", teams == 0 ? 0 : i % teams);
        return g;
    }

    static String put(Game g, int pid, int v, int x) {
        return g.add(new Game.Throw("u" + ++uid, pid, v, x), g.expected(pid));
    }

    /** Mehrere Würfe eines Spielers oder, bei pid 0, reihum. */
    static Rules play(Game g, int pid, int... vs) {
        for (int v : vs) {
            int p = pid == 0 ? Rules.of(g).turn() : pid;
            String e = put(g, p, v, 0);
            if (e != null) ok(false, g.variant + " Wurf " + v + ": " + e);
        }
        return Rules.of(g);
    }

    static String score(Game g, int side) {
        Rules r = Rules.of(g);
        return r.score(r.sides.get(side));
    }

    static void rules() {
        Game g = game(Variant.VOLLE, 0, 2, 2, 3);
        play(g, 1, 9, K, P, 4, 5, 6);
        ok(score(g, 0).equals("32") && put(g, 1, 3, 0) != null, "Volle: Summe, Kranz 8, Pudel 0, nicht mehr als erlaubt");
        ok(Arrays.equals(Rules.of(g).stats(1), new int[]{6, 32, 1, 1, 1}), "Statistik");

        g = game(Variant.ABRAEUMEN, 0, 1, 2, 3);
        play(g, 1, 7);
        ok(put(g, 1, 3, 0) != null && put(g, 1, K, 0) != null, "Abräumen: nur was noch steht");
        play(g, 1, 2, 9);
        ok(score(g, 0).equals("18"), "Abräumen: neu aufgestellt");
        play(g, 1, K);
        ok(Rules.of(g).standing(1) == 1, "nach dem Kranz steht nur der König");
        String first = g.log.get(0).uid;
        ok(g.edit(first, 8, 0) != null && score(g, 0).equals("26"), "unmögliche Verbesserung abgelehnt, Stand bleibt");

        g = game(Variant.WETTKAMPF, 0, 1, 1, 10);
        play(g, 1, 7, 7, 7, 7, 7, 7);
        ok(Rules.of(g).standing(1) == 2, "Volle, dann Abräumen");
        play(g, 1, 2, 9, 5, 4);
        ok(score(g, 0).equals("62") && Rules.of(g).complete(), "Wettkampf 35 + 27");

        g = game(Variant.TREPPE, 0, 1, 1);
        play(g, 1, 5, 4, 3, 0);
        ok(score(g, 0).equals("36") && Rules.of(g).complete(), "Treppe: 12 Holz mal 3 Treffer");

        g = game(Variant.BERGTAL, 0, 1, 8);
        play(g, 1, 7, 2, 5, P);
        ok(score(g, 0).equals("1"), "Berg und Tal: 7 − 2 + 5 − 9");

        g = game(Variant.HAUSNR_GROSS, 0, 2, 1);
        put(g, 1, 8, 3);
        ok(put(g, 1, 9, 3) != null, "Hausnummer: Stelle nur einmal");
        put(g, 1, 4, 1);
        put(g, 1, 6, 2);
        ok(score(g, 0).equals("864"), "große Hausnummer 864");
        g = game(Variant.HAUSNR_KLEIN, 0, 2, 1);
        put(g, 1, P, 1);
        put(g, 1, 2, 3);
        put(g, 1, 4, 2);
        ok(score(g, 0).equals("249"), "kleine Hausnummer: Pudel zählt 9");
        Rules r = Rules.of(g);
        ok(r.rank(r.sides.get(0)) == 1, "wer noch nicht geworfen hat, führt nicht");

        g = game(Variant.SIEBENER, 0, 1);
        put(g, 1, 6, 0);
        ok(put(g, 1, 8, 0) != null && put(g, 1, 8, 49) == null && score(g, 0).equals("1"), "Siebener: 48 bei 49");
        put(g, 1, 5, 0);
        ok(put(g, 1, 5, 49) != null && put(g, 1, 5, 21) == null && score(g, 0).equals("5"), "Zielzahl nur einmal");

        int[][] hands = {{1, 3, 5, 7, 9, 0}, {4, 4, 1, 2, 7, 1}, {4, 4, 2, 2, 7, 2}, {4, 4, 4, 2, 7, 3}, {7, 5, 4, 6, 3, 4}, {4, 4, 7, 7, 7, 5}, {8, K, 8, 8, 1, 6}, {6, 6, 6, 6, 6, 7}};
        for (int[] h : hands) {
            g = game(Variant.POKER, 0, 1, 1);
            r = play(g, 1, Arrays.copyOf(h, 5));
            ok(score(g, 0).equals("" + h[5]), "Poker " + ((RoundRules) r).roundText(((RoundRules) r).roundsOf(1).get(0), 0));
        }

        g = game(Variant.SECHSTAGE, 2, 4, 0);
        play(g, 1, 5, 5);
        play(g, 2, 9, 1);
        play(g, 3, 5, 6);
        ok(score(g, 0).equals("21"), "Sechstage: Tag noch offen");
        play(g, 4, 1, 1);
        ok(score(g, 0).equals("23") && score(g, 1).equals("12"), "Tagessieger bekommt 2 extra");
        g = game(Variant.SECHSTAGE, 0, 1, 1);
        play(g, 1, 5, 5, 6, 6);
        ok(score(g, 0).equals("34"), "steigend: 10 + 2 × 12");

        g = game(Variant.VOLLE, 2, 3, 1, 1);
        play(g, 1, 8);
        play(g, 2, 7);
        play(g, 3, 5);
        ok(score(g, 0).equals("Ø 6,5") && score(g, 1).equals("Ø 7"), "ungleiche Mannschaften: Durchschnitt");

        g = game(Variant.AERGERN, 0, 3, 30);
        play(g, 0, 5, 7, 9, 2);
        ok(score(g, 0).equals("7") && score(g, 1).equals("0"), "Ärger: B fällt auf 0");
        ok(put(g, 1, 5, 0) != null, "nur wer dran ist");
        play(g, 0, 9, 9, 9, 9, 9, 9);
        ok(!Rules.of(g).complete() && score(g, 2).equals("9"), "C wird von B eingeholt und beginnt neu");

        g = game(Variant.PARTIE51, 0, 1);
        play(g, 0, K, K, 9);
        ok(score(g, 0).equals("58"), "51er: 21 + 21 + 16");
        play(g, 0, 6);
        ok(score(g, 0).equals("51") && Rules.of(g).complete(), "Abziehen bis genau 51");

        g = game(Variant.AB15, 0, 1, 15);
        play(g, 0, 4, 2, 9, 9);
        ok(score(g, 0).equals("7"), "15 ab: 15 + 2 − 5 − 5");

        g = game(Variant.FUCHSJAGD, 0, 3, 50, 2);
        play(g, 0, 3, 3, 4); // Fuchs A 6, Jäger B 4
        ok(Rules.of(g).turn() == 1, "Fuchs wirft nach jedem Jäger");
        play(g, 0, 1, 5); // A 7, C → 9
        ok(score(g, 1).equals("1") && score(g, 2).equals("1") && Rules.of(g).turn() == 2, "Fuchs gefangen, nächster Fuchs ist B");
        play(g, 0, 9, 9, 1, 9, 1, 9, 1, 9, 1, 9);
        ok(score(g, 1).equals("3") && Rules.of(g).turn() == 3, "Fuchs entkommt");

        g = game(Variant.IMMERMEHR, 0, 2, 0, 5);
        play(g, 0, 5, 5, 6);
        ok(score(g, 0).equals("11") && score(g, 1).equals("0"), "immer mehr");
        g = game(Variant.IMMERMEHR, 0, 2, 1, 5);
        play(g, 0, 3, P, 5);
        ok(score(g, 0).equals("8") && score(g, 1).equals("0"), "immer weniger: Pudel gilt als 9");

        g = game(Variant.SARG, 0, 3, 4, 0);
        play(g, 0, 7, 0, 2, 9);
        ok(score(g, 1).equals("1/4") && Rules.of(g).standing(2) == 9, "Sarg: Strich und neu aufgestellt");
        play(g, 0, 0, 1, 1, 0, 1, 1, 0);
        ok(score(g, 1).equals("raus") && Rules.of(g).turn() == 3, "B ist raus");
        play(g, 0, 1, 1, 1);
        ok(Rules.of(g).turn() == 3 || Rules.of(g).turn() == 1, "B wird übersprungen");

        g = game(Variant.TANNENBAUM, 0, 2, 15, 1);
        play(g, 0, 8, 1);
        ok(put(g, 1, 9, 0) != null && put(g, 1, 9, 5) == null, "Tannenbaum: Joker braucht eine Zahl");
        play(g, 0, 8);
        play(g, 0, 8);
        ok(score(g, 0).equals("13") && score(g, 1).equals("13"), "Gegner streicht, was bei mir schon weg ist");

        g = game(Variant.BINGO, 0, 2, 1);
        TurnRules.Bingo b = (TurnRules.Bingo) Rules.of(g);
        int[] card = b.card[0];
        put(g, 1, K, card[0]);
        play(g, 0, 0);
        put(g, 1, K, card[4]);
        play(g, 0, 0);
        put(g, 1, K, card[8]);
        ok(Rules.of(g).complete() && score(g, 0).equals("1 Reihe"), "Bingo schräg");

        g = game(Variant.FREI, 0, 2, 5, 1);
        put(g, 1, Game.POINTS, -12);
        put(g, 2, Game.POINTS, 30);
        r = Rules.of(g);
        ok(score(g, 0).equals("-12") && r.rank(r.sides.get(0)) == 1, "eigenes Spiel: niedrig gewinnt");
    }

    /** Zufällige Spiele aller Varianten: enden, bleiben gültig, überstehen Speichern und Verbessern. */
    static void random() throws Exception {
        Random rnd = new Random(7);
        for (Variant v : Variant.values()) {
            int max = 0;
            for (int n = 0; n < 60; n++) {
                int[] o = v.defaults();
                for (int i = 0; i < o.length; i++) o[i] = v.opts[i].values[rnd.nextInt(v.opts[i].values.length)];
                int teams = rnd.nextInt(3) == 0 ? 2 + rnd.nextInt(3) : 0;
                Game g = game(v, teams, Math.max(teams, 2) + rnd.nextInt(5), o);
                Rules r = Rules.of(g);
                while (!r.complete()) {
                    int pid = r.turn();
                    if (!v.ordered) do pid = g.players.get(rnd.nextInt(g.players.size())).id; while (!r.canThrow(pid));
                    r.hint(pid);
                    int val = v == Variant.FREI ? Game.POINTS : Math.min(r.standing(pid), Math.max(0, (int) Math.round(5 + 2.2 * rnd.nextGaussian())));
                    if (val == 8 && rnd.nextInt(4) == 0 && r.standing(pid) == 9) val = K;
                    List<Rules.Choice> c = r.choices(pid, val);
                    String e = put(g, pid, val, v == Variant.FREI ? rnd.nextInt(50) : c == null ? 0 : c.get(rnd.nextInt(c.size())).x);
                    if (e != null) ok(false, v + ": " + e);
                    if (rnd.nextInt(20) == 0) {
                        Game.Throw t = g.log.get(rnd.nextInt(g.log.size()));
                        g.edit(t.uid, rnd.nextInt(10), t.x);
                        if (rnd.nextInt(3) == 0) g.delete(t.uid);
                    }
                    r = Rules.of(g);
                    if (r.error != null) ok(false, v + " ungültig: " + r.error);
                    for (Rules.Side s : r.sides) {
                        r.score(s);
                        r.detail(s);
                    }
                    if (g.log.size() > 5000) ok(false, v + " endet nicht");
                }
                max = Math.max(max, g.log.size());
                r.ranking();
                Game h = Game.fromJson(new JSONObject(g.toJson().toString()));
                if (!h.toJson().toString().equals(g.toJson().toString())) ok(false, v + " Speichern");
            }
            ok(true, "60 Zufallsspiele " + v + " (längstes: " + max + " Würfe)");
        }
    }

    static Game.Player p(Session s, String name) {
        Game g = s.view();
        if (g != null) for (Game.Player p : g.players) if (p.name.equals(name)) return p;
        return null;
    }

    static String in(Session s, String name, int v) throws Exception {
        Game g = s.view();
        return s.op(g.opAdd("s" + ++uid, p(s, name).id, v, 0));
    }

    static int count(Session s, String name) {
        Game.Player q = p(s, name);
        return q == null ? -1 : s.view().count(q.id);
    }

    static void network() throws Exception {
        final int port = 47911;
        Game g = new Game(10, Variant.VOLLE, new int[]{3, 2}, 0);
        g.add("Host", "h", 0);
        Session host = Session.host(g, "h", Runnable::run, port);
        Session c = Session.join("127.0.0.1:" + port, Arrays.asList("Robo", "Rita"), "c", Runnable::run);
        await(() -> p(c, "Rita") != null && host.view().players.size() == 3, "zwei Spieler treten bei");
        ok(in(c, "Robo", 7) == null, "Eintrag am Mitspieler-Gerät");
        await(() -> count(host, "Robo") == 1, "kommt beim Gastgeber an");
        ok(in(c, "Host", 4) == null, "Mitschreiben für andere");
        await(() -> count(host, "Host") == 1, "kommt an");
        String robo = host.view().log.get(0).uid;
        host.op(Game.opEdit(robo, 5, 0));
        await(() -> c.view().log.get(0).v == 5, "Gastgeber verbessert, Mitspieler sieht es");
        JSONObject late = host.view().opAdd("doppelt", 1, 3, 0);
        in(host, "Host", 6);
        ok(host.op(late) != null, "derselbe Wurf von zwei Geräten zählt nur einmal");

        Game saved = host.view();
        host.close();
        await(() -> !c.isConnected(), "Verbindung getrennt");
        in(c, "Rita", 6);
        in(c, "Rita", 8);
        ok(count(c, "Rita") == 2, "ohne Verbindung weiter eintragen");
        JSONObject state = new JSONObject(c.save().toString());
        c.close();
        Session host2 = Session.host(saved, "h", Runnable::run, port);
        Session c2 = Session.resume(state, "c", Runnable::run);
        await(() -> count(host2, "Rita") == 2, "nachgeschickt nach Neustart beider Geräte");
        c2.close();
        Session c3 = Session.join("127.0.0.1:" + port, Arrays.asList("Robo", "Rita"), "c", Runnable::run);
        await(() -> c3.view() != null, "neu beigetreten");
        ok(host2.view().players.size() == 3, "keine doppelten Spieler");
        host2.change(() -> host2.hostGame().done = true);
        await(() -> c3.view().done, "Ende kommt an");

        host2.next(host2.hostGame().next(20, Variant.AERGERN, new int[]{30}, 0));
        await(() -> c3.view().id == 20 && c3.view().log.isEmpty(), "nächstes Spiel auf allen Geräten");
        in(host2, "Host", 5);
        await(() -> count(c3, "Host") == 1, "Wurf im Reihum-Spiel");
        ok(in(c3, "Rita", 5) != null && in(c3, "Robo", 5) == null, "nur wer dran ist");
        Session d = Session.join("127.0.0.1:" + port, Collections.singletonList("Neu"), "d", Runnable::run);
        await(() -> d.view() != null, "während des Reihum-Spiels mitschreiben");
        ok(p(d, "Neu") == null, "noch nicht als Spieler dabei");
        host2.next(host2.hostGame().next(30, Variant.POKER, new int[]{1}, 2));
        await(() -> p(d, "Neu") != null, "ab dem nächsten Spiel dabei");
        Session e = Session.join("127.0.0.1:" + port, Collections.emptyList(), "e", Runnable::run);
        await(() -> e.view() != null && host2.view().players.size() == 4, "nur mitschreiben, ohne eigenen Spieler");
    }

    public static void main(String[] a) throws Exception {
        rules();
        random();
        network();
        System.exit(0);
    }
}
