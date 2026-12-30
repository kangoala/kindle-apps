package de.bb6.kegeln.game;

/** Alle Spielvarianten mit Einstellungen und Regeltext. */
public enum Variant {
    VOLLE("In die Vollen", "Holz zählen", "Immer auf alle neun, alles zählt",
            "Jeder Wurf geht auf alle neun Kegel. Jeder gefallene Kegel (ein „Holz“) zählt einen Punkt. Das meiste Holz gewinnt.",
            1, false, opt("Durchgänge", 2, 1, 3, 5, 10, 20), opt("Würfe je Durchgang", 1, 1, 2, 3, 5, 10)),
    ABRAEUMEN("Abräumen", "Holz zählen", "Auf die Kegel, die noch stehen",
            "Der erste Wurf geht auf alle neun, danach nur noch auf die Kegel, die stehen geblieben sind. Sind alle weg, wird neu aufgestellt. "
                    + "Jeder Durchgang beginnt mit einem vollen Bild. Das meiste Holz gewinnt.",
            1, false, opt("Durchgänge", 2, 1, 3, 5, 10), opt("Würfe je Durchgang", 1, 2, 3, 5, 10, 15)),
    WETTKAMPF("Volle und Abräumen", "Holz zählen", "Wie im Sportkegeln",
            "Auf jeder Bahn geht die erste Hälfte der Würfe in die Vollen, die zweite Hälfte ist Abräumen. "
                    + "4 Bahnen mit je 30 Wurf sind die 120 Wurf aus dem Sportkegeln. Das meiste Holz gewinnt.",
            1, false, opt("Bahnen", 0, 1, 2, 4), opt("Würfe je Bahn", 0, 10, 20, 30)),
    TREPPE("Hennefer Treppe", "Holz zählen", "Weiterwerfen, bis nichts mehr fällt",
            "Der erste Wurf geht in die Vollen, danach auf die Kegel, die noch stehen. Du wirfst weiter, solange jedes Mal mindestens ein Kegel fällt. "
                    + "Sind alle weg, wird neu aufgestellt. Fällt nichts, ist der Durchgang vorbei. Punkte: gefallenes Holz mal Anzahl der Treffer.",
            1, false, opt("Durchgänge", 1, 1, 3, 5)),
    BERGTAL("Berg- und Talfahrt", "Holz zählen", "Abwechselnd viel und wenig werfen",
            "Ein Wurf je Runde in die Vollen. In den ungeraden Runden (Berg) wird das Holz dazugezählt, in den geraden Runden (Tal) abgezogen. "
                    + "Wer im Tal nichts trifft oder einen Pudel wirft, bekommt 9 abgezogen. Die höchste Summe gewinnt.",
            1, false, opt("Runden", 0, 8, 10, 12)),

    HAUSNR_GROSS("Große Hausnummer", "Zahlen und Taktik", "Drei Würfe, höchste Zahl gewinnt",
            "Drei Würfe in die Vollen. Nach jedem Wurf entscheidest du sofort, ob die Zahl an die Hunderter-, Zehner- oder Einerstelle kommt. "
                    + "Die größte Hausnummer gewinnt. Bei mehreren Durchgängen werden die Hausnummern zusammengezählt.",
            1, false, opt("Durchgänge", 1, 1, 3, 5)),
    HAUSNR_KLEIN("Kleine Hausnummer", "Zahlen und Taktik", "Drei Würfe, niedrigste Zahl gewinnt",
            "Wie die große Hausnummer, aber die kleinste Zahl gewinnt. Kein Holz oder ein Pudel zählt als 9.",
            1, false, opt("Durchgänge", 1, 1, 3, 5)),
    SIEBENER("Siebener-Reihe", "Zahlen und Taktik", "Zwei Würfe malnehmen, nah an die Zielzahl",
            "Es gibt sechs Zielzahlen: 14, 21, 28, 35, 42 und 49. In jeder Runde wirfst du zweimal in die Vollen und nimmst die Ergebnisse mal. "
                    + "Dann wählst du eine freie Zielzahl. Der Abstand dazu gibt Minuspunkte. Die wenigsten Minuspunkte gewinnen.",
            1, false),
    POKER("Kegel-Poker", "Zahlen und Taktik", "Fünf Würfe, bestes Blatt gewinnt",
            "Fünf Würfe in die Vollen ergeben ein Blatt. Zwilling 1 Punkt, zwei Zwillinge 2, Drilling 3, Straße (fünf Zahlen in Folge) 4, "
                    + "volles Haus 5, Vierling 6, Fünfling 7. Bei gleichen Punkten entscheidet das gesamte Holz.",
            1, false, opt("Durchgänge", 0, 1, 3, 5)),
    BINGO("Kegel-Bingo", "Zahlen und Taktik", "Reihen auf der eigenen Karte füllen",
            "Jede Seite hat eine Karte mit den Zahlen 1 bis 9 in zufälliger Anordnung. Geworfene Zahlen werden angekreuzt. "
                    + "Ein Kranz ist ein Joker für eine beliebige Zahl. Eine Reihe zählt waagerecht, senkrecht oder schräg.",
            1, true, optNamed("Zum Sieg nötig", 0, new int[]{1, 2, 8}, "1 Reihe", "2 Reihen", "ganze Karte")),

