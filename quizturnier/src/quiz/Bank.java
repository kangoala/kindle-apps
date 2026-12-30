package quiz;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/** Die Fragensammlung: liest und schreibt das einfache Textformat. */
final class Bank {
    static final int MAX = 5000;

    static final class Question {
        final String topic, text, right;
        final List<String> wrong;
        int used, asked, correct;

        Question(String topic, String text, String right, List<String> wrong) {
            this.topic = topic;
            this.text = text;
            this.right = right;
            this.wrong = wrong;
        }

        String key() {
            return topic + "\n" + text;
        }

        /** Kennungen aller Bilder in Frage und Antworten. */
        List<String> images() {
            List<String> l = new ArrayList<>();
            var m = IMAGE.matcher(text + right + String.join("", wrong));
            while (m.find()) l.add(m.group(1));
            return l;
        }
    }

    final List<Question> all = new ArrayList<>();
    final List<String> errors = new ArrayList<>();

    /** Ein Bild steht als [bild:Kennung] im Text; vor dem Hochladen steht dort der Dateiname. */
    static final Pattern IMAGE = Pattern.compile("\\[bild:\\s*([^\\]|]*?)\\s*\\]", Pattern.CASE_INSENSITIVE);
    static final Pattern IMAGE_ID = Pattern.compile("[0-9a-f]{16}");
    private static final Pattern NUMBER = Pattern.compile("^(?:Frage\\s*)?\\d{1,3}\\s*[.):]\\s+", Pattern.CASE_INSENSITIVE);
    private static final Pattern LETTER = Pattern.compile("^[a-dA-D]\\s*[.)]\\s*");
    private static final Pattern TOPIC = Pattern.compile("^Thema\\s*:\\s*(.+)$", Pattern.CASE_INSENSITIVE);

    /**
     * Zeilenform:  Frage | richtig | falsch | falsch | falsch   (auch Tabulator aus Excel oder Semikolon)
     * mit 6 Spalten: Thema | Frage | richtig | falsch | falsch | falsch
     * Blockform:   Fragezeile, darunter vier Antwortzeilen, die richtige mit * markiert.
     */
    static Bank parse(String input) {
        Bank b = new Bank();
        String topic = "Allgemein";
        List<String> block = new ArrayList<>();
        int blockLine = 0;
        String[] lines = input.replace("\uFEFF", "").replace("\r\n", "\n").replace('\r', '\n').split("\n", -1);
        Set<String> seen = new HashSet<>();
        for (int i = 0; i < lines.length; i++) {
            String line = lines[i].strip();
            var m = TOPIC.matcher(line);
            String sep = separator(lines[i]);
            boolean isTopic = sep == null && m.matches();
            if (line.isEmpty() || isTopic || sep != null || line.startsWith("#")) {
                if (!block.isEmpty()) b.incomplete(block, blockLine);
                block.clear();
                if (isTopic) topic = clean(m.group(1), 60);
                if (sep != null) b.row(lines[i], sep, topic, i + 1, seen);
                continue;
            }
            if (block.isEmpty()) blockLine = i + 1;
            block.add(line);
            if (block.size() == 5) {
                b.block(block, topic, blockLine, seen);
                block.clear();
            }
        }
        if (!block.isEmpty()) b.incomplete(block, blockLine);
        return b;
    }

    private static String separator(String line) {
        if (line.indexOf('|') >= 0) return "|";
        if (line.strip().indexOf('\t') >= 0) return "\t";
        if (line.chars().filter(c -> c == ';').count() >= 4) return ";";
        return null;
    }

    private void row(String line, String sep, String topic, int nr, Set<String> seen) {
        List<String> f = split(line, sep.charAt(0));
        while (f.size() > 5 && f.get(f.size() - 1).isEmpty()) f.remove(f.size() - 1);
        if (f.stream().allMatch(String::isEmpty)) return;
        String h = String.join(" ", f).toLowerCase(Locale.GERMAN);
        if (f.size() > 1 && (f.get(0).equalsIgnoreCase("Frage") || f.get(0).equalsIgnoreCase("Thema"))
                && h.contains("richtig")) return; // Kopfzeile einer Tabelle
        if (f.size() == 6) {
            if (!f.get(0).isEmpty()) topic = clean(f.get(0), 60);
            f = f.subList(1, 6);
        }
        if (f.size() != 5) {
            errors.add("Zeile " + nr + ": Es müssen eine Frage und genau 4 Antworten sein („" + shorten(line) + "“).");
            return;
        }
        add(topic, f.get(0), f.get(1), f.subList(2, 5), nr, seen);
    }

