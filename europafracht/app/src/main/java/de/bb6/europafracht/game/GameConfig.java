package de.bb6.europafracht.game;

import org.json.JSONException;
import org.json.JSONObject;

/** Einstellungen aus der Vorauswahl. */
public class GameConfig {
    public int startCash = 3000;
    public int rounds = 20;          // Spielende nach so vielen Runden (0 = aus)
    public int target = 0;           // oder: wer zuerst so viel Geld hat (0 = aus)
    public int capacity = 2;         // so viele Ladungen passen gleichzeitig auf den Lkw
    public int maxContracts = 3;     // so viele Aufträge darf man gleichzeitig haben
    public int fuel = 20;            // Spritkosten je gefahrenes Feld
    public int ferryFee = 300;       // Gebühr für Fähre / Tunnel (einmal je Fahrt)
    public boolean events = true;    // Ereignisfelder im Spiel
    public boolean secret = true;    // Aufträge der anderen geheim
    public int bots = 0;             // Computer-Mitspieler
    public boolean tons = true;      // Ladungsmenge in Tonnen statt Anzahl Ladungen
    public int truckTons = 20;       // Kapazität des Lkw in Tonnen (nur bei tons)
    public int trailerPrice = 2000;    // Preis eines Anhängers (0 = keine Anhänger)
    public int trailerTons = 12;     // zusätzliche Tonnen durch den Anhänger (ohne tons: +1 Ladung)
    public boolean botSmart = false; // Computer „schlau“ (sonst „gemütlich“)

    public JSONObject toJson() throws JSONException {
        JSONObject o = new JSONObject();
        o.put("startCash", startCash);
        o.put("rounds", rounds);
        o.put("target", target);
        o.put("capacity", capacity);
        o.put("maxContracts", maxContracts);
        o.put("fuel", fuel);
        o.put("ferryFee", ferryFee);
        o.put("events", events);
        o.put("secret", secret);
        o.put("bots", bots);
        o.put("tons", tons);
        o.put("truckTons", truckTons);
        o.put("trailerPrice", trailerPrice);
        o.put("trailerTons", trailerTons);
        o.put("botSmart", botSmart);
        return o;
    }

    public static GameConfig fromJson(JSONObject o) {
        GameConfig g = new GameConfig();
        if (o == null) return g;
        g.startCash = o.optInt("startCash", g.startCash);
        g.rounds = o.optInt("rounds", g.rounds);
        g.target = o.optInt("target", g.target);
        g.capacity = o.optInt("capacity", g.capacity);
        g.maxContracts = o.optInt("maxContracts", g.maxContracts);
        g.fuel = o.optInt("fuel", g.fuel);
        g.ferryFee = o.optInt("ferryFee", g.ferryFee);
        g.events = o.optBoolean("events", g.events);
        g.secret = o.optBoolean("secret", g.secret);
        g.bots = o.optInt("bots", g.bots);
        g.tons = o.optBoolean("tons", g.tons);
        g.truckTons = o.optInt("truckTons", g.truckTons);
        g.trailerPrice = o.optInt("trailerPrice", g.trailerPrice);
        g.trailerTons = o.optInt("trailerTons", g.trailerTons);
        g.botSmart = o.optBoolean("botSmart", g.botSmart);
        g.sanitize();
        return g;
    }

    public void sanitize() {
        if (rounds <= 0 && target <= 0) rounds = 20;
        capacity = Math.max(1, Math.min(4, capacity));
        maxContracts = Math.max(tons ? 1 : capacity, Math.min(6, maxContracts));
        truckTons = Math.max(4, Math.min(60, truckTons));
        trailerTons = Math.max(2, Math.min(40, trailerTons));
        trailerPrice = Math.max(0, trailerPrice);
        fuel = Math.max(0, fuel);
        ferryFee = Math.max(0, ferryFee);
        startCash = Math.max(0, startCash);
        bots = Math.max(0, Math.min(5, bots));
    }

    /** Kurzbeschreibung der Ladung, z. B. „20 t“ oder „2 Ladungen“. */
    public String capacityText(boolean trailer) {
        if (tons) return (truckTons + (trailer ? trailerTons : 0)) + " t";
        int n = capacity + (trailer ? 1 : 0);
        return n + (n == 1 ? " Ladung" : " Ladungen");
    }

    public String endText() {
        String r = rounds > 0 ? "nach " + rounds + " Runden" : "";
        String t = target > 0 ? "sobald jemand " + money(target) + " hat (Runde wird zu Ende gespielt)" : "";
        if (!r.isEmpty() && !t.isEmpty()) return r + " oder " + t;
        return r.isEmpty() ? t : r;
    }

    public static String money(int v) {
        String s = String.valueOf(Math.abs(v));
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            if (i > 0 && (s.length() - i) % 3 == 0) b.append('.');
            b.append(s.charAt(i));
        }
        return (v < 0 ? "−" : "") + b + " €";
    }
}