    AERGERN("Ärger-Kegeln", "Wettlauf und Jagd", "Wer eingeholt wird, fängt bei 0 an",
            "Reihum ein Wurf in die Vollen, das Holz wird zusammengezählt. Triffst du genau den Punktestand eines anderen, fällt er auf 0 zurück. "
                    + "Wer das Ziel zuerst erreicht oder überschreitet, gewinnt.",
            1, true, opt("Ziel", 0, 30, 41, 51)),
    PARTIE51("51er-Partie", "Wettlauf und Jagd", "Genau 51 Punkte treffen",
            "Reihum ein Wurf in die Vollen. 1 bis 5 Holz zählen einfach, 6 zählt 7, 7 zählt 9, 8 zählt 12, alle neun zählen 16, ein Kranz 21. "
                    + "Wer genau 51 hat, gewinnt. Wer darüber ist, zieht seine Würfe wieder ab, bis er darunter ist oder genau trifft.",
            1, true),
    AB15("15 ab", "Wettlauf und Jagd", "Mit mehr als 4 Holz Punkte loswerden",
            "Jede Seite beginnt mit 15 Punkten (oder 30). Eine 4 ändert nichts. Jedes Holz über 4 zieht einen Punkt ab, jedes Holz unter 4 gibt einen dazu. "
                    + "Wer zuerst bei 0 ist, gewinnt.",
            1, true, opt("Startpunkte", 0, 15, 30)),
    FUCHSJAGD("Fuchsjagd", "Wettlauf und Jagd", "Einer flieht, alle anderen jagen",
            "Jede Seite ist einmal der Fuchs. Der Fuchs wirft zuerst allein seinen Vorsprung heraus. Danach werfen abwechselnd ein Jäger und der Fuchs. "
                    + "Das Holz aller Jäger zählt zusammen. Holen sie den Fuchs ein, bekommt jeder Jäger 1 Punkt. Erreicht der Fuchs vorher das Ziel, "
                    + "bekommt er so viele Punkte, wie es Jäger gibt. Bei Gleichstand entscheidet das Holz, das man als Fuchs geworfen hat.",
            2, true, opt("Ziel des Fuchses", 0, 50, 100), opt("Vorsprung (Würfe)", 1, 2, 3)),
    IMMERMEHR("Immer mehr, immer weniger", "Wettlauf und Jagd", "Den Vorgänger über- oder unterbieten",
            "Reihum ein Wurf in die Vollen. Nur wer mehr Holz wirft als sein Vorgänger, bekommt sein Holz als Punkte. "
                    + "Bei „immer weniger“ muss man darunter bleiben, und kein Holz oder ein Pudel gilt dort als 9. Für den allerersten Wurf gilt die Vorgabe 4.",
            2, true, optNamed("Regel", 0, new int[]{0, 1}, "Immer mehr", "Immer weniger"), opt("Runden", 1, 5, 7, 10)),

