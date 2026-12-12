package de.bb6.boersenspiel.game;

import org.json.JSONException;
import org.json.JSONObject;

/** Eine Spielkarte. Alle Werte sind unveränderlich, sobald die Karte erzeugt ist. */
public class Card {

    // Normale Karten (vom Spieler ausgespielt)
    public static final String KURS = "KURS";     // feste Firma c +/- a, Gegenbewegung b auf eine frei wählbare andere Firma
    public static final String WAHL = "WAHL";     // Firma frei wählbar, Kurs +/- a
    public static final String DOPPEL = "DOPPEL"; // Firma c verdoppeln, eine frei wählbare andere halbieren
    public static final String HALB = "HALB";     // Firma c halbieren, eine frei wählbare andere verdoppeln
    public static final String TREND = "TREND";   // Firma c +/- a, alle anderen entgegengesetzt um b

    // Risikokarten (werden sofort beim Ziehen ausgespielt)
    public static final String R_ALLE = "R_ALLE";     // alle Kurse +/- a
    public static final String R_EINE = "R_EINE";     // Firma c +/- a
    public static final String R_HALB = "R_HALB";     // Firma c halbiert
    public static final String R_DIV = "R_DIV";       // Sonderdividende: a pro Aktie von c
    public static final String R_KE = "R_KE";         // Kapitalerhöhung: Aktionäre von c zahlen a pro Aktie
    public static final String R_FUSION = "R_FUSION"; // c steigt um a, d fällt um a

    public final int id;
    public final String type;
    public final int c;   // Firma (oder -1)
    public final int d;   // zweite Firma (oder -1)
    public final int a;   // Betrag
    public final int b;   // zweiter Betrag

    public Card(int id, String type, int c, int d, int a, int b) {
        this.id = id;
        this.type = type;
        this.c = c;
        this.d = d;
        this.a = a;
        this.b = b;
    }

    public boolean isRisk() {
        return type.startsWith("R_");
    }

    /** Kurskarte: der Spieler verteilt die Gegenbewegung auf die anderen Firmen. */
    public boolean needsSplit() {
        return false;
    }

    public boolean needsTarget() {
        return WAHL.equals(type) || DOPPEL.equals(type) || HALB.equals(type) || KURS.equals(type);
    }

    public String title(String[] names) {
        switch (type) {
            case KURS: return a >= 0 ? "Kurs steigt" : "Kurs fällt";
            case WAHL: return a >= 0 ? "Freie Wahl: steigt" : "Freie Wahl: fällt";
            case DOPPEL: return "Verdoppeln";
            case HALB: return "Halbieren";
            case TREND: return a >= 0 ? "Trend: steigt" : "Trend: fällt";
            case R_ALLE: return a >= 0 ? "Börsenboom" : "Börsenpanik";
            case R_EINE: return a >= 0 ? "Rekordgewinn" : "Gewinnwarnung";
            case R_HALB: return "Skandal";
            case R_DIV: return "Sonderdividende";
            case R_KE: return "Kapitalerhöhung";
            case R_FUSION: return "Übernahme";
            default: return type;
        }
    }

    public String text(String[] names) {
        switch (type) {
            case KURS: return names[c] + " " + signed(a) + ", eine andere Firma deiner Wahl " + signed(counter());
            case WAHL: return "Eine Firma deiner Wahl " + signed(a);
            case DOPPEL: return names[c] + " verdoppeln, eine andere Firma deiner Wahl halbieren";
            case HALB: return names[c] + " halbieren, eine andere Firma deiner Wahl verdoppeln";
            case TREND: return names[c] + " " + signed(a) + ", alle anderen " + signed(counter());
            case R_ALLE: return "Alle Kurse " + signed(a);
            case R_EINE: return names[c] + " " + signed(a);
            case R_HALB: return "Kurs von " + names[c] + " wird halbiert";
            case R_DIV: return "Aktionäre von " + names[c] + " erhalten " + a + " pro Aktie";
            case R_KE: return "Aktionäre von " + names[c] + " zahlen " + a + " pro Aktie (sonst Aktien zurück an die Bank)";
            case R_FUSION: return names[c] + " " + signed(a) + ", " + names[d] + " " + signed(-a);
            default: return "";
        }
    }

    /** Kartentyp, bei dem die Gegenbewegung eine frei wählbare andere Firma trifft. */
    public boolean needsOtherTarget() {
        return KURS.equals(type) || DOPPEL.equals(type) || HALB.equals(type);
    }

    /** Gegenbewegung einer Kurs- oder Trendkarte (mit Vorzeichen). */
    public int counter() {
        return a >= 0 ? -b : b;
    }

    static String signed(int v) {
        return v >= 0 ? "+" + v : "−" + (-v);
    }

    public JSONObject toJson(String[] names) throws JSONException {
        JSONObject o = new JSONObject();
        o.put("id", id);
        o.put("type", type);
        o.put("c", c);
        o.put("d", d);
        o.put("a", a);
        o.put("b", b);
        o.put("risk", isRisk());
        o.put("target", needsTarget());
        o.put("split", needsSplit());
        o.put("other", needsOtherTarget());
        o.put("title", title(names));
        o.put("text", text(names));
        return o;
    }
}
