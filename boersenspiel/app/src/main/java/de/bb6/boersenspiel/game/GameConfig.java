package de.bb6.boersenspiel.game;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** Einstellungen aus der Vorauswahl. */
public class GameConfig {
    public int startCash = 1000;
    public int startPrice = 100;
    public int handSize = 5;
    public int cardLimit = 30;       // Spiel endet nach so vielen ausgespielten Karten
    public int bankShares = 0;       // Aktien pro Firma in der Bank (0 = unbegrenzt)
    public boolean useKurs = true;
    public boolean useWahl = true;
    public boolean useDoppel = true;
    public boolean useTrend = true;
    public boolean useRisiko = true;
    public int riskLevel = 1;        // (alt, nicht mehr benutzt)
    public int riskPct = 25;         // Anteil Risikokarten an den ausgespielten Karten in %
    public boolean forcedSale = false; // Notverkauf: Spieler wählt, welche Aktien er verkauft
    public int maxBuy = 0;           // höchstens so viele Aktien pro Handelszug (0 = unbegrenzt)
    public int secrecy = 0;          // 0 = offen, 1 = geheim, 2 = teilweise geheim (Zwischenstand bei 25/50/75 %)
    public static final String[] DEFAULT_NAMES = {"Bayer", "BP", "Salamander", "Commerzbank"};
    static final String[] OLD_DEFAULT_NAMES = {"Sohlen AG", "Nordöl", "Chemie Union", "Hansa Bank"};
    public String[] names = DEFAULT_NAMES.clone();

    public JSONObject toJson() throws JSONException {
        JSONObject o = new JSONObject();
        o.put("startCash", startCash);
        o.put("startPrice", startPrice);
        o.put("handSize", handSize);
        o.put("cardLimit", cardLimit);
        o.put("bankStock", bankShares);
        o.put("useKurs", useKurs);
        o.put("useWahl", useWahl);
        o.put("useDoppel", useDoppel);
        o.put("useTrend", useTrend);
        o.put("useRisiko", useRisiko);
        o.put("riskLevel", riskLevel);
        o.put("riskPct", riskPct);
        o.put("secrecy", secrecy);
        o.put("forcedSale", forcedSale);
        o.put("maxBuy", maxBuy);
        JSONArray n = new JSONArray();
        for (String s : names) n.put(s);
        o.put("names", n);
        return o;
    }

    public static GameConfig fromJson(JSONObject o) {
        GameConfig g = new GameConfig();
        g.startCash = o.optInt("startCash", g.startCash);
        g.startPrice = o.optInt("startPrice", g.startPrice);
        g.handSize = o.optInt("handSize", g.handSize);
        g.cardLimit = o.optInt("cardLimit", g.cardLimit);
        g.bankShares = o.optInt("bankStock", g.bankShares); // alter Schlüssel "bankShares" (fest 60) wird bewusst ignoriert
        g.useKurs = o.optBoolean("useKurs", g.useKurs);
        g.useWahl = o.optBoolean("useWahl", g.useWahl);
        g.useDoppel = o.optBoolean("useDoppel", g.useDoppel);
        g.useTrend = o.optBoolean("useTrend", g.useTrend);
        g.useRisiko = o.optBoolean("useRisiko", g.useRisiko);
        g.riskLevel = o.optInt("riskLevel", g.riskLevel);
        g.riskPct = o.optInt("riskPct", g.riskPct);
        g.secrecy = o.optInt("secrecy", g.secrecy);
        g.forcedSale = o.optBoolean("forcedSale", g.forcedSale);
        g.maxBuy = o.optInt("maxBuy", g.maxBuy);
        JSONArray n = o.optJSONArray("names");
        if (n != null && n.length() == 4) {
            for (int i = 0; i < 4; i++) g.names[i] = n.optString(i, g.names[i]);
            // Alte Standardnamen (vor Version 6.2) durch die neuen ersetzen, eigene Namen bleiben
            for (int i = 0; i < 4; i++) if (OLD_DEFAULT_NAMES[i].equals(g.names[i])) g.names[i] = DEFAULT_NAMES[i];
        }
        return g;
    }

    /** Stellt sicher, dass mindestens eine normale Kartenart gewählt ist. */
    public static String secrecyText(int s) {
        return s == 1 ? "geheim" : s == 2 ? "teilweise geheim (Zwischenstand bei 25 / 50 / 75 %)" : "offen";
    }

    public void sanitize() {
        if (!useKurs && !useWahl && !useDoppel && !useTrend) useKurs = true;
        if (handSize < 1) handSize = 1;
        if (riskPct < 1 || riskPct > 90) riskPct = 25;
        if (cardLimit < 1) cardLimit = 1;
        if (bankShares < 0) bankShares = 0;
        if (maxBuy < 0) maxBuy = 0;
        for (int i = 0; i < 4; i++) {
            if (names[i] == null || names[i].trim().isEmpty()) names[i] = "Firma " + (i + 1);
            names[i] = names[i].trim();
        }
    }
}