    TANNENBAUM("Tannenbaum", "Bilder und Striche", "Alle Zahlen am Baum wegkegeln",
            "Jede Seite hat einen Baum voller Zahlen. Eine geworfene Zahl wird am eigenen Baum gestrichen. Alle neun oder ein Kranz sind Joker: "
                    + "Du darfst eine beliebige Zahl streichen. Wer seinen Baum zuerst leer hat, gewinnt.",
            1, true, optNamed("Baum", 0, new int[]{15, 21}, "klein (15)", "groß (21)"),
            optNamed("Zahl ist schon weg", 0, new int[]{0, 1}, "verfällt", "Gegner streicht")),
    SARG("Sargkegeln (Totenkiste)", "Bilder und Striche", "Wer zu viele Striche hat, ist raus",
            "„Abräumen“: Der Erste wirft auf alle neun, die Nächsten auf das, was noch steht. Wer nichts trifft, bekommt einen Strich am Sarg. "
                    + "Sind alle Kegel weg, wird neu aufgestellt. „Überbieten“: Immer in die Vollen. Wer weniger Holz hat als sein Vorgänger oder gar keins, "
                    + "bekommt einen Strich. Ist der Sarg fertig gezeichnet, scheidet man aus. Der Letzte gewinnt.",
            2, true, opt("Striche bis zum Aus", 1, 4, 6, 8), optNamed("Regel", 0, new int[]{0, 1}, "Abräumen", "Überbieten")),
    SECHSTAGE("Sechstagerennen", "Holz zählen", "Sechs Tage, jeder Tag zählt extra",
            "Sechs Tage mit je zwei Würfen in die Vollen. „Tagessieger“: Wer an einem Tag das meiste Holz hat, bekommt 2 Punkte extra, sobald alle geworfen haben. "
                    + "„Steigend“: Das Holz wird mit der Nummer des Tages malgenommen, der sechste Tag zählt also sechsfach.",
            1, false, optNamed("Wertung", 0, new int[]{0, 1}, "Tagessieger +2", "Steigend")),

    FREI("Eigenes Spiel", "Freier Zettel", "Beliebige Punkte je Runde notieren",
            "Für alle Spiele, die hier fehlen: Ihr rechnet selbst und tragt in jeder Runde die Punkte ein, auch Minuspunkte. Die App zählt zusammen.",
            1, false, opt("Runden", 1, 5, 10, 20), optNamed("Es gewinnt", 0, new int[]{0, 1}, "die höchste Summe", "die niedrigste"));

    public static class Opt {
        public final String label;
        public final int[] values;
        public final String[] names;
        public final int def;

        Opt(String label, int def, int[] values, String[] names) {
            this.label = label;
            this.def = def;
            this.values = values;
            this.names = names;
        }

        public String name(int value) {
            for (int i = 0; i < values.length; i++) if (values[i] == value) return names[i];
            return "" + value;
        }
    }

    public final String title, category, hint, rules;
    public final int minSides;
    /** true: Es wird streng reihum geworfen. false: Jeder kann seine Würfe unabhängig eintragen. */
    public final boolean ordered;
    public final Opt[] opts;

    Variant(String title, String category, String hint, String rules, int minSides, boolean ordered, Opt... opts) {
        this.title = title;
        this.category = category;
        this.hint = hint;
        this.rules = rules;
        this.minSides = minSides;
        this.ordered = ordered;
        this.opts = opts;
    }

    private static Opt opt(String label, int def, int... values) {
        String[] n = new String[values.length];
        for (int i = 0; i < n.length; i++) n[i] = "" + values[i];
        return new Opt(label, def, values, n);
    }

    private static Opt optNamed(String label, int def, int[] values, String... names) {
        return new Opt(label, def, values, names);
    }

    public int[] defaults() {
        int[] o = new int[opts.length];
        for (int i = 0; i < o.length; i++) o[i] = opts[i].values[opts[i].def];
        return o;
    }

    public String describe(int[] o) {
        StringBuilder s = new StringBuilder();
        for (int i = 0; i < opts.length; i++) {
            if (i > 0) s.append(" · ");
            s.append(opts[i].label).append(": ").append(opts[i].name(o[i]));
        }
        return s.toString();
    }
}
