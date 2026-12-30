import java.util.Arrays;
import java.util.Collections;
import java.util.function.BooleanSupplier;

import org.json.JSONObject;

import de.bb6.minigolf.game.Round;
import de.bb6.minigolf.net.Session;

/** Prüft Zählung, Rangliste, Speichern und den WLAN-Abgleich ohne Android (json.jar nötig). */
public class Test {
    static void ok(boolean b, String what) {
        System.out.println((b ? "ok    " : "FEHLER ") + what);
        if (!b) System.exit(1);
    }

    static void await(BooleanSupplier c, String what) throws Exception {
        for (int i = 0; i < 100 && !c.getAsBoolean(); i++) Thread.sleep(50);
        ok(c.getAsBoolean(), what);
    }

    static Round.Player p(Session s, String name) {
        Round r = s.view();
        if (r != null) for (Round.Player p : r.players) if (p.name.equals(name)) return p;
        return null;
    }

    static int val(Session s, String name, int hole) {
        Round.Player p = p(s, name);
        return p == null ? -1 : p.s[hole];
    }

    public static void main(String[] a) throws Exception {
        Round r = new Round(1, "Test", 3, 7);
        int x = r.add("Anna", "h").id, y = r.add("Ben", "h").id, z = r.add("anna", "h").id;
        ok(r.player(z).name.equals("anna 2"), "doppelte Namen werden unterschieden");
        for (int h = 0; h < 3; h++) {
            r.set(x, h, 2);
            r.set(y, h, h + 1);
            r.set(z, h, 7);
        }
        ok(!r.set(x, 0, 8) && !r.set(x, 3, 1), "ungültige Einträge abgelehnt");
        ok(r.player(x).total() == 6 && r.player(y).aces() == 1 && r.complete(), "Summe, Ass, vollständig");
        ok(r.rank(r.player(x)) == 1 && r.rank(r.player(y)) == 1 && r.rank(r.player(z)) == 3, "Gleichstand 1, 1, 3");
        r.set(x, 2, 0);
        ok(r.rank(r.player(x)) == 3 && r.firstOpen() == 2, "wer weniger Bahnen gespielt hat, steht hinten");
        ok(Round.fromJson(new JSONObject(r.toJson().toString())).toJson().toString().equals(r.toJson().toString()), "Speichern und Laden");

        Round g = new Round(10, "", 9, 7);
        g.add("Host", "h");
        final int port = 47911;
        Session host = Session.host(g, "h", Runnable::run, port);
        Session c = Session.join("127.0.0.1:" + port, Arrays.asList("Robo", "Rita"), "c", Runnable::run);
        await(() -> p(c, "Rita") != null && host.view().players.size() == 3, "zwei Spieler treten bei");
        final Session c0 = c;
        c.set(p(c, "Robo").id, 0, 4);
        c.set(p(c, "Robo").id, 0, 3);
        await(() -> val(host, "Robo", 0) == 3, "Eintrag kommt beim Gastgeber an");
        c.set(p(c, "Host").id, 0, 5);
        await(() -> val(c0, "Host", 0) == 0, "fremde Spieler sind geschützt");
        host.set(p(host, "Robo").id, 0, 2);
        await(() -> val(c0, "Robo", 0) == 2, "Gastgeber verbessert, Mitspieler sieht es");

        Round saved = host.view();
        host.close();
        await(() -> !c0.isConnected(), "Verbindung getrennt");
        c.set(p(c, "Rita").id, 1, 6);
        ok(val(c, "Rita", 1) == 6, "ohne Verbindung weiter eintragen");
        JSONObject state = new JSONObject(c.save().toString());
        c.close();
        Session host2 = Session.host(saved, "h", Runnable::run, port);
        Session c2 = Session.resume(state, "c", Runnable::run);
        await(() -> val(host2, "Rita", 1) == 6, "nachgeschickt nach Neustart beider Tablets");
        ok(host2.view().players.size() == 3, "keine doppelten Spieler");
        c2.close();
        Session c3 = Session.join("127.0.0.1:" + port, Arrays.asList("Robo", "Rita"), "c", Runnable::run);
        await(() -> c3.view() != null, "neu beigetreten");
        ok(host2.view().players.size() == 3, "auch dann keine doppelten Spieler");
        host2.change(() -> host2.hostRound().done = true);
        await(() -> c3.view().done, "Ende kommt an");
        host2.restart(20);
        await(() -> c3.view().id == 20 && !c3.view().done && val(c3, "Robo", 0) == 0, "neue Runde auf allen Tablets");
        c3.set(p(c3, "Robo").id, 0, 1);
        await(() -> val(host2, "Robo", 0) == 1, "Eintrag in der neuen Runde");
        Session d = Session.join("127.0.0.1:" + port, Arrays.asList("1", "2", "3", "4", "5", "6"), "d", Runnable::run);
        await(() -> host2.view().players.size() == 8, "höchstens 8 Spieler");
        Session e = Session.join("127.0.0.1:" + port, Collections.singletonList("Neu"), "e", Runnable::run);
        await(e::wasRejected, "voller Zettel lehnt ab");
        System.exit(0);
    }
}
