package de.bb6.minigolf;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.graphics.Color;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

import de.bb6.minigolf.game.Round;
import de.bb6.minigolf.net.Connection;
import de.bb6.minigolf.net.NsdHelper;
import de.bb6.minigolf.net.Session;
import de.bb6.minigolf.ui.ScoreTable;
import de.bb6.minigolf.ui.Ui;

public class MainActivity extends Activity implements Session.Listener {
    /** Laufende Runde an diesem Tablet (nur ohne WLAN). */
    private static Round local;
    /** Laufende WLAN-Runde (null = nur dieses Tablet). */
    private static Session session;

    private static final int MAX_HISTORY = 200;

    private final Handler main = new Handler(Looper.getMainLooper());
    private final Session.Poster poster = main::post;
    private SharedPreferences prefs;
    private NsdHelper nsd;
    private String device;
    private boolean demo, resumed;

    private FrameLayout root;
    private ScrollView scroll;
    private String screen = "", rulesFrom = "start";
    private int hole;
    private long seenId;
    private boolean seenDone;
    private Round old; // Runde aus dem Archiv, die gerade angesehen wird

    private final Runnable reconnect = new Runnable() {
        @Override
        public void run() {
            if (session == null || session.isHost || !resumed) return;
            Round r = session.view();
            if (r == null || !r.done) session.connect();
            main.postDelayed(this, 5000);
        }
    };

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        prefs = getSharedPreferences("minigolf", MODE_PRIVATE);
        device = prefs.getString("device", null);
        if (device == null) {
            device = UUID.randomUUID().toString();
            prefs.edit().putString("device", device).apply();
        }
        Ui.theme(prefs.getBoolean("dark", false));
        nsd = new NsdHelper(this);
        root = new FrameLayout(this);
        root.setBackgroundColor(Ui.BG);
        setContentView(root);
        String d = getIntent() == null ? null : getIntent().getStringExtra("demo");
        if (session != null) {
            session.setListener(this);
            onChanged();
            if (screen.isEmpty()) showWaiting();
        } else if (d != null) {
            startDemo(d);
        } else if (local != null) {
            openRound(local);
        } else {
            showStart();
        }
    }

    /** Nur für automatische Tests: öffnet eine vorbereitete Runde, ohne etwas zu speichern. */
    private void startDemo(String mode) {
        demo = true;
        Round r = new Round(1798545600000L, "Minigolf am See", 18, 7);
        String[] n = "acht".equals(mode) ? new String[]{"Anna", "Ben", "Clara", "David", "Emma", "Felix", "Greta", "Hannes"}
                : new String[]{"Anna", "Ben", "Clara", "David"};
        for (String s : n) r.add(s, device);
        int until = "ende".equals(mode) ? 18 : 7;
        int[] sample = {2, 3, 1, 4, 2, 7, 3, 2, 5, 2, 3};
        for (int i = 0; i < n.length; i++) for (int h = 0; h < until; h++) r.players.get(i).s[h] = sample[(h * 3 + i * 5 + h * i) % sample.length];
        r.players.get(0).s[Math.min(until, 17)] = 2;
        if ("wlan".equals(mode)) {
            host(r);
            return;
        }
        r.done = "ende".equals(mode);
        local = r;
        openRound(r);
    }

    @Override
    protected void onResume() {
        super.onResume();
        resumed = true;
        main.removeCallbacks(reconnect);
        main.post(reconnect);
    }

    @Override
    protected void onPause() {
        super.onPause();
        resumed = false;
        main.removeCallbacks(reconnect);
        save();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        nsd.stopDiscovery();
        if (isFinishing()) closeSession();
        else if (session != null) session.setListener(null);
    }

    @Override
    public void onConfigurationChanged(Configuration c) {
        super.onConfigurationChanged(c);
        // Seiten mit Eingabefeldern bleiben stehen, damit nichts Getipptes verloren geht
        if ("score".equals(screen)) showScore();
        else if ("table".equals(screen)) showTable();
        else if ("result".equals(screen)) showResult();
    }

    @Override
    public void onBackPressed() {
        switch (screen) {
            case "start":
                super.onBackPressed();
                break;
            case "rules":
                closeRules();
                break;
            case "table":
                if (old != null || shown().done) showResult();
                else showScore();
                break;
            case "result":
                if (old != null) showHistory();
                else leave();
                break;
            case "score":
            case "waiting":
                leave();
                break;
            default:
                nsd.stopDiscovery();
                showStart();
        }
    }

    // ================================================================== Runde und Speichern

    private Round round() {
        return session != null ? session.view() : local;
    }

    /** Die gerade angezeigte Runde: laufend oder aus dem Archiv. */
    private Round shown() {
        return old != null ? old : round();
    }

    private void openRound(Round r) {
        old = null;
        seenId = r.id;
        seenDone = r.done;
        int open = r.firstOpen();
        hole = open < 0 ? r.holes - 1 : open;
        if (r.done) showResult();
        else showScore();
    }

    private void save() {
        if (demo) return;
        try {
            if (session != null) {
                Round r = session.view();
                if (r == null) return;
                if (r.done) {
                    clearSaved();
                } else {
                    prefs.edit().putString("round", session.isHost ? r.toJson().toString() : session.save().toString())
                            .putString("mode", session.isHost ? "host" : "client").apply();
                }
            } else if (local != null) {
                if (local.done) clearSaved();
                else prefs.edit().putString("round", local.toJson().toString()).putString("mode", "local").apply();
            }
        } catch (JSONException ignored) {
        }
    }

    private void clearSaved() {
        if (!demo) prefs.edit().remove("round").remove("mode").apply();
    }

    private void resumeSaved() {
        try {
            JSONObject o = new JSONObject(prefs.getString("round", ""));
            String mode = prefs.getString("mode", "local");
            if ("client".equals(mode)) {
                session = Session.resume(o, device, poster);
                session.setListener(this);
                openRound(session.view());
            } else {
                Round r = Round.fromJson(o);
                if ("host".equals(mode)) {
                    host(r);
                } else {
                    local = r;
                    openRound(r);
                }
            }
        } catch (JSONException e) {
            clearSaved();
            showStart();
        }
    }

    private void change(Runnable r) {
        if (session != null) {
            session.change(r);
        } else {
            r.run();
            save();
            refresh();
        }
    }

    /** Die Runde, an der geändert wird (nur ohne WLAN oder beim Gastgeber). */
    private Round master() {
        return session != null ? session.hostRound() : local;
    }

    private boolean isClient() {
        return session != null && !session.isHost;
    }

    private void setScore(int pid, int v) {
        if (session != null) {
            session.set(pid, hole, v);
        } else {
            local.set(pid, hole, v);
            save();
            refresh();
        }
    }

    private void finish(boolean done) {
        change(() -> master().done = done);
        if (session == null) {
            seenDone = done;
            if (done) archive(local);
            if (done) showResult();
            else showScore();
        }
    }

    private void refresh() {
        if ("score".equals(screen)) showScore();
        else if ("table".equals(screen) && old == null) showTable();
        else if ("result".equals(screen) && old == null) showResult();
    }

    @Override
    public void onChanged() {
        if (session == null) return;
        Round r = session.view();
        if (r == null) {
            if ("waiting".equals(screen)) showWaiting();
            return;
        }
        save();
        boolean fresh = r.id != seenId || screen.isEmpty() || "waiting".equals(screen);
        if (fresh || r.done != seenDone) {
            boolean ended = r.done && !(r.id == seenId && seenDone);
            if (ended) archive(r);
            openRound(r);
        } else {
            refresh();
        }
    }

    @Override
    public void onMessage(String text) {
        toast(text);
    }

    private void closeSession() {
        if (session == null) return;
        save();
        nsd.unregister();
        session.close();
        session = null;
    }

    private void leave() {
        Round r = round();
        if (r == null || r.done) {
            closeSession();
            local = null;
            showStart();
            return;
        }
        String msg = session != null && session.isHost
                ? "Der Zettel wird gespeichert. Die anderen Tablets können erst wieder abgleichen, wenn du hier auf „Weiterspielen“ tippst."
                : "Der Zettel wird gespeichert. Mit „Weiterspielen“ geht es an derselben Stelle weiter.";
        new AlertDialog.Builder(this).setTitle("Zur Startseite?").setMessage(msg)
                .setPositiveButton("Zur Startseite", (d, w) -> {
                    save();
                    closeSession();
                    local = null;
                    showStart();
                }).setNegativeButton("Abbrechen", null).show();
    }

    // ================================================================== Archiv

    private JSONArray history() {
        try {
            return new JSONArray(prefs.getString("history", "[]"));
        } catch (JSONException e) {
            return new JSONArray();
        }
    }

    /** Legt die Runde vorn im Archiv ab; eine ältere Fassung derselben Runde wird ersetzt. */
    private void archive(Round r) {
        if (demo) return;
        try {
            storeHistory(r.id, r.toJson());
        } catch (JSONException ignored) {
        }
    }

    private void storeHistory(long id, JSONObject replacement) {
        JSONArray a = history(), b = new JSONArray();
        if (replacement != null) b.put(replacement);
        for (int i = 0; i < a.length() && b.length() < MAX_HISTORY; i++) {
            JSONObject o = a.optJSONObject(i);
            if (o != null && o.optLong("id") != id) b.put(o);
        }
        prefs.edit().putString("history", b.toString()).apply();
    }

    private void showHistory() {
        old = null;
        LinearLayout box = page("history", "Frühere Runden");
        JSONArray a = history();
        if (a.length() == 0) box.addView(Ui.text(this, "Noch keine beendete Runde.", 18, Ui.MUTED, false));
        for (int i = 0; i < a.length(); i++) {
            final Round r;
            try {
                r = Round.fromJson(a.getJSONObject(i));
            } catch (JSONException e) {
                continue;
            }
            LinearLayout panel = Ui.panel(this);
            panel.addView(Ui.text(this, title(r), 18, Ui.GOLD, true));
            StringBuilder s = new StringBuilder();
            for (Round.Player p : r.ranking()) {
                if (s.length() > 0) s.append(" · ");
                s.append(r.rank(p)).append(". ").append(p.name).append(" ").append(p.total());
            }
            panel.addView(Ui.text(this, s.toString(), 16, Ui.TEXT, false));
            panel.setOnClickListener(v -> {
                old = r;
                showResult();
            });
            box.addView(panel, gap());
        }
        Button back = Ui.button(this, "Zurück", Ui.PANEL_LIGHT);
        back.setOnClickListener(v -> showStart());
        box.addView(back, gap());
    }

    private String title(Round r) {
        String d = new SimpleDateFormat("dd.MM.yyyy, HH:mm", Locale.GERMANY).format(new Date(r.id));
        return (r.place.isEmpty() ? "Minigolf" : r.place) + " – " + d + " Uhr";
    }

    // ================================================================== Bausteine

    private void toast(String s) {
        Toast.makeText(this, s, Toast.LENGTH_LONG).show();
    }

    private int dp(float v) {
        return Ui.dp(this, v);
    }

    private boolean wide() {
        return getResources().getConfiguration().screenWidthDp >= 700;
    }

    private LinearLayout.LayoutParams gap() {
        return Ui.margins(Ui.lp(-1, -2), 0, 0, 0, dp(8));
    }

    private LinearLayout.LayoutParams part(float weight, int right) {
        return Ui.margins(new LinearLayout.LayoutParams(0, -2, weight), 0, 0, dp(right), 0);
    }

    /** Rollbare Seite mit Überschrift; auf breiten Tablets mittig und nicht zu breit. */
    private LinearLayout page(String name, String title) {
        screen = name;
        root.removeAllViews();
        LinearLayout box = Ui.vbox(this);
        box.setPadding(dp(14), dp(14), dp(14), dp(14));
        if (title != null) box.addView(Ui.text(this, title, 28, Ui.GOLD, true), gap());
        scroll = new ScrollView(this);
        FrameLayout center = new FrameLayout(this);
        int max = dp(760), w = getResources().getDisplayMetrics().widthPixels;
        center.addView(box, new FrameLayout.LayoutParams(w > max ? max : -1, -2, Gravity.CENTER_HORIZONTAL));
        scroll.addView(center);
        root.addView(scroll);
        return box;
    }

    private void add(LinearLayout box, String text, int color, Runnable r) {
        Button b = Ui.button(this, text, color);
        b.setOnClickListener(v -> r.run());
        box.addView(b, gap());
    }

    private Button small(String text, int color, Runnable r) {
        Button b = Ui.smallButton(this, text, color);
        b.setOnClickListener(v -> r.run());
        return b;
    }

    // ================================================================== Start

    private void showStart() {
        old = null;
        LinearLayout box = page("start", null);
        TextView t = Ui.text(this, "⛳ Minigolf-Zettel", 36, Ui.GOLD, true);
        t.setGravity(Gravity.CENTER);
        box.addView(t, gap());
        TextView u = Ui.text(this, "Schläge antippen, die App rechnet zusammen.", 18, Ui.MUTED, false);
        u.setGravity(Gravity.CENTER);
        box.addView(u, Ui.margins(Ui.lp(-1, -2), 0, 0, 0, dp(16)));
        if (prefs.contains("round")) add(box, "Weiterspielen", Ui.GREEN, this::resumeSaved);
        add(box, "Neue Runde", Ui.GOLD, () -> {
            if (!prefs.contains("round")) {
                showSetup();
                return;
            }
            new AlertDialog.Builder(this).setTitle("Neue Runde?")
                    .setMessage("Es gibt noch eine angefangene Runde. Sie wird gelöscht, sobald die neue beginnt.")
                    .setPositiveButton("Neue Runde", (d, w) -> showSetup()).setNegativeButton("Abbrechen", null).show();
        });
        add(box, "WLAN-Runde beitreten", Ui.BLUE, this::showJoin);
        add(box, "Frühere Runden", Ui.PANEL_LIGHT, this::showHistory);
        add(box, "Regeln und Hilfe", Ui.PANEL_LIGHT, () -> showRules("start"));
        add(box, Ui.dark ? "☑  Dunkles Design" : "☐  Dunkles Design", Ui.PANEL_LIGHT, () -> {
            Ui.theme(!Ui.dark);
            prefs.edit().putBoolean("dark", Ui.dark).apply();
            root.setBackgroundColor(Ui.BG);
            showStart();
        });
    }

    // ================================================================== Neue Runde

    private String setupPlace;
    private int setupHoles, setupMax, setupCount;
    private boolean setupWifi;
    private final String[] setupNames = new String[Round.MAX_PLAYERS];
    private final EditText[] nameEdits = new EditText[Round.MAX_PLAYERS];
    private EditText placeEdit;

    private void showSetup() {
        if (setupPlace == null) {
            setupPlace = prefs.getString("place", "");
            setupHoles = prefs.getInt("holes", 18);
            setupMax = prefs.getInt("max", 7);
            setupCount = prefs.getInt("count", 2);
            for (int i = 0; i < setupNames.length; i++) setupNames[i] = prefs.getString("name" + i, "");
        }
        int y = "setup".equals(screen) ? scroll.getScrollY() : 0;
        LinearLayout box = page("setup", "Neue Runde");
        LinearLayout p = Ui.panel(this);
        box.addView(p, gap());
        p.addView(Ui.text(this, "Spieler" + (setupWifi ? " an DIESEM Tablet" : ""), 18, Ui.TEXT, true));
        LinearLayout row = Ui.hbox(this);
        for (int c = 1; c <= Round.MAX_PLAYERS; c++) {
            final int cc = c;
            row.addView(small("" + c, setupCount == c ? Ui.GOLD : Ui.PANEL_LIGHT, () -> {
                keepSetup();
                setupCount = cc;
                showSetup();
            }), part(1, c < Round.MAX_PLAYERS ? 4 : 0));
        }
        shrink(row);
        p.addView(row, Ui.margins(Ui.lp(-1, -2), 0, dp(6), 0, dp(4)));
        Arrays.fill(nameEdits, null);
        for (int i = 0; i < setupCount; i++) {
            LinearLayout r = Ui.hbox(this);
            r.addView(chip(i), Ui.margins(Ui.lp(dp(22), dp(22)), 0, 0, dp(10), 0));
            nameEdits[i] = Ui.edit(this, setupNames[i], "Name von Spieler " + (i + 1));
            r.addView(nameEdits[i], new LinearLayout.LayoutParams(0, -2, 1));
            p.addView(r, Ui.margins(Ui.lp(-1, -2), 0, dp(6), 0, 0));
        }

        p = Ui.panel(this);
        box.addView(p, gap());
        p.addView(Ui.text(this, "Anzahl der Bahnen", 18, Ui.TEXT, true));
        row = Ui.hbox(this);
        row.addView(small("−", Ui.PANEL_LIGHT, () -> holes(setupHoles - 1)), part(1, 6));
        TextView n = Ui.text(this, "" + setupHoles, 24, Ui.TEXT, true);
        n.setGravity(Gravity.CENTER);
        row.addView(n, part(1, 6));
        row.addView(small("+", Ui.PANEL_LIGHT, () -> holes(setupHoles + 1)), part(1, 14));
        for (int h : new int[]{9, 12, 18}) row.addView(small("" + h, setupHoles == h ? Ui.GOLD : Ui.PANEL_LIGHT, () -> holes(h)), part(1, 4));
        p.addView(row, Ui.margins(Ui.lp(-1, -2), 0, dp(6), 0, dp(12)));
        p.addView(Ui.text(this, "Höchste Schlagzahl je Bahn", 18, Ui.TEXT, true));
        row = Ui.hbox(this);
        for (int m : Round.LIMITS) {
            row.addView(small(m == 7 ? "7 (üblich)" : "" + m, setupMax == m ? Ui.GOLD : Ui.PANEL_LIGHT, () -> {
                keepSetup();
                setupMax = m;
                showSetup();
            }), part(1, 4));
        }
        p.addView(row, Ui.margins(Ui.lp(-1, -2), 0, dp(6), 0, 0));
        p.addView(Ui.text(this, setupMax == 7 ? "Nach 6 Schlägen nicht eingelocht: 7 aufschreiben." : "Für Anlagen mit eigener Regel.", 15, Ui.MUTED, false),
                Ui.margins(Ui.lp(-1, -2), 0, dp(4), 0, 0));

        p = Ui.panel(this);
        box.addView(p, gap());
        p.addView(Ui.text(this, "Name der Anlage (kann leer bleiben)", 18, Ui.TEXT, true));
        placeEdit = Ui.edit(this, setupPlace, "z. B. Minigolf am See");
        p.addView(placeEdit, Ui.margins(Ui.lp(-1, -2), 0, dp(6), 0, dp(12)));
        p.addView(Ui.text(this, "Wer schreibt auf?", 18, Ui.TEXT, true));
        row = Ui.hbox(this);
        for (int i = 0; i < 2; i++) {
            final boolean wifi = i == 1;
            row.addView(small(wifi ? "Mehrere Tablets (WLAN)" : "Nur dieses Tablet", setupWifi == wifi ? Ui.GOLD : Ui.PANEL_LIGHT, () -> {
                keepSetup();
                setupWifi = wifi;
                showSetup();
            }), part(1, i == 0 ? 6 : 0));
        }
        p.addView(row, Ui.margins(Ui.lp(-1, -2), 0, dp(6), 0, 0));
        if (setupWifi) p.addView(Ui.text(this, "Die anderen tippen auf ihrem Tablet auf „WLAN-Runde beitreten“. Das geht auch noch mitten in der Runde.",
                15, Ui.MUTED, false), Ui.margins(Ui.lp(-1, -2), 0, dp(4), 0, 0));
        // Knöpfe bleiben unten stehen, damit man sie auch ohne Rollen findet
        final ScrollView sv = scroll;
        root.removeAllViews();
        LinearLayout all = Ui.vbox(this);
        all.addView(sv, new LinearLayout.LayoutParams(-1, 0, 1));
        LinearLayout foot = Ui.hbox(this);
        Button back = Ui.button(this, "Zurück", Ui.PANEL_LIGHT);
        back.setOnClickListener(v -> {
            keepSetup();
            showStart();
        });
        foot.addView(back, part(1, 8));
        Button start = Ui.button(this, "Los geht’s!", Ui.GREEN);
        start.setOnClickListener(v -> startRound());
        foot.addView(start, part(2, 0));
        all.addView(foot, Ui.margins(Ui.lp(-1, -2), dp(14), dp(6), dp(14), dp(8)));
        root.addView(all);
        sv.post(() -> sv.scrollTo(0, y));
    }

    /** Lässt eine Knopfreihe auch auf schmalen Handys in eine Zeile passen. */
    private void shrink(LinearLayout row) {
        for (int i = 0; i < row.getChildCount(); i++) {
            Button b = (Button) row.getChildAt(i);
            b.setMinWidth(0);
            b.setMinimumWidth(0);
            b.setPadding(0, 0, 0, 0);
        }
    }

    private void holes(int h) {
        keepSetup();
        setupHoles = Math.max(1, Math.min(Round.MAX_HOLES, h));
        showSetup();
    }

    private void keepSetup() {
        setupPlace = placeEdit.getText().toString();
        for (int i = 0; i < nameEdits.length; i++) if (nameEdits[i] != null) setupNames[i] = nameEdits[i].getText().toString();
    }

    private View chip(int i) {
        View c = new View(this);
        c.setBackground(Ui.roundStroke(Ui.PLAYER[i % Ui.PLAYER.length], dp(12), dp(1), Ui.MUTED));
        return c;
    }

    private void startRound() {
        keepSetup();
        SharedPreferences.Editor ed = prefs.edit().putString("place", setupPlace).putInt("holes", setupHoles)
                .putInt("max", setupMax).putInt("count", setupCount);
        Round r = new Round(System.currentTimeMillis(), setupPlace.trim(), setupHoles, setupMax);
        for (int i = 0; i < setupCount; i++) {
            ed.putString("name" + i, setupNames[i]);
            r.add(setupNames[i].trim().isEmpty() ? "Spieler " + (i + 1) : setupNames[i], device);
        }
        ed.apply();
        if (setupWifi) {
            host(r);
        } else {
            local = r;
            save();
            openRound(r);
        }
    }

    private void host(Round r) {
        try {
            session = Session.host(r, device, poster, Connection.PORT);
        } catch (IOException e) {
            toast("Das WLAN-Teilen klappt gerade nicht. Der Zettel läuft nur auf diesem Tablet.");
            local = r;
            save();
            openRound(r);
            return;
        }
        session.setListener(this);
        nsd.register("Minigolf – " + r.players.get(0).name, session.port());
        save();
        openRound(r);
    }

    // ================================================================== Schläge eintragen

    private void showScore() {
        Round r = round();
        int y = "score".equals(screen) ? scroll.getScrollY() : 0;
        screen = "score";
        hole = Math.max(0, Math.min(hole, r.holes - 1));
        root.removeAllViews();
        LinearLayout all = Ui.vbox(this);
        all.setPadding(dp(8), dp(8), dp(8), dp(8));
        root.addView(all);

        LinearLayout top = Ui.hbox(this);
        Button prev = small("◀", Ui.PANEL_LIGHT, () -> go(hole - 1));
        prev.setEnabled(hole > 0);
        top.addView(prev, Ui.lp(dp(64), -2));
        TextView t = Ui.text(this, "Bahn " + (hole + 1) + " von " + r.holes, 25, Ui.GOLD, true);
        t.setGravity(Gravity.CENTER);
        top.addView(t, new LinearLayout.LayoutParams(0, -2, 1));
        Button next = small("▶", Ui.PANEL_LIGHT, () -> go(hole + 1));
        next.setEnabled(hole < r.holes - 1);
        top.addView(next, Ui.lp(dp(64), -2));
        LinearLayout tools = wide() ? top : Ui.hbox(this);
        tools.addView(small("Tabelle", Ui.PANEL_LIGHT, this::showTable), toolLp());
        tools.addView(small("Spieler", Ui.PANEL_LIGHT, this::showPlayers), toolLp());
        tools.addView(small("Regeln", Ui.PANEL_LIGHT, () -> showRules("score")), toolLp());
        tools.addView(small("Start", Ui.PANEL_LIGHT, this::leave), toolLp());
        all.addView(top);
        if (!wide()) all.addView(tools, Ui.margins(Ui.lp(-1, -2), 0, dp(6), 0, 0));
        String net = netInfo(r);
        if (net != null) all.addView(Ui.text(this, net, 14, session.isConnected() ? Ui.MUTED : Ui.RED, false), Ui.margins(Ui.lp(-1, -2), dp(4), dp(4), 0, 0));

        LinearLayout list = Ui.vbox(this);
        // Eigene Spieler zuerst, dann die der anderen Tablets
        for (int pass = 0; pass < 2; pass++) {
            for (int i = 0; i < r.players.size(); i++) {
                Round.Player p = r.players.get(i);
                boolean mine = session == null || p.dev.equals(device);
                if (mine == (pass == 0)) list.addView(playerRow(r, p, i), Ui.margins(Ui.lp(-1, -2), 0, 0, 0, dp(6)));
            }
        }
        scroll = new ScrollView(this);
        scroll.addView(list);
        all.addView(scroll, Ui.margins(new LinearLayout.LayoutParams(-1, 0, 1), 0, dp(8), 0, 0));
        final ScrollView sv = scroll;
        sv.post(() -> sv.scrollTo(0, y));

        List<String> open = new ArrayList<>();
        for (Round.Player p : r.players) if (p.s[hole] == 0) open.add(p.name);
        Button b;
        if (r.complete()) {
            b = isClient() ? Ui.button(this, "Alles eingetragen. Der Gastgeber beendet die Runde.", Ui.PANEL_LIGHT)
                    : Ui.button(this, "🏆 Runde beenden", Ui.GREEN);
            b.setOnClickListener(v -> {
                if (!isClient()) finish(true);
            });
        } else if (!open.isEmpty()) {
            b = Ui.button(this, "Es fehlt noch: " + TextUtils.join(", ", open), Ui.PANEL_LIGHT);
            b.setMaxLines(1);
            b.setEllipsize(TextUtils.TruncateAt.END);
            b.setOnClickListener(v -> {
                if (hole < r.holes - 1) go(hole + 1);
                else askFinish(r);
            });
        } else {
            int n = nextOpen(r);
            b = Ui.button(this, "Weiter zu Bahn " + (n + 1) + "  ▶", Ui.GREEN);
            b.setOnClickListener(v -> go(n));
        }
        all.addView(b, Ui.margins(Ui.lp(-1, -2), 0, dp(4), 0, 0));
    }

    /** Nächste Bahn mit fehlenden Einträgen, von hier aus vorwärts gesucht. */
    private int nextOpen(Round r) {
        for (int h = hole + 1; h < r.holes; h++) if (!r.holeComplete(h)) return h;
        return r.firstOpen();
    }

    private LinearLayout.LayoutParams toolLp() {
        return wide() ? Ui.margins(Ui.lp(-2, -2), dp(6), 0, 0, 0) : part(1, 4);
    }

    private String netInfo(Round r) {
        if (session == null) return null;
        if (!session.isHost) {
            if (session.isConnected()) return "Verbunden mit dem Gastgeber.";
            return session.wasRejected() ? session.status()
                    : "Keine Verbindung. Du kannst weiter eintragen, die App verbindet sich von selbst neu.";
        }
        List<String> away = new ArrayList<>();
        for (Round.Player p : r.players) if (!session.online(p)) away.add(p.name);
        String ip = NsdHelper.localIp();
        return "Beitreten: „WLAN-Runde beitreten“" + (ip == null ? " (gerade kein WLAN)" : ", Adresse " + ip)
                + (away.isEmpty() ? "" : " · nicht verbunden: " + TextUtils.join(", ", away));
    }

    private void go(int h) {
        hole = h;
        scroll.scrollTo(0, 0);
        showScore();
    }

    private View playerRow(Round r, Round.Player p, int index) {
        LinearLayout panel = Ui.panel(this);
        panel.setPadding(dp(8), dp(6), dp(8), dp(6));
        if (wide()) {
            panel.setOrientation(LinearLayout.HORIZONTAL);
            panel.setGravity(Gravity.CENTER_VERTICAL);
        }
        LinearLayout head = Ui.hbox(this);
        head.addView(chip(index), Ui.margins(Ui.lp(dp(20), dp(20)), 0, 0, dp(8), 0));
        TextView n = Ui.text(this, p.name, 20, Ui.TEXT, true);
        n.setSingleLine(true);
        n.setEllipsize(TextUtils.TruncateAt.END);
        head.addView(n, new LinearLayout.LayoutParams(0, -2, 1));
        TextView sum = Ui.text(this, "Σ " + p.total(), 20, Ui.TEXT, true);
        sum.setContentDescription("Summe " + p.name + ": " + p.total());
        head.addView(sum, Ui.margins(Ui.lp(-2, -2), dp(6), 0, dp(10), 0));
        panel.addView(head, wide() ? Ui.lp(dp(260), -2) : Ui.lp(-1, -2));
        int cur = p.s[hole];
        LinearLayout row = Ui.hbox(this);
        LinearLayout.LayoutParams rl = wide() ? new LinearLayout.LayoutParams(0, -2, 1) : Ui.margins(Ui.lp(-1, -2), 0, dp(6), 0, 0);
        if (session != null && !session.mayEdit(p)) {
            row.addView(Ui.text(this, cur == 0 ? "noch nichts eingetragen" : cur == 1 ? "1 Schlag (Ass!)" : cur + " Schläge", 18, cur == 0 ? Ui.MUTED : Ui.TEXT, false));
            panel.addView(row, rl);
            return panel;
        }
        for (int v = 1; v <= 7; v++) {
            final int vv = v;
            boolean more = v == 7 && r.max > 7;
            boolean on = more ? cur >= 7 : cur == v;
            int color = !on ? Ui.PANEL_LIGHT : v == 1 ? Ui.ACE : cur == r.max ? Ui.RED : Ui.BLUE;
            Button b = small(more ? (cur >= 7 ? "" + cur : "7+") : "" + v, color, () -> {
                if (more) pickMore(p, r.max);
                else setScore(p.id, cur == vv ? 0 : vv);
            });
            b.setTextSize(20);
            b.setContentDescription(p.name + ": " + (more ? "7 oder mehr" : "" + v));
            row.addView(b, part(1, v < 7 ? 4 : 0));
        }
        shrink(row);
        panel.addView(row, rl);
        return panel;
    }

    private void pickMore(Round.Player p, int max) {
        String[] items = new String[max - 6 + 1];
        for (int i = 0; i < items.length - 1; i++) items[i] = (i + 7) + " Schläge";
        items[items.length - 1] = "Eintrag löschen";
        final int h = hole;
        new AlertDialog.Builder(this).setTitle(p.name + ", Bahn " + (h + 1)).setItems(items, (d, w) -> {
            hole = h;
            setScore(p.id, w == items.length - 1 ? 0 : w + 7);
        }).show();
    }

    private void askFinish(Round r) {
        if (isClient()) {
            toast("Nur der Gastgeber kann die Runde beenden.");
            return;
        }
        new AlertDialog.Builder(this).setTitle("Runde jetzt beenden?")
                .setMessage("Es fehlen noch Einträge (zuerst auf Bahn " + (r.firstOpen() + 1) + "). Wer mehr Bahnen gespielt hat, steht in der Rangliste weiter oben.")
                .setPositiveButton("Trotzdem beenden", (d, w) -> finish(true))
                .setNeutralButton("Fehlende Bahn zeigen", (d, w) -> go(r.firstOpen()))
                .setNegativeButton("Abbrechen", null).show();
    }

    // ------------------------------------------------------------------ Spieler ändern

    private void showPlayers() {
        if (isClient()) {
            toast("Spieler ändern kann nur der Gastgeber.");
            return;
        }
        Round r = round();
        List<String> items = new ArrayList<>();
        for (Round.Player p : r.players) items.add(p.name);
        if (items.size() < Round.MAX_PLAYERS) items.add("+ Spieler dazunehmen");
        new AlertDialog.Builder(this).setTitle("Spieler antippen zum Ändern")
                .setItems(items.toArray(new String[0]), (d, w) -> editPlayer(w < r.players.size() ? r.players.get(w) : null))
                .setNeutralButton("Runde vorzeitig beenden", (d, w) -> {
                    if (r.complete()) finish(true);
                    else askFinish(r);
                })
                .setNegativeButton("Schließen", null).show();
    }

    private void editPlayer(Round.Player p) {
        EditText e = Ui.edit(this, p == null ? "" : p.name, "Name");
        FrameLayout f = new FrameLayout(this);
        f.setPadding(dp(20), dp(10), dp(20), 0);
        f.addView(e);
        AlertDialog.Builder b = new AlertDialog.Builder(this).setTitle(p == null ? "Neuer Spieler" : "Name ändern").setView(f)
                .setPositiveButton("Speichern", (d, w) -> {
                    String n = e.getText().toString();
                    change(() -> {
                        if (p == null) master().add(n, device);
                        else master().rename(p.id, n);
                    });
                }).setNegativeButton("Abbrechen", null);
        if (p != null && round().players.size() > 1) {
            b.setNeutralButton("Vom Zettel nehmen", (d, w) -> new AlertDialog.Builder(this).setTitle(p.name + " vom Zettel nehmen?")
                    .setMessage("Alle Einträge von " + p.name + " werden gelöscht.")
                    .setPositiveButton("Löschen", (d2, w2) -> change(() -> master().remove(p.id)))
                    .setNegativeButton("Abbrechen", null).show());
        }
        b.show();
    }

    // ================================================================== Tabelle und Rangliste

    private void showTable() {
        Round r = shown();
        int y = "table".equals(screen) ? scroll.getScrollY() : 0;
        boolean live = old == null && !r.done;
        screen = "table";
        root.removeAllViews();
        LinearLayout all = Ui.vbox(this);
        all.setPadding(dp(8), dp(8), dp(8), dp(8));
        LinearLayout top = Ui.hbox(this);
        top.addView(Ui.text(this, live ? "Zum Ändern eine Bahn antippen." : title(r), 16, Ui.TEXT, true), new LinearLayout.LayoutParams(0, -2, 1));
        top.addView(small("Zurück", Ui.PANEL_LIGHT, this::onBackPressed), Ui.lp(dp(110), -2));
        all.addView(top);
        ScoreTable t = new ScoreTable(this);
        t.show(r, live ? hole : -1, live ? this::go : null);
        scroll = new ScrollView(this);
        scroll.addView(t);
        all.addView(scroll, Ui.margins(new LinearLayout.LayoutParams(-1, 0, 1), 0, dp(8), 0, 0));
        root.addView(all);
        final ScrollView sv = scroll;
        sv.post(() -> sv.scrollTo(0, y));
    }

    private void showResult() {
        Round r = shown();
        LinearLayout box = page("result", old != null ? title(r) : "🏆 Rangliste");
        List<Round.Player> rank = r.ranking();
        for (Round.Player p : rank) {
            int place = r.rank(p);
            LinearLayout panel = Ui.panel(this);
            panel.setOrientation(LinearLayout.HORIZONTAL);
            panel.setGravity(Gravity.CENTER_VERTICAL);
            TextView t = Ui.text(this, place + ".", 24, place <= 3 ? Color.BLACK : Ui.TEXT, true);
            t.setGravity(Gravity.CENTER);
            int[] medal = {Ui.ACE, Color.parseColor("#C4C8CE"), Color.parseColor("#D49A62")};
            t.setBackground(Ui.round(place <= 3 ? medal[place - 1] : Ui.PANEL_LIGHT, dp(24)));
            panel.addView(t, Ui.margins(Ui.lp(dp(48), dp(48)), 0, 0, dp(12), 0));
            LinearLayout mid = Ui.vbox(this);
            mid.addView(Ui.text(this, p.name, 21, Ui.TEXT, true));
            String info = p.aces() == 0 ? "" : p.aces() == 1 ? "1 Ass · " : p.aces() + " Asse · ";
            info += p.played() == 0 ? "keine Bahn gespielt" : String.format(Locale.GERMANY, "Ø %.1f je Bahn", p.total() / (float) p.played());
            if (p.played() > 0 && p.played() < r.holes) info += " · " + p.played() + " von " + r.holes + " Bahnen";
            mid.addView(Ui.text(this, info, 15, Ui.MUTED, false));
            panel.addView(mid, new LinearLayout.LayoutParams(0, -2, 1));
            panel.addView(Ui.text(this, "" + p.total(), 30, Ui.GOLD, true));
            box.addView(panel, gap());
        }
        add(box, "Ganzen Zettel ansehen", Ui.BLUE, this::showTable);
        add(box, "Ergebnis verschicken", Ui.BLUE, () -> share(r));
        if (old != null) {
            add(box, "Runde löschen", Ui.RED, () -> new AlertDialog.Builder(this).setTitle("Diese Runde löschen?")
                    .setPositiveButton("Löschen", (d, w) -> {
                        storeHistory(r.id, null);
                        showHistory();
                    }).setNegativeButton("Abbrechen", null).show());
            add(box, "Zurück", Ui.PANEL_LIGHT, this::showHistory);
            return;
        }
        if (isClient()) {
            box.addView(Ui.text(this, session.isConnected() ? "Startet der Gastgeber noch eine Runde, geht es hier von selbst weiter."
                    : "Der Gastgeber ist nicht mehr verbunden.", 15, Ui.MUTED, false), gap());
        } else {
            add(box, "Noch eine Runde, gleiche Spieler", Ui.GREEN, () -> {
                if (session != null) {
                    session.restart(System.currentTimeMillis());
                } else {
                    local = r.again(System.currentTimeMillis());
                    save();
                    openRound(local);
                }
            });
            add(box, "Einträge verbessern", Ui.PANEL_LIGHT, () -> finish(false));
        }
        add(box, "Zur Startseite", Ui.PANEL_LIGHT, this::leave);
    }

    private void share(Round r) {
        StringBuilder s = new StringBuilder("⛳ ").append(title(r)).append("\n");
        for (Round.Player p : r.ranking()) {
            s.append(r.rank(p)).append(". ").append(p.name).append(": ").append(p.total()).append(" Schläge\n");
        }
        try {
            startActivity(Intent.createChooser(new Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, s.toString()),
                    "Ergebnis verschicken"));
        } catch (Exception e) {
            toast("Keine passende App zum Verschicken gefunden.");
        }
    }

    // ================================================================== Regeln

    private void showRules(String from) {
        rulesFrom = from;
        LinearLayout box = page("rules", "Regeln und Hilfe");
        String[][] parts = {
                {"So wird gezählt", "Jeder Schlag zählt einen Punkt. Wer nach 6 Schlägen nicht eingelocht hat, bekommt einen Zusatzpunkt, also 7. "
                        + "Am Ende gewinnt, wer die wenigsten Schläge hat. Bei gleicher Summe teilt man sich den Platz."},
                {"Ass", "Mit dem ersten Schlag eingelocht. Das Feld leuchtet gelb."},
                {"Eintragen", "Zahl antippen. Noch einmal antippen löscht sie wieder. Mit den Pfeilen oder über die „Tabelle“ kommt ihr zu jeder Bahn zurück."},
                {"Eigene Regeln der Anlage", "Manche Anlagen zählen anders, zum Beispiel ohne Grenze. Dann bei „Neue Runde“ 10 oder 20 als höchste Schlagzahl wählen."},
                {"Mehrere Tablets", "Ein Tablet öffnet die Runde mit „Mehrere Tablets (WLAN)“, die anderen treten bei. Jedes Tablet trägt für seine eigenen Spieler ein, "
                        + "und alle sehen den ganzen Zettel. Der Gastgeber kann notfalls für alle eintragen. Gibt es auf dem Platz kein WLAN, "
                        + "reicht der Hotspot eines Handys, auch ohne Internet."},
        };
        for (String[] q : parts) {
            LinearLayout panel = Ui.panel(this);
            panel.addView(Ui.text(this, q[0], 20, Ui.GOLD, true));
            panel.addView(Ui.text(this, q[1], 17, Ui.TEXT, false));
            box.addView(panel, gap());
        }
        box.addView(AppUpdate.button(this), gap());
        add(box, "Zurück", Ui.PANEL_LIGHT, this::closeRules);
    }

    private void closeRules() {
        Round r = "score".equals(rulesFrom) ? round() : null;
        if (r == null) showStart();
        else if (r.done) showResult();
        else showScore();
    }

    // ================================================================== WLAN beitreten

    private int joinCount = 1;

    private void showWaiting() {
        LinearLayout box = page("waiting", "WLAN-Runde");
        String st = session.status();
        box.addView(Ui.text(this, st.isEmpty() ? "Verbinde …" : st, 18, Ui.TEXT, false), gap());
        add(box, "Zurück", Ui.PANEL_LIGHT, this::leave);
    }

    private void showJoin() {
        LinearLayout box = page("join", "WLAN-Runde beitreten");
        LinearLayout p = Ui.panel(this);
        box.addView(p, gap());
        p.addView(Ui.text(this, "Wie viele Spieler sind an diesem Tablet?", 18, Ui.TEXT, true));
        final List<EditText> edits = new ArrayList<>();
        LinearLayout row = Ui.hbox(this);
        for (int c = 1; c <= 7; c++) {
            final int cc = c;
            row.addView(small("" + c, joinCount == c ? Ui.GOLD : Ui.PANEL_LIGHT, () -> {
                joinNames(edits);
                joinCount = cc;
                nsd.stopDiscovery();
                showJoin();
            }), part(1, 4));
        }
        shrink(row);
        p.addView(row, Ui.margins(Ui.lp(-1, -2), 0, dp(6), 0, 0));
        for (int i = 0; i < joinCount; i++) {
            EditText e = Ui.edit(this, prefs.getString("netname" + i, ""), "Name von Spieler " + (i + 1));
            edits.add(e);
            p.addView(e, Ui.margins(Ui.lp(-1, -2), 0, dp(6), 0, 0));
        }
        p = Ui.panel(this);
        box.addView(p, gap());
        p.addView(Ui.text(this, "Gefundene Runden im WLAN", 18, Ui.TEXT, true));
        final LinearLayout found = Ui.vbox(this);
        final TextView none = Ui.text(this, "Suche läuft … Auf dem anderen Tablet muss die Runde mit „Mehrere Tablets (WLAN)“ geöffnet sein.", 15, Ui.MUTED, false);
        found.addView(none);
        p.addView(found, Ui.margins(Ui.lp(-1, -2), 0, dp(6), 0, dp(12)));
        p.addView(Ui.text(this, "Oder die Adresse eintippen, die beim Gastgeber oben steht", 16, Ui.TEXT, true));
        row = Ui.hbox(this);
        final EditText ip = Ui.edit(this, prefs.getString("lastip", ""), "z. B. 192.168.178.20");
        ip.setInputType(InputType.TYPE_CLASS_PHONE);
        row.addView(ip, part(1.6f, 8));
        row.addView(small("Verbinden", Ui.GREEN, () -> {
            String a = ip.getText().toString().trim();
            if (a.isEmpty()) {
                toast("Bitte eine Adresse eintippen.");
                return;
            }
            prefs.edit().putString("lastip", a).apply();
            join(a, edits);
        }), part(1, 0));
        p.addView(row, Ui.margins(Ui.lp(-1, -2), 0, dp(6), 0, 0));
        add(box, "Zurück", Ui.PANEL_LIGHT, this::onBackPressed);

        nsd.discover(games -> {
            if (!"join".equals(screen)) return;
            found.removeAllViews();
            if (games.isEmpty()) found.addView(none);
            for (final Map.Entry<String, String> e : games.entrySet()) add(found, e.getKey(), Ui.BLUE, () -> join(e.getValue(), edits));
        });
    }

    private List<String> joinNames(List<EditText> edits) {
        List<String> names = new ArrayList<>();
        SharedPreferences.Editor ed = prefs.edit();
        for (int i = 0; i < edits.size(); i++) {
            String n = edits.get(i).getText().toString().trim();
            ed.putString("netname" + i, n);
            names.add(n.isEmpty() ? "Gast " + (i + 1) : n);
        }
        ed.apply();
        return names;
    }

    private void join(String address, List<EditText> edits) {
        List<String> names = joinNames(edits);
        nsd.stopDiscovery();
        session = Session.join(address, names, device, poster);
        session.setListener(this);
        showWaiting();
        main.removeCallbacks(reconnect);
        main.postDelayed(reconnect, 5000);
    }
}
