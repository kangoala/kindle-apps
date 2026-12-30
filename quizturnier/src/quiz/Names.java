package quiz;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Namenslisten, aus denen die Spieler ihren Namen wählen, samt Farben für ein einfaches Wappen. */
final class Names {
    static final String OWN = "Eigene Liste";
    private static final String[] COLORS = {"#c0392b", "#2471a3", "#1e8449", "#b9770e", "#7d3c98", "#117a65", "#a04000", "#34495e"};

    record Entry(String list, String name, String tag, String c1, String c2) {
    }

    /** Aufbau je Zeile: Name | Kürzel | Farbe 1 | Farbe 2 (alles nach dem Namen darf fehlen); „Liste: X“ beginnt eine Liste. */
    static List<Entry> parse(String text, String list) {
        Map<String, Entry> out = new LinkedHashMap<>();
        for (String line : text.replace("\uFEFF", "").split("\\R")) {
            line = line.replaceAll("[\\p{Cntrl}\\p{Cf}]", " ").strip();
            if (line.startsWith("Liste:")) {
                list = line.substring(6).strip();
                continue;
            }
            if (line.isEmpty() || line.startsWith("#") || out.size() >= 300) continue;
            String[] f = line.split("\\s*\\|\\s*");
            if (f.length == 0) continue;
            String name = f[0].replaceAll("\\s+", " ").strip();
            if (name.codePointCount(0, name.length()) > 30) name = name.substring(0, name.offsetByCodePoints(0, 30)).strip();
            if (name.isEmpty()) continue;
            String letters = name.replaceAll("[^\\p{L}\\p{N}]", "").toUpperCase(Locale.GERMAN);
            String tag = f.length > 1 && !f[1].isEmpty() ? f[1] : letters;
            if (tag.length() > 3) tag = tag.substring(0, 3);
            String c1 = color(f, 2, COLORS[Math.floorMod(name.hashCode(), COLORS.length)]);
            out.putIfAbsent(name.toLowerCase(Locale.GERMAN), new Entry(list, name, tag, c1, color(f, 3, "#ffffff")));
        }
        return new ArrayList<>(out.values());
    }

    private static String color(String[] f, int i, String other) {
        return f.length > i && f[i].matches("#[0-9a-fA-F]{6}") ? f[i] : other;
    }

    /** Vergleichsform für Dateinamen von Wappen: „1. FC Köln“ und „1-fc-koeln.png“ passen zusammen. */
    static String plain(String s) {
        s = Normalizer.normalize(s, Normalizer.Form.NFC).toLowerCase(Locale.GERMAN)
                .replace("ä", "ae").replace("ö", "oe").replace("ü", "ue").replace("ß", "ss");
        return s.replaceAll("[^a-z0-9]", "");
    }

    private Names() {
    }
}
