package de.bb6.grips.game;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.util.ArrayList;
import java.util.List;

/** Die Fragensammlung (aus assets/fragen.txt). Kennt kein Android. */
public class Questions {

    public static final int CATS = 6;

    /** Eine Frage: Text, richtige Antwort, drei falsche Antworten. */
    public static class Q {
        public final String text;
        public final String right;
        public final String[] wrong;

        Q(String text, String right, String[] wrong) {
            this.text = text;
            this.right = right;
            this.wrong = wrong;
        }

        public String key(int cat) {
            return cat + ":" + text;
        }
    }

    @SuppressWarnings("unchecked")
    public final List<Q>[] byCat = new List[CATS];

    public Questions() {
        for (int i = 0; i < CATS; i++) byCat[i] = new ArrayList<>();
    }

    public static Questions load(InputStream in) throws IOException {
        Questions q = new Questions();
        BufferedReader r = new BufferedReader(new InputStreamReader(in, "UTF-8"));
        int cat = -1;
        String line;
        while ((line = r.readLine()) != null) {
            line = line.trim();
            if (line.isEmpty() || line.startsWith("#")) continue;
            if (line.startsWith("@")) {
                cat = Integer.parseInt(line.substring(1).trim());
                continue;
            }
            if (cat < 0 || cat >= CATS) continue;
            String[] f = line.split("\\|");
            if (f.length != 5) continue;
            q.byCat[cat].add(new Q(f[0].trim(), f[1].trim(), new String[]{f[2].trim(), f[3].trim(), f[4].trim()}));
        }
        r.close();
        return q;
    }

    public int total() {
        int n = 0;
        for (List<Q> l : byCat) n += l.size();
        return n;
    }
}