    /** Trennt eine Zeile; Anführungszeichen wie in CSV-Dateien werden beachtet. */
    private static List<String> split(String line, char sep) {
        List<String> out = new ArrayList<>();
        StringBuilder cur = new StringBuilder();
        boolean quoted = false, start = true;
        for (int i = 0; i < line.length(); i++) {
            char c = line.charAt(i);
            if (quoted) {
                if (c == '"' && i + 1 < line.length() && line.charAt(i + 1) == '"') {
                    cur.append('"');
                    i++;
                } else if (c == '"') quoted = false;
                else cur.append(c);
            } else if (c == '"' && start && sep != '|' && line.indexOf('"', i + 1) > 0) {
                quoted = true;
                start = false;
            } else if (c == sep) {
                out.add(cur.toString().strip());
                cur.setLength(0);
                start = true;
            } else {
                cur.append(c);
                if (c != ' ') start = false;
            }
        }
        out.add(cur.toString().strip());
        return out;
    }

    private void incomplete(List<String> block, int nr) {
        errors.add("Zeile " + nr + ": Unter der Frage fehlen Antworten, es müssen 4 sein („" + shorten(block.get(0)) + "“).");
    }

    private void block(List<String> l, String topic, int nr, Set<String> seen) {
        String right = null;
        List<String> wrong = new ArrayList<>();
        int marked = 0;
        for (String a : l.subList(1, 5)) {
            boolean star = a.startsWith("*") || a.endsWith("*");
            String t = a.replaceAll("^\\*+\\s*|\\s*\\*+$", "");
            t = LETTER.matcher(t).replaceFirst("");
            if (t.startsWith("*")) {
                star = true;
                t = t.substring(1).strip();
            }
            if (star) {
                marked++;
                right = t;
            } else wrong.add(t);
        }
        if (marked != 1) {
            errors.add("Zeile " + nr + ": Genau eine Antwort muss mit * als richtig markiert sein („" + shorten(l.get(0)) + "“).");
            return;
        }
        add(topic, NUMBER.matcher(l.get(0)).replaceFirst(""), right, wrong, nr, seen);
    }

    private void add(String topic, String text, String right, List<String> wrong, int nr, Set<String> seen) {
        text = clean(text, 400);
        right = clean(right, 200);
        List<String> w = new ArrayList<>();
        for (String s : wrong) w.add(clean(s, 200));
        var im = IMAGE.matcher(text + right + String.join("", w));
        while (im.find()) {
            if (IMAGE_ID.matcher(im.group(1)).matches()) continue;
            errors.add("Zeile " + nr + ": Das Bild „" + shorten(im.group(1)) + "“ fehlt noch.");
            return;
        }
        Set<String> four = new HashSet<>(w);
        four.add(right);
        if (text.isEmpty() || four.contains("")) {
            errors.add("Zeile " + nr + ": Frage oder Antwort ist leer („" + shorten(text) + "“).");
        } else if (four.size() < 4) {
            errors.add("Zeile " + nr + ": Zwei Antworten sind gleich („" + shorten(text) + "“).");
        } else if (all.size() >= MAX) {
            if (errors.isEmpty() || !errors.get(errors.size() - 1).startsWith("Mehr als")) errors.add("Mehr als " + MAX + " Fragen passen nicht.");
        } else if (seen.add(topic + "\n" + text)) {
            all.add(new Question(topic, text, right, w));
        }
    }

    private static String clean(String s, int max) {
        s = s.replaceAll("[\\p{Cntrl}|]+", " ").replaceAll("\\s+", " ").strip();
        // Höchstens ein Bild je Feld, immer am Ende
        var m = IMAGE.matcher(s);
        String image = m.find() ? " [bild:" + m.group(1) + "]" : "";
        if (!image.isEmpty()) s = m.replaceAll(" ").replaceAll("\\s+", " ").strip();
        return ((s.length() > max ? s.substring(0, max) : s) + image).strip();
    }

    private static String shorten(String s) {
        s = s.strip().replace('\t', ' ');
        return s.length() > 50 ? s.substring(0, 50) + "…" : s;
    }

    Map<String, List<Question>> topics() {
        Map<String, List<Question>> t = new LinkedHashMap<>();
        for (Question q : all) t.computeIfAbsent(q.topic, k -> new ArrayList<>()).add(q);
        return t;
    }

    String text() {
        StringBuilder sb = new StringBuilder();
        topics().forEach((t, qs) -> {
            if (sb.length() > 0) sb.append('\n');
            sb.append("Thema: ").append(t).append('\n');
            for (Question q : qs) {
                sb.append(q.text).append(" | ").append(q.right);
                for (String w : q.wrong) sb.append(" | ").append(w);
                sb.append('\n');
            }
        });
        return sb.toString();
    }
}
