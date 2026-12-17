package de.bb6.staedtereise.game;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Die Quizfragen zu den Städten (Datei assets/fragen.txt).
 * Eine Zeile: Stadt|Frage|richtige Antwort|falsch|falsch|falsch
 */
public final class Quiz {

    public static final class Question {
        public final String city, text;
        /** answers[0] ist immer die richtige Antwort. */
        public final String[] answers;

        Question(String city, String text, String[] answers) {
            this.city = city;
            this.text = text;
            this.answers = answers;
        }
    }

    private static volatile Quiz instance;
    private final Map<Integer, List<Question>> byCity = new HashMap<>();

    public static Quiz get() {
        return instance;
    }

    public static synchronized void load(InputStream in) throws IOException {
        if (instance != null) return;
        Quiz q = new Quiz();
        Board b = Board.INSTANCE;
        Map<String, Integer> idx = new HashMap<>();
        for (int c = 0; c < b.cityCount; c++) idx.put(b.name(c), c);
        BufferedReader r = new BufferedReader(new InputStreamReader(in, "UTF-8"));
        String line;
        while ((line = r.readLine()) != null) {
            String[] f = line.split("\\|");
            if (f.length != 6) continue;
            Integer c = idx.get(f[0].trim());
            if (c == null) continue;
            List<Question> l = q.byCity.get(c);
            if (l == null) q.byCity.put(c, l = new ArrayList<>());
            l.add(new Question(f[0].trim(), f[1].trim(), new String[]{f[2].trim(), f[3].trim(), f[4].trim(), f[5].trim()}));
        }
        r.close();
        instance = q;
    }

    public int count(int city) {
        List<Question> l = byCity.get(city);
        return l == null ? 0 : l.size();
    }

    public Question question(int city, int k) {
        return byCity.get(city).get(k);
    }

    public int total() {
        int n = 0;
        for (List<Question> l : byCity.values()) n += l.size();
        return n;
    }
}
