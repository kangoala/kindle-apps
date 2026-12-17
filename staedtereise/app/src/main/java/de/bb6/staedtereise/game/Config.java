package de.bb6.staedtereise.game;

import org.json.JSONException;
import org.json.JSONObject;

/** Einstellungen aus der Vorauswahl. */
public class Config {
    /** Anzahl Zielstädte je Spieler. */
    public int targets = 5;
    /** Flughäfen: statt zu würfeln von Flughafen zu Flughafen fliegen. */
    public boolean flights = true;
    /** Bei einer 6 darf man noch einmal würfeln. */
    public boolean sixAgain = false;
    /** Zielkarten der anderen sind verdeckt. */
    public boolean secret = true;
    /** Spiel endet, sobald der Erste zu Hause ist (sonst wird um alle Plätze weitergespielt). */
    public boolean endAtFirst = false;
    /** Quizfrage beim Erreichen einer Zielstadt; falsch = eine Runde aussetzen. */
    public boolean quiz = true;

    public static final int[] TARGET_CHOICES = {3, 4, 5, 6, 7, 8};

    public JSONObject toJson() throws JSONException {
        JSONObject o = new JSONObject();
        o.put("targets", targets);
        o.put("flights", flights);
        o.put("six", sixAgain);
        o.put("secret", secret);
        o.put("endFirst", endAtFirst);
        o.put("quiz", quiz);
        return o;
    }

    public static Config fromJson(JSONObject o) {
        Config c = new Config();
        if (o == null) return c;
        c.targets = Math.max(2, Math.min(10, o.optInt("targets", c.targets)));
        c.flights = o.optBoolean("flights", c.flights);
        c.sixAgain = o.optBoolean("six", c.sixAgain);
        c.secret = o.optBoolean("secret", c.secret);
        c.endAtFirst = o.optBoolean("endFirst", c.endAtFirst);
        c.quiz = o.optBoolean("quiz", c.quiz);
        return c;
    }

    public String summary() {
        return targets + " Zielstädte je Spieler\n"
                + "Flughäfen: " + (flights ? "ja" : "nein") + " · Bei 6 nochmal: " + (sixAgain ? "ja" : "nein") + "\n"
                + "Zielkarten der anderen: " + (secret ? "verdeckt" : "offen") + "\n"
                + "Quizfragen an Zielstädten: " + (quiz ? "ja (falsch = 1 Runde aussetzen)" : "nein") + "\n"
                + "Spielende: " + (endAtFirst ? "sobald der Erste zu Hause ist" : "alle Plätze werden ausgespielt");
    }
}
