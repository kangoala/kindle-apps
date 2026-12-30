package de.bb6.kegeln;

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
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

import de.bb6.kegeln.game.Game;
import de.bb6.kegeln.game.RoundRules;
import de.bb6.kegeln.game.Rules;
import de.bb6.kegeln.game.Variant;
import de.bb6.kegeln.net.Connection;
import de.bb6.kegeln.net.NsdHelper;
import de.bb6.kegeln.net.Session;
import de.bb6.kegeln.ui.SideView;
import de.bb6.kegeln.ui.Ui;

public class MainActivity extends Activity implements Session.Listener {
    /** Laufendes Spiel an diesem Gerät (nur ohne WLAN). */
    private static Game local;
    /** Laufendes WLAN-Spiel (null = nur dieses Gerät). */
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
    private long seenId;
    private boolean seenDone;
    private Game old; // Spiel aus dem Archiv, das gerade angesehen wird

    /** Wer hier gerade wirft (nur bei freier Reihenfolge). */
    private int active;
    /** Angetippter Wurf, zu dem noch eine Entscheidung fehlt; -1 = keiner. */
    private int pendingV = -1;
    private String pendingKey = "";
    /** Eingetippte Punkte im eigenen Spiel. */
    private String typed = "";

    private final Runnable reconnect = new Runnable() {
        @Override
        public void run() {
            if (session == null || session.isHost || !resumed) return;
            session.connect();
            main.postDelayed(this, 5000);
        }
    };

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        prefs = getSharedPreferences("kegeln", MODE_PRIVATE);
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
            openGame(local);
        } else {
            showStart();
        }
    }

    /** Nur für automatische Tests: „VARIANTE/Spieler/Mannschaften/Würfe[/ende|wlan]“ mit erfundenen Würfen, ohne zu speichern. */
    private void startDemo(String mode) {
        demo = true;
        String[] m = mode.split("/");
        Variant v = Variant.valueOf(m[0]);
        Game g = new Game(1798545600000L, v, v.defaults(), Integer.parseInt(m[2]));
        String[] n = {"Anna", "Ben", "Clara", "David", "Emma", "Felix", "Greta", "Hannes"};
        for (int i = 0; i < Integer.parseInt(m[1]); i++) g.add(n[i % 8], device, g.teams == 0 ? 0 : i % g.teams);
        int[] sample = {7, 5, 8, 0, 6, 9, 4, 7, 3, 6, 10, 5, 11, 2, 8, 1};
        for (int i = 0; i < Integer.parseInt(m[3]); i++) {
            Rules r = Rules.of(g);
            if (r.complete()) break;
            int pid = r.turn();
            if (pid == 0) pid = pick(r, g.log.isEmpty() ? 0 : g.log.get(g.log.size() - 1).pid, false);
            int val = sample[(i * 7 + i / 5) % sample.length];
            if (r.standing(pid) < 9 && val != Game.PUDEL) val = Math.min(val, r.standing(pid));
            if (v == Variant.FREI) g.add(new Game.Throw("d" + i, pid, Game.POINTS, val * 5 - 10), g.expected(pid));
            else {
                List<Rules.Choice> c = r.choices(pid, val);
                g.add(new Game.Throw("d" + i, pid, val, c == null ? 0 : c.get(i % c.size()).x), g.expected(pid));
            }
        }
        if (m.length > 4 && m[4].equals("wlan")) {
            host(g);
            return;
        }
        g.done = m.length > 4;
        local = g;
        openGame(g);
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
        if ("play".equals(screen)) showPlay();
        else if ("table".equals(screen)) showTable();
        else if ("result".equals(screen)) showResult();
        else if ("variants".equals(screen)) showVariants(nextMode);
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
                else showPlay();
                break;
            case "result":
                if (old != null) showHistory();
                else leave();
                break;
            case "play":
            case "waiting":
                leave();
                break;
            case "setup":
                keepSetup();
                showVariants(nextMode);
                break;
            case "variants":
                if (nextMode) showResult();
                else showStart();
                break;
            default:
                nsd.stopDiscovery();
                showStart();
        }
    }

    // ================================================================== Spiel und Speichern

    private Game game() {
        return session != null ? session.view() : local;
    }

    /** Das gerade angezeigte Spiel: laufend oder aus dem Archiv. */
    private Game shown() {
        return old != null ? old : game();
    }

    private void openGame(Game g) {
        old = null;
        nextMode = false;
        seenId = g.id;
        seenDone = g.done;
        active = 0;
        pendingV = -1;
        typed = "";
        if (g.done) showResult();
        else showPlay();
    }

    private void save() {
        if (demo) return;
        try {
            if (session != null) {
                Game g = session.view();
                if (g == null) return;
                if (g.done) {
                    clearSaved();
                } else {
                    prefs.edit().putString("game", session.isHost ? g.toJson().toString() : session.save().toString())
                            .putString("mode", session.isHost ? "host" : "client").apply();
                }
            } else if (local != null) {
                if (local.done) clearSaved();
                else prefs.edit().putString("game", local.toJson().toString()).putString("mode", "local").apply();
            }
        } catch (JSONException ignored) {
        }
    }

    private void clearSaved() {
        if (!demo) prefs.edit().remove("game").remove("mode").apply();
    }

    private void resumeSaved() {
        try {
            JSONObject o = new JSONObject(prefs.getString("game", ""));
            String mode = prefs.getString("mode", "local");
            if ("client".equals(mode)) {
                session = Session.resume(o, device, poster);
                session.setListener(this);
                openGame(session.view());
                main.removeCallbacks(reconnect);
                main.postDelayed(reconnect, 5000);
            } else {
                Game g = Game.fromJson(o);
                if ("host".equals(mode)) {
                    host(g);
                } else {
                    local = g;
                    openGame(g);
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

    /** Das Spiel, an dem geändert wird (nur ohne WLAN oder beim Gastgeber). */
    private Game master() {
        return session != null ? session.hostGame() : local;
    }

    private boolean isClient() {
        return session != null && !session.isHost;
    }

    /** Führt eine Eintragung aus und zeigt, falls nötig, warum sie nicht geht. */
    private boolean op(JSONObject o) {
        String err;
        if (session != null) {
            err = session.op(o);
        } else {
            err = local.apply(o);
            if (err == null) {
                save();
                refresh();
            }
        }
        if (err != null) toast(err);
        return err == null;
    }

    private void finish(boolean done) {
        change(() -> master().done = done);
        if (session == null) {
            seenDone = done;
            if (done) archive(local);
            if (done) showResult();
            else showPlay();
        }
    }

    private void refresh() {
        if ("play".equals(screen)) showPlay();
        else if ("table".equals(screen) && old == null) showTable();
        else if ("result".equals(screen) && old == null) showResult();
    }

    @Override
    public void onChanged() {
        if (session == null) return;
        Game g = session.view();
        if (g == null) {
            if ("waiting".equals(screen)) showWaiting();
            return;
        }
        save();
        if (g.id != seenId || g.done != seenDone || screen.isEmpty() || "waiting".equals(screen)) {
            if (g.done && !(g.id == seenId && seenDone)) archive(g);
            openGame(g);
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
        Game g = game();
        if (g == null || g.done) {
            closeSession();
            local = null;
            showStart();
            return;
        }
        String msg = session != null && session.isHost
                ? "Das Spiel wird gespeichert. Die anderen Geräte können erst wieder abgleichen, wenn du hier auf „Weiterspielen“ tippst."
                : "Das Spiel wird gespeichert. Mit „Weiterspielen“ geht es an derselben Stelle weiter.";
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

    /** Legt das Spiel vorn im Archiv ab; eine ältere Fassung desselben Spiels wird ersetzt. */
    private void archive(Game g) {
        if (demo) return;
        try {
            storeHistory(g.id, g.toJson());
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
        LinearLayout box = page("history", "Frühere Spiele");
        JSONArray a = history();
        if (a.length() == 0) box.addView(Ui.text(this, "Noch kein beendetes Spiel.", 18, Ui.MUTED, false));
        for (int i = 0; i < a.length(); i++) {
            final Game g;
            try {
                g = Game.fromJson(a.getJSONObject(i));
            } catch (JSONException e) {
                continue;
            }
            LinearLayout panel = Ui.panel(this);
            panel.addView(Ui.text(this, title(g), 18, Ui.GOLD, true));
            panel.addView(Ui.text(this, ranks(Rules.of(g), " · "), 16, Ui.TEXT, false));
            panel.setOnClickListener(v -> {
                old = g;
                showResult();
            });
            box.addView(panel, gap());
        }
        add(box, "Zurück", Ui.PANEL_LIGHT, this::showStart);
    }

    private String ranks(Rules r, String sep) {
        StringBuilder s = new StringBuilder();
        for (Rules.Side p : r.ranking()) {
            if (s.length() > 0) s.append(sep);
            s.append(r.rank(p)).append(". ").append(p.name).append(": ").append(r.score(p));
        }
        return s.toString();
    }

    private String title(Game g) {
        return g.variant.title + " – " + new SimpleDateFormat("dd.MM.yyyy, HH:mm", Locale.GERMANY).format(new Date(g.id)) + " Uhr";
    }

    // ================================================================== Bausteine

    private void toast(String s) {
        Toast.makeText(this, s, Toast.LENGTH_LONG).show();
    }

    private int dp(float v) {
        return Ui.dp(this, v);
    }

    /** Quer mit genug Platz: Eingabe links, Stand rechts. */
    private boolean wide() {
        Configuration c = getResources().getConfiguration();
        return c.screenWidthDp >= 560 && c.screenWidthDp > c.screenHeightDp;
    }

    private LinearLayout.LayoutParams gap() {
        return Ui.margins(Ui.lp(-1, -2), 0, 0, 0, dp(8));
    }

    private LinearLayout.LayoutParams under(int topDp) {
        return Ui.margins(Ui.lp(-1, -2), 0, dp(topDp), 0, 0);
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

    /** Lässt eine Knopfreihe auch auf schmalen Handys in eine Zeile passen. */
    private void shrink(LinearLayout row) {
        for (int i = 0; i < row.getChildCount(); i++) {
            if (!(row.getChildAt(i) instanceof Button)) continue;
            Button b = (Button) row.getChildAt(i);
            b.setMinWidth(0);
            b.setMinimumWidth(0);
            b.setPadding(dp(2), 0, dp(2), 0);
        }
    }

    private View chip(int color) {
        View c = new View(this);
        c.setBackground(Ui.roundStroke(Ui.PLAYER[color % Ui.PLAYER.length], dp(12), dp(1), Ui.MUTED));
        return c;
    }

    private TextView oneLine(TextView t) {
        t.setSingleLine(true);
        t.setEllipsize(TextUtils.TruncateAt.END);
        return t;
    }

    // ================================================================== Start

    private void showStart() {
        old = null;
        LinearLayout box = page("start", null);
        TextView t = Ui.text(this, "🎳 Kegel-Zettel", 36, Ui.GOLD, true);
        t.setGravity(Gravity.CENTER);
        box.addView(t, gap());
        TextView u = Ui.text(this, (Variant.values().length - 1) + " Kegelspiele und ein freier Zettel. Wurf antippen, die App rechnet.", 18, Ui.MUTED, false);
        u.setGravity(Gravity.CENTER);
        box.addView(u, Ui.margins(Ui.lp(-1, -2), 0, 0, 0, dp(16)));
        if (prefs.contains("game")) add(box, "Weiterspielen", Ui.GREEN, this::resumeSaved);
        add(box, "Neues Spiel", Ui.GOLD, () -> {
            if (!prefs.contains("game")) {
                showVariants(false);
                return;
            }
            new AlertDialog.Builder(this).setTitle("Neues Spiel?")
                    .setMessage("Es gibt noch ein angefangenes Spiel. Es wird gelöscht, sobald das neue beginnt.")
                    .setPositiveButton("Neues Spiel", (d, w) -> showVariants(false)).setNegativeButton("Abbrechen", null).show();
        });
        add(box, "WLAN-Spiel beitreten", Ui.BLUE, this::showJoin);
        add(box, "Frühere Spiele", Ui.PANEL_LIGHT, this::showHistory);
        add(box, "Regeln und Hilfe", Ui.PANEL_LIGHT, () -> showRules("start"));
        add(box, Ui.dark ? "☑  Dunkles Design" : "☐  Dunkles Design", Ui.PANEL_LIGHT, () -> {
            Ui.theme(!Ui.dark);
            prefs.edit().putBoolean("dark", Ui.dark).apply();
            root.setBackgroundColor(Ui.BG);
            showStart();
        });
    }

    // ================================================================== Spiel aussuchen

    /** true: nächstes Spiel mit den Spielern des beendeten Spiels. */
    private boolean nextMode;

    private void showVariants(boolean next) {
        nextMode = next;
        LinearLayout box = page("variants", "Welches Spiel?");
        List<String> cats = new ArrayList<>();
        for (Variant v : Variant.values()) if (!cats.contains(v.category)) cats.add(v.category);
        int cols = wide() ? 2 : 1;
        for (String c : cats) {
            box.addView(Ui.text(this, c, 20, Ui.TEXT, true), Ui.margins(Ui.lp(-1, -2), 0, dp(6), 0, dp(6)));
            LinearLayout row = null;
            int n = 0;
            for (Variant v : Variant.values()) {
                if (!v.category.equals(c)) continue;
                if (n % cols == 0) {
                    row = Ui.hbox(this);
                    box.addView(row, gap());
                }
                LinearLayout p = Ui.panel(this);
                p.setPadding(dp(12), dp(10), dp(12), dp(10));
                p.addView(Ui.text(this, v.title, 19, Ui.GOLD, true));
                p.addView(Ui.text(this, v.hint, 15, Ui.MUTED, false));
                p.setOnClickListener(w -> openSetup(v));
                row.addView(p, Ui.margins(new LinearLayout.LayoutParams(0, -2, 1), 0, 0, n % cols < cols - 1 ? dp(8) : 0, 0));
                n++;
            }
            if (n % cols != 0) row.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1));
        }
        add(box, "Zurück", Ui.PANEL_LIGHT, this::onBackPressed);
    }

    // ================================================================== Einstellungen fürs Spiel

    private static class Entry {
        String name;
        int team;

        Entry(String name, int team) {
            this.name = name;
            this.team = team;
        }
    }

    private Variant setupVariant;
    private int[] setupOpts;
    private int setupTeams;
    private boolean setupWifi;
    private List<Entry> setupPlayers;
    private final String[] setupTeamNames = new String[Game.MAX_TEAMS];
    private final List<EditText> nameEdits = new ArrayList<>(), teamEdits = new ArrayList<>();

    private void openSetup(Variant v) {
        setupVariant = v;
        setupOpts = v.defaults();
        String[] saved = prefs.getString("opts_" + v.name(), "").split(",");
        for (int i = 0; i < setupOpts.length && i < saved.length; i++) {
            for (int x : v.opts[i].values) if (saved[i].equals("" + x)) setupOpts[i] = x;
        }
        if (setupPlayers == null) {
            setupPlayers = new ArrayList<>();
            setupTeams = prefs.getInt("teams", 0);
            try {
                JSONArray a = new JSONArray(prefs.getString("players", "[]"));
                for (int i = 0; i < a.length(); i++) setupPlayers.add(new Entry(a.getJSONArray(i).getString(0), a.getJSONArray(i).getInt(1)));
            } catch (JSONException ignored) {
            }
            while (setupPlayers.size() < 2) setupPlayers.add(new Entry("", setupPlayers.size()));
            for (int i = 0; i < setupTeamNames.length; i++) setupTeamNames[i] = prefs.getString("team" + i, "");
        }
        if (nextMode) setupTeams = game().teams;
        showSetup();
    }

    private void showSetup() {
        int y = "setup".equals(screen) ? scroll.getScrollY() : 0;
        LinearLayout box = page("setup", setupVariant.title);
        nameEdits.clear();
        teamEdits.clear();
        LinearLayout p = Ui.panel(this);
        box.addView(p, gap());
        p.addView(Ui.text(this, setupVariant.rules, 16, Ui.TEXT, false));
        for (int i = 0; i < setupVariant.opts.length; i++) {
            final int ii = i;
            Variant.Opt o = setupVariant.opts[i];
            p.addView(Ui.text(this, o.label, 18, Ui.TEXT, true), under(12));
            LinearLayout row = Ui.hbox(this);
            for (int k = 0; k < o.values.length; k++) {
                final int val = o.values[k];
                row.addView(small(o.names[k], setupOpts[i] == val ? Ui.GOLD : Ui.PANEL_LIGHT, () -> {
                    keepSetup();
                    setupOpts[ii] = val;
                    showSetup();
                }), part(1, k < o.values.length - 1 ? 4 : 0));
            }
            shrink(row);
            p.addView(row, under(6));
        }

        p = Ui.panel(this);
        box.addView(p, gap());
        p.addView(Ui.text(this, "Wer spielt gegen wen?", 18, Ui.TEXT, true));
        LinearLayout row = Ui.hbox(this);
        String[] modes = {"Einzeln", "2 Teams", "3 Teams", "4 Teams"};
        for (int i = 0; i < modes.length; i++) {
            final int t = i == 0 ? 0 : i + 1;
            row.addView(small(modes[i], setupTeams == t ? Ui.GOLD : Ui.PANEL_LIGHT, () -> {
                keepSetup();
                setupTeams = t;
                if (t > 0) for (int k = 0; k < setupPlayers.size(); k++) if (setupPlayers.get(k).team >= t) setupPlayers.get(k).team = k % t;
                showSetup();
            }), part(1, i < modes.length - 1 ? 4 : 0));
        }
        shrink(row);
        p.addView(row, under(6));
        if (setupTeams > 0 && !setupVariant.ordered) {
            p.addView(Ui.text(this, "Sind die Teams verschieden groß, zählt der Durchschnitt je Spieler.", 15, Ui.MUTED, false), under(4));
        }
        if (nextMode) {
            List<String> n = new ArrayList<>();
            for (Game.Player q : game().players) n.add(q.name);
            p.addView(Ui.text(this, "Es spielen: " + TextUtils.join(", ", n) + ". Ändern geht nach dem Start über „Spieler“, solange noch niemand geworfen hat.",
                    15, Ui.MUTED, false), under(10));
        } else {
            setupPlayers(box);
        }

        // Knöpfe bleiben unten stehen, damit man sie auch ohne Rollen findet
        final ScrollView sv = scroll;
        root.removeAllViews();
        LinearLayout all = Ui.vbox(this);
        all.addView(sv, new LinearLayout.LayoutParams(-1, 0, 1));
        LinearLayout foot = Ui.hbox(this);
        Button back = Ui.button(this, "Zurück", Ui.PANEL_LIGHT);
        back.setOnClickListener(v -> onBackPressed());
        foot.addView(back, part(1, 8));
        Button start = Ui.button(this, "Los geht’s!", Ui.GREEN);
        start.setOnClickListener(v -> startGame());
        foot.addView(start, part(2, 0));
        all.addView(foot, Ui.margins(Ui.lp(-1, -2), dp(14), dp(6), dp(14), dp(8)));
        root.addView(all);
        sv.post(() -> sv.scrollTo(0, y));
    }

    private void setupPlayers(LinearLayout box) {
        LinearLayout p = Ui.panel(this);
        box.addView(p, gap());
        p.addView(Ui.text(this, setupPlayers.size() + " Spieler" + (setupWifi ? " an DIESEM Gerät" : ""), 18, Ui.TEXT, true));
        for (int i = 0; i < setupPlayers.size(); i++) {
            final int ii = i;
            Entry en = setupPlayers.get(i);
            LinearLayout r = Ui.hbox(this);
            r.addView(chip(setupTeams == 0 ? i : en.team), Ui.margins(Ui.lp(dp(22), dp(22)), 0, 0, dp(8), 0));
            EditText e = Ui.edit(this, en.name, "Name von Spieler " + (i + 1));
            nameEdits.add(e);
            r.addView(e, new LinearLayout.LayoutParams(0, -2, 1));
            if (setupTeams > 0) {
                r.addView(small("Team " + (en.team + 1), Ui.PANEL_LIGHT, () -> {
                    keepSetup();
                    setupPlayers.get(ii).team = (setupPlayers.get(ii).team + 1) % setupTeams;
                    showSetup();
                }), Ui.margins(Ui.lp(-2, -2), dp(6), 0, 0, 0));
            }
            Button del = small("✕", Ui.PANEL_LIGHT, () -> {
                keepSetup();
                setupPlayers.remove(ii);
                showSetup();
            });
            del.setEnabled(setupPlayers.size() > 1);
            r.addView(del, Ui.margins(Ui.lp(dp(48), -2), dp(6), 0, 0, 0));
            p.addView(r, under(6));
        }
        LinearLayout row = Ui.hbox(this);
        if (setupPlayers.size() < Game.MAX_PLAYERS) {
            row.addView(small("+ Spieler", Ui.BLUE, () -> {
                keepSetup();
                setupPlayers.add(new Entry("", setupTeams > 0 ? setupPlayers.size() % setupTeams : 0));
                showSetup();
                scroll.post(() -> scroll.scrollBy(0, dp(56)));
            }), part(1, setupTeams > 0 ? 6 : 0));
        }
        if (setupTeams > 0) {
            row.addView(small("Teams auslosen", Ui.BLUE, () -> {
                keepSetup();
                List<Integer> order = new ArrayList<>();
                for (int i = 0; i < setupPlayers.size(); i++) order.add(i);
                Collections.shuffle(order);
                for (int i = 0; i < order.size(); i++) setupPlayers.get(order.get(i)).team = i % setupTeams;
                showSetup();
            }), part(1, 0));
        }
        p.addView(row, under(8));
        if (setupTeams > 0) {
            p.addView(Ui.text(this, "Namen der Teams", 18, Ui.TEXT, true), under(12));
            for (int i = 0; i < setupTeams; i++) {
                LinearLayout r = Ui.hbox(this);
                r.addView(chip(i), Ui.margins(Ui.lp(dp(22), dp(22)), 0, 0, dp(8), 0));
                EditText e = Ui.edit(this, setupTeamNames[i], "Team " + (i + 1));
                teamEdits.add(e);
                r.addView(e, new LinearLayout.LayoutParams(0, -2, 1));
                p.addView(r, under(6));
            }
        }

        p = Ui.panel(this);
        box.addView(p, gap());
        p.addView(Ui.text(this, "Wer schreibt auf?", 18, Ui.TEXT, true));
        row = Ui.hbox(this);
        for (int i = 0; i < 2; i++) {
            final boolean wifi = i == 1;
            row.addView(small(wifi ? "Mehrere Geräte (WLAN)" : "Nur dieses Gerät", setupWifi == wifi ? Ui.GOLD : Ui.PANEL_LIGHT, () -> {
                keepSetup();
                setupWifi = wifi;
                showSetup();
            }), part(1, i == 0 ? 6 : 0));
        }
        shrink(row);
        p.addView(row, under(6));
        if (setupWifi) {
            p.addView(Ui.text(this, "Die anderen tippen auf ihrem Gerät auf „WLAN-Spiel beitreten“, mit eigenen Spielern oder nur zum Mitschreiben."
                    + (setupVariant.ordered ? " Bei diesem Spiel wird reihum geworfen: Neue Spieler müssen vor dem ersten Wurf da sein." : ""),
                    15, Ui.MUTED, false), under(4));
        }
    }

    private void keepSetup() {
        for (int i = 0; i < nameEdits.size() && i < setupPlayers.size(); i++) setupPlayers.get(i).name = nameEdits.get(i).getText().toString();
        for (int i = 0; i < teamEdits.size(); i++) setupTeamNames[i] = teamEdits.get(i).getText().toString();
        nameEdits.clear();
        teamEdits.clear();
    }

    private void startGame() {
        keepSetup();
        List<String> o = new ArrayList<>();
        for (int x : setupOpts) o.add("" + x);
        SharedPreferences.Editor ed = prefs.edit().putString("opts_" + setupVariant.name(), TextUtils.join(",", o));
        long id = System.currentTimeMillis();
        Game g;
        if (nextMode) {
            g = game().next(id, setupVariant, setupOpts, setupTeams);
        } else {
            g = new Game(id, setupVariant, setupOpts, setupTeams);
            JSONArray a = new JSONArray();
            for (int i = 0; i < setupTeams; i++) {
                if (!setupTeamNames[i].trim().isEmpty()) g.teamNames[i] = setupTeamNames[i].trim();
                ed.putString("team" + i, setupTeamNames[i]);
            }
            for (int i = 0; i < setupPlayers.size(); i++) {
                Entry e = setupPlayers.get(i);
                a.put(new JSONArray().put(e.name).put(e.team));
                g.add(e.name.trim().isEmpty() ? "Spieler " + (i + 1) : e.name, device, e.team);
            }
            ed.putString("players", a.toString()).putInt("teams", setupTeams);
        }
        ed.apply();
        int sides = Rules.of(g).sides.size(), min = Math.max(setupVariant.minSides, setupTeams > 0 ? 2 : 1);
        // Bei mehreren Geräten kommen die Gegner vielleicht erst noch dazu
        if (sides < min && (nextMode || !setupWifi)) {
            showSetup();
            toast(setupTeams > 0 ? "In mindestens zwei Teams muss jemand sein." : "Für dieses Spiel braucht es mindestens zwei Spieler.");
            return;
        }
        if (nextMode && session != null) {
            session.next(g);
        } else if (!nextMode && setupWifi) {
            host(g);
        } else {
            local = g;
            save();
            openGame(g);
        }
    }

    private void host(Game g) {
        try {
            session = Session.host(g, device, poster, Connection.PORT);
        } catch (IOException e) {
            toast("Das WLAN-Teilen klappt gerade nicht. Das Spiel läuft nur auf diesem Gerät.");
            local = g;
            save();
            openGame(g);
            return;
        }
        session.setListener(this);
        nsd.register("Kegeln – " + g.players.get(0).name, session.port());
        save();
        openGame(g);
    }

    // ================================================================== Würfe eintragen

    /** Nächster Spieler bei freier Reihenfolge: wer die wenigsten Durchgänge hat, von „after“ aus der Reihe nach. 0 = alle fertig. */
    private int pick(Rules r, int after, boolean ownFirst) {
        List<Game.Player> l = r.g.players;
        boolean own = false;
        if (ownFirst) for (Game.Player p : l) if (p.dev.equals(device) && r.canThrow(p.id)) own = true;
        int start = 0, best = 0, bestN = Integer.MAX_VALUE;
        for (int i = 0; i < l.size(); i++) if (l.get(i).id == after) start = i + 1;
        for (int k = 0; k < l.size(); k++) {
            Game.Player p = l.get((start + k) % l.size());
            if (!r.canThrow(p.id) || (own && !p.dev.equals(device))) continue;
            int n = ((RoundRules) r).finished(p.id);
            if (n < bestN) {
                best = p.id;
                bestN = n;
            }
        }
        return best;
    }

    private void showPlay() {
        Game g = game();
        Rules r = Rules.of(g);
        int turn = r.turn();
        if (!g.variant.ordered) {
            if (g.player(active) == null || !r.canThrow(active)) active = pick(r, active, session != null);
            turn = active;
        }
        String key = g.id + "/" + turn + "/" + g.expected(turn);
        if (!key.equals(pendingKey)) {
            pendingKey = key;
            pendingV = -1;
            typed = "";
        }
        screen = "play";
        root.removeAllViews();
        LinearLayout all = Ui.vbox(this);
        all.setPadding(dp(8), dp(8), dp(8), dp(8));
        root.addView(all);

        LinearLayout top = Ui.hbox(this);
        top.addView(oneLine(Ui.text(this, g.variant.title, 22, Ui.GOLD, true)), new LinearLayout.LayoutParams(0, -2, 1));
        LinearLayout tools = wide() ? top : Ui.hbox(this);
        tools.addView(small("Zettel", Ui.PANEL_LIGHT, this::showTable), toolLp());
        tools.addView(small("Spieler", Ui.PANEL_LIGHT, this::showPlayers), toolLp());
        tools.addView(small("Regeln", Ui.PANEL_LIGHT, () -> showRules("play")), toolLp());
        tools.addView(small("Start", Ui.PANEL_LIGHT, this::leave), toolLp());
        all.addView(top);
        if (!wide()) {
            shrink(tools);
            all.addView(tools, under(4));
        }
        String net = netInfo();
        if (net != null) all.addView(Ui.text(this, net, 14, session.isConnected() ? Ui.MUTED : Ui.RED, false), Ui.margins(Ui.lp(-1, -2), dp(4), dp(4), 0, 0));

        LinearLayout input = Ui.panel(this);
        input.setPadding(dp(10), dp(8), dp(10), dp(8));
        if (r.complete()) inputDone(input, r);
        else if (r.sides.size() < g.variant.minSides) input.addView(Ui.text(this, "Warte auf Mitspieler. Es braucht mindestens zwei Seiten.", 18, Ui.TEXT, true));
        else input(input, g, r, turn);
        if (pendingV < 0) undo(input, g);

        LinearLayout list = Ui.vbox(this);
        View current = null;
        for (Rules.Side s : r.sides) {
            View row = sideRow(g, r, s, turn);
            if (r.sideOf(turn) == s) current = row;
            list.addView(row, Ui.margins(Ui.lp(-1, -2), 0, 0, 0, dp(6)));
        }
        scroll = new ScrollView(this);
        scroll.addView(list);
        if (wide()) {
            LinearLayout cols = new LinearLayout(this);
            ScrollView left = new ScrollView(this);
            left.addView(input);
            cols.addView(left, Ui.margins(new LinearLayout.LayoutParams(0, -1, 1), 0, 0, dp(8), 0));
            cols.addView(scroll, new LinearLayout.LayoutParams(0, -1, 1));
            all.addView(cols, Ui.margins(new LinearLayout.LayoutParams(-1, 0, 1), 0, dp(8), 0, 0));
        } else {
            all.addView(input, under(6));
            all.addView(scroll, Ui.margins(new LinearLayout.LayoutParams(-1, 0, 1), 0, dp(6), 0, 0));
        }
        final ScrollView sv = scroll;
        final View cur = current;
        if (cur != null) sv.post(() -> sv.scrollTo(0, Math.max(0, cur.getTop())));
    }

    private LinearLayout.LayoutParams toolLp() {
        return wide() ? Ui.margins(Ui.lp(-2, -2), dp(6), 0, 0, 0) : part(1, 4);
    }

    private String netInfo() {
        if (session == null) return null;
        if (!session.isHost) {
            if (session.isConnected()) return "Verbunden mit dem Gastgeber.";
            return session.wasRejected() ? session.status() : "Keine Verbindung. Die App verbindet sich von selbst neu.";
        }
        String ip = NsdHelper.localIp();
        int n = session.connected();
        return "Beitreten: „WLAN-Spiel beitreten“" + (ip == null ? " (gerade kein WLAN)" : ", Adresse " + ip)
                + " · " + (n == 0 ? "noch kein anderes Gerät" : n == 1 ? "1 anderes Gerät verbunden" : n + " andere Geräte verbunden");
    }

    private void inputDone(LinearLayout box, Rules r) {
        List<String> win = new ArrayList<>();
        for (Rules.Side s : r.sides) if (r.rank(s) == 1) win.add(s.name);
        TextView t = Ui.text(this, "🏆 " + TextUtils.join(" und ", win), 26, Ui.GOLD, true);
        t.setGravity(Gravity.CENTER);
        box.addView(t, under(8));
        TextView u = Ui.text(this, isClient() ? "Fertig! Der Gastgeber beendet das Spiel." : "Fertig! Stimmt alles? Dann das Spiel beenden.", 17, Ui.TEXT, false);
        u.setGravity(Gravity.CENTER);
        box.addView(u, under(6));
        if (!isClient()) {
            Button b = Ui.button(this, "Spiel beenden", Ui.GREEN);
            b.setOnClickListener(v -> finish(true));
            box.addView(b, under(12));
        }
    }

    private void input(LinearLayout box, Game g, Rules r, int pid) {
        Rules.Side side = r.sideOf(pid);
        LinearLayout head = Ui.hbox(this);
        head.addView(chip(side.color), Ui.margins(Ui.lp(dp(22), dp(22)), 0, 0, dp(8), 0));
        head.addView(oneLine(Ui.text(this, g.player(pid).name + (g.teams > 0 ? " (" + side.name + ")" : ""), 24, Ui.TEXT, true)), new LinearLayout.LayoutParams(0, -2, 1));
        box.addView(head);
        box.addView(Ui.text(this, r.hint(pid), 16, Ui.MUTED, false), Ui.margins(Ui.lp(-1, -2), 0, dp(2), 0, dp(6)));
        if (g.variant == Variant.FREI) {
            pointPad(box, pid);
            return;
        }
        if (pendingV >= 0) {
            box.addView(Ui.text(this, "Wurf: " + name(pendingV) + ". " + ask(g.variant), 20, Ui.TEXT, true), Ui.margins(Ui.lp(-1, -2), 0, 0, 0, dp(6)));
            LinearLayout row = null;
            List<Rules.Choice> c = r.choices(pid, pendingV);
            int cols = c.size() > 6 ? 5 : c.size() > 3 ? 2 : 1;
            for (int i = 0; i < c.size(); i++) {
                if (i % cols == 0) {
                    row = Ui.hbox(this);
                    box.addView(row, Ui.margins(Ui.lp(-1, -2), 0, 0, 0, dp(6)));
                }
                Rules.Choice k = c.get(i);
                Button b = small(k.label, Ui.BLUE, () -> enter(pid, pendingV, k.x));
                b.setMinHeight(dp(52));
                row.addView(b, part(1, i % cols < cols - 1 ? 6 : 0));
            }
            for (int i = c.size(); i % cols != 0; i++) row.addView(new View(this), part(1, 0));
            box.addView(small("Doch ein anderer Wurf", Ui.PANEL_LIGHT, () -> {
                pendingV = -1;
                showPlay();
            }), under(2));
            return;
        }
        int st = r.standing(pid);
        int[] keys = {1, 2, 3, 4, 5, 6, 7, 8, 9, 0, Game.KRANZ, Game.PUDEL};
        LinearLayout row = null;
        for (int i = 0; i < keys.length; i++) {
            if (i % 3 == 0) {
                row = Ui.hbox(this);
                box.addView(row, Ui.margins(Ui.lp(-1, -2), 0, 0, 0, dp(6)));
            }
            final int v = keys[i];
            Button b = small(v == Game.KRANZ ? "Kranz" : v == Game.PUDEL ? "Pudel" : "" + v,
                    v == 9 || v == Game.KRANZ ? Ui.ACE : v == Game.PUDEL ? Ui.RED : v == 0 ? Ui.PANEL_LIGHT : Ui.BLUE, () -> {
                if (r.choices(pid, v) == null) {
                    enter(pid, v, 0);
                } else {
                    pendingV = v;
                    showPlay();
                }
            });
            b.setContentDescription("Wurf " + name(v));
            b.setTextSize(v <= 9 ? 26 : 19);
            b.setMinHeight(dp(52));
            b.setEnabled(v > 9 ? v == Game.PUDEL || st == 9 : v <= st);
            row.addView(b, part(1, i % 3 < 2 ? 6 : 0));
        }
    }

    private static String ask(Variant v) {
        return v == Variant.HAUSNR_GROSS || v == Variant.HAUSNR_KLEIN ? "An welche Stelle?" : v == Variant.SIEBENER ? "Zu welcher Zielzahl?" : "Joker! Welche Zahl?";
    }

    private static String name(int v) {
        return v == Game.KRANZ ? "Kranz" : v == Game.PUDEL ? "Pudel" : "" + v;
    }

    /** Ziffernfeld fürs eigene Spiel, damit keine Bildschirmtastatur aufgeht. */
    private void pointPad(LinearLayout box, int pid) {
        TextView t = Ui.text(this, typed.isEmpty() ? "Punkte eintippen" : typed.replace('-', '−'), 26, typed.isEmpty() ? Ui.MUTED : Ui.TEXT, true);
        t.setGravity(Gravity.CENTER);
        box.addView(t, Ui.margins(Ui.lp(-1, -2), 0, 0, 0, dp(6)));
        String[] keys = {"1", "2", "3", "4", "5", "6", "7", "8", "9", "+/−", "0", "⌫"};
        LinearLayout row = null;
        for (int i = 0; i < keys.length; i++) {
            if (i % 3 == 0) {
                row = Ui.hbox(this);
                box.addView(row, Ui.margins(Ui.lp(-1, -2), 0, 0, 0, dp(6)));
            }
            final int k = i;
            row.addView(small(keys[i], i < 9 || i == 10 ? Ui.BLUE : Ui.PANEL_LIGHT, () -> {
                if (k == 9) typed = typed.startsWith("-") ? typed.substring(1) : "-" + typed;
                else if (k == 11) typed = typed.isEmpty() ? "" : typed.substring(0, typed.length() - 1);
                else if (typed.replace("-", "").length() < 4) typed += keys[k];
                showPlay();
            }), part(1, i % 3 < 2 ? 6 : 0));
        }
        Button b = small("Eintragen", Ui.GREEN, () -> enter(pid, Game.POINTS, Integer.parseInt(typed)));
        b.setEnabled(!typed.replace("-", "").isEmpty());
        box.addView(b);
    }

    private String prefix() {
        return device.substring(0, 8) + "-";
    }

    private void enter(int pid, int v, int x) {
        try {
            Game g = game();
            pendingV = -1;
            // Schon vor dem Neuzeichnen weiterschalten, wenn der Durchgang mit diesem Wurf zu Ende geht
            Game after = g.copy();
            JSONObject o = g.opAdd(prefix() + Long.toString(System.nanoTime(), 36), pid, v, x);
            if (!g.variant.ordered && after.apply(o) == null) {
                Rules r = Rules.of(after);
                if (!((RoundRules) r).midRound(pid)) {
                    int n = pick(r, pid, session != null);
                    if (n != 0) active = n;
                }
            }
            if (!op(o)) showPlay();
        } catch (JSONException ignored) {
        }
    }

    /** Knopf für den letzten Wurf: reihum der allerletzte, sonst der letzte, der an diesem Gerät eingetragen wurde. */
    private void undo(LinearLayout box, Game g) {
        Game.Throw last = null;
        for (Game.Throw t : g.log) if (session == null || g.variant.ordered || t.uid.startsWith(prefix())) last = t;
        if (last == null) return;
        final Game.Throw t = last;
        box.addView(small("↶ Zurücknehmen: " + g.player(t.pid).name + ", " + (t.v == Game.POINTS ? t.text() : name(t.v)), Ui.PANEL_LIGHT, () -> {
            try {
                if (op(Game.opDelete(t.uid))) {
                    active = t.pid;
                    showPlay();
                }
            } catch (JSONException ignored) {
            }
        }), under(4));
    }

    private View sideRow(Game g, Rules r, Rules.Side s, int turn) {
        boolean on = r.sideOf(turn) == s && !r.complete();
        LinearLayout panel = Ui.panel(this);
        panel.setPadding(dp(10), dp(6), dp(10), dp(6));
        if (on) panel.setBackground(Ui.roundStroke(Ui.PANEL, dp(14), dp(3), Ui.GOLD));
        LinearLayout head = Ui.hbox(this);
        head.addView(chip(s.color), Ui.margins(Ui.lp(dp(18), dp(18)), 0, 0, dp(8), 0));
        LinearLayout mid = Ui.vbox(this);
        mid.addView(oneLine(Ui.text(this, s.name, 19, Ui.TEXT, true)));
        String d = r.detail(s);
        if (!d.isEmpty()) mid.addView(Ui.text(this, d, 14, Ui.MUTED, false));
        head.addView(mid, new LinearLayout.LayoutParams(0, -2, 1));
        if (SideView.has(r)) head.addView(new SideView(this, r, s), Ui.margins(Ui.lp(-2, -2), dp(6), 0, dp(4), 0));
        TextView sum = Ui.text(this, r.score(s), 24, Ui.GOLD, true);
        sum.setContentDescription("Stand " + s.name + ": " + r.score(s));
        head.addView(sum, Ui.margins(Ui.lp(-2, -2), dp(6), 0, 0, 0));
        panel.addView(head);
        if (g.variant.ordered) return panel;
        // Freie Reihenfolge: antippen, wer als Nächster wirft
        if (s.members.size() == 1) {
            if (r.canThrow(s.members.get(0).id)) panel.setOnClickListener(v -> activate(s.members.get(0).id));
        } else {
            LinearLayout row = null;
            for (int i = 0; i < s.members.size(); i++) {
                if (i % 3 == 0) {
                    row = Ui.hbox(this);
                    panel.addView(row, under(4));
                }
                Game.Player p = s.members.get(i);
                Button b = small(p.name, p.id == turn ? Ui.GOLD : Ui.PANEL_LIGHT, () -> activate(p.id));
                b.setMaxLines(1);
                b.setEllipsize(TextUtils.TruncateAt.END);
                b.setEnabled(r.canThrow(p.id));
                row.addView(b, part(1, 4));
            }
            for (int i = s.members.size(); i % 3 != 0; i++) row.addView(new View(this), part(1, 4));
            shrink(row);
        }
        return panel;
    }

    private void activate(int pid) {
        active = pid;
        showPlay();
    }

    // ------------------------------------------------------------------ Spieler ändern

    private void showPlayers() {
        if (isClient()) {
            toast("Spieler ändern und das Spiel beenden kann nur der Gastgeber.");
            return;
        }
        Game g = game();
        List<String> items = new ArrayList<>();
        List<Runnable> acts = new ArrayList<>();
        for (Game.Player p : g.players) {
            items.add(p.name + (g.teams > 0 ? "  (" + g.teamNames[p.team] + ")" : ""));
            acts.add(() -> editPlayer(p));
        }
        if (g.players.size() < Game.MAX_PLAYERS && !g.rosterFixed()) {
            items.add("+ Spieler dazunehmen");
            acts.add(() -> editPlayer(null));
        }
        if (g.teams > 0 && !g.rosterFixed()) {
            items.add("🎲 Teams auslosen");
            acts.add(() -> change(() -> {
                List<Game.Player> l = new ArrayList<>(master().players);
                Collections.shuffle(l);
                for (int i = 0; i < l.size(); i++) master().setTeam(l.get(i).id, i % master().teams);
            }));
        }
        new AlertDialog.Builder(this).setTitle(g.rosterFixed() ? "Namen ändern (Spieler wechseln geht erst beim nächsten Spiel)" : "Spieler antippen zum Ändern")
                .setItems(items.toArray(new String[0]), (d, w) -> acts.get(w).run())
                .setNeutralButton("Spiel beenden", (d, w) -> {
                    if (Rules.of(g).complete()) finish(true);
                    else new AlertDialog.Builder(this).setTitle("Spiel jetzt beenden?").setMessage("Es ist noch nicht zu Ende. Gewertet wird der Stand von jetzt.")
                            .setPositiveButton("Beenden", (d2, w2) -> finish(true)).setNegativeButton("Abbrechen", null).show();
                })
                .setNegativeButton("Schließen", null).show();
    }

    private void editPlayer(Game.Player p) {
        Game g = game();
        EditText e = Ui.edit(this, p == null ? "" : p.name, "Name");
        LinearLayout f = Ui.vbox(this);
        f.setPadding(dp(20), dp(10), dp(20), 0);
        f.addView(e);
        final int[] team = {p == null ? -1 : p.team};
        if (p != null && g.teams > 0 && !g.rosterFixed()) {
            LinearLayout row = Ui.hbox(this);
            Button b = Ui.smallButton(this, g.teamNames[p.team], Ui.BLUE);
            b.setOnClickListener(v -> {
                team[0] = (team[0] + 1) % g.teams;
                b.setText(g.teamNames[team[0]]);
            });
            row.addView(b, part(1, 0));
            f.addView(row, under(8));
        }
        AlertDialog.Builder b = new AlertDialog.Builder(this).setTitle(p == null ? "Neuer Spieler" : "Spieler ändern").setView(f)
                .setPositiveButton("Speichern", (d, w) -> {
                    String n = e.getText().toString();
                    change(() -> {
                        if (p == null) {
                            master().add(n, device, -1);
                        } else {
                            master().rename(p.id, n);
                            master().setTeam(p.id, team[0]);
                        }
                    });
                }).setNegativeButton("Abbrechen", null);
        if (p != null && g.players.size() > 1 && !g.rosterFixed()) {
            b.setNeutralButton("Vom Zettel nehmen", (d, w) -> new AlertDialog.Builder(this).setTitle(p.name + " vom Zettel nehmen?")
                    .setMessage("Alle Würfe von " + p.name + " werden gelöscht.")
                    .setPositiveButton("Löschen", (d2, w2) -> change(() -> master().remove(p.id)))
                    .setNegativeButton("Abbrechen", null).show());
        }
        b.show();
    }

    // ================================================================== Zettel

    private void showTable() {
        Game g = shown();
        Rules r = Rules.of(g);
        int y = "table".equals(screen) ? scroll.getScrollY() : 0;
        boolean live = old == null && !g.done;
        screen = "table";
        root.removeAllViews();
        LinearLayout all = Ui.vbox(this);
        all.setPadding(dp(8), dp(8), dp(8), dp(8));
        LinearLayout top = Ui.hbox(this);
        top.addView(Ui.text(this, live ? "Zum Verbessern einen Wurf antippen. K = Kranz, P = Pudel" : title(g), 16, Ui.TEXT, true), new LinearLayout.LayoutParams(0, -2, 1));
        top.addView(small("Zurück", Ui.PANEL_LIGHT, this::onBackPressed), Ui.lp(dp(110), -2));
        all.addView(top);
        LinearLayout list = Ui.vbox(this);
        if (r instanceof RoundRules) tableRounds(list, g, (RoundRules) r, live);
        else tableNotes(list, g, r, live);
        scroll = new ScrollView(this);
        scroll.addView(list);
        all.addView(scroll, Ui.margins(new LinearLayout.LayoutParams(-1, 0, 1), 0, dp(8), 0, 0));
        root.addView(all);
        final ScrollView sv = scroll;
        sv.post(() -> sv.scrollTo(0, y));
    }

    private void tableRounds(LinearLayout list, Game g, RoundRules r, boolean live) {
        boolean longRounds = r.size > 5 || r.size == 0;
        int cols = longRounds ? 1 : wide() ? 5 : 3;
        for (Game.Player p : g.players) {
            LinearLayout panel = Ui.panel(this);
            panel.setPadding(dp(10), dp(8), dp(10), dp(4));
            Rules.Side s = r.sideOf(p.id);
            LinearLayout head = Ui.hbox(this);
            head.addView(chip(s.color), Ui.margins(Ui.lp(dp(18), dp(18)), 0, 0, dp(8), 0));
            head.addView(oneLine(Ui.text(this, p.name + (g.teams > 0 ? " (" + s.name + ")" : ""), 19, Ui.TEXT, true)), new LinearLayout.LayoutParams(0, -2, 1));
            head.addView(Ui.text(this, "" + r.total(p.id), 21, Ui.GOLD, true));
            panel.addView(head);
            List<List<Game.Throw>> rounds = r.roundsOf(p.id);
            LinearLayout row = null;
            for (int i = 0; i < rounds.size(); i++) {
                if (i % cols == 0) {
                    row = Ui.hbox(this);
                    panel.addView(row, Ui.margins(Ui.lp(-1, -2), 0, dp(6), 0, 0));
                }
                List<Game.Throw> ts = rounds.get(i);
                LinearLayout cell = Ui.vbox(this);
                cell.setBackground(Ui.round(Ui.PANEL_LIGHT, dp(8)));
                cell.setPadding(dp(8), dp(5), dp(8), dp(5));
                String text = RoundRules.texts(ts), res = r.roundText(ts, i);
                cell.addView(Ui.text(this, r.roundTitle(i) + (text.equals(res) ? "" : ":  " + text), 15, Ui.MUTED, false));
                cell.addView(Ui.text(this, res, 18, Ui.TEXT, true));
                if (live) {
                    cell.setOnClickListener(v -> {
                        if (ts.size() == 1) {
                            editThrow(ts.get(0));
                            return;
                        }
                        String[] items = new String[ts.size()];
                        for (int k = 0; k < items.length; k++) items[k] = (k + 1) + ". Wurf: " + name(ts.get(k).v);
                        new AlertDialog.Builder(this).setTitle(p.name + ", welchen Wurf verbessern?").setItems(items, (d, w) -> editThrow(ts.get(w)))
                                .setNegativeButton("Abbrechen", null).show();
                    });
                }
                row.addView(cell, Ui.margins(new LinearLayout.LayoutParams(0, -2, 1), 0, 0, i % cols < cols - 1 ? dp(6) : 0, 0));
            }
            for (int i = rounds.size(); i % cols != 0; i++) row.addView(new View(this), Ui.margins(new LinearLayout.LayoutParams(0, 1, 1), 0, 0, (i + 1) % cols != 0 ? dp(6) : 0, 0));
            panel.addView(Ui.spacer(this, 4));
            list.addView(panel, gap());
        }
    }

    private void tableNotes(LinearLayout list, Game g, Rules r, boolean live) {
        if (r.notes.isEmpty()) list.addView(Ui.text(this, "Noch kein Wurf eingetragen.", 18, Ui.MUTED, false));
        for (int i = r.notes.size() - 1; i >= 0; i--) {
            Rules.Note n = r.notes.get(i);
            LinearLayout row = Ui.hbox(this);
            row.setBackground(Ui.round(Ui.PANEL, dp(8)));
            row.setPadding(dp(10), dp(8), dp(10), dp(8));
            row.addView(Ui.text(this, (i + 1) + ".", 15, Ui.MUTED, false), Ui.lp(dp(44), -2));
            row.addView(chip(r.sideOf(n.t.pid).color), Ui.margins(Ui.lp(dp(16), dp(16)), 0, 0, dp(8), 0));
            row.addView(oneLine(Ui.text(this, g.player(n.t.pid).name, 18, Ui.TEXT, true)), new LinearLayout.LayoutParams(0, -2, 2));
            row.addView(Ui.text(this, name(n.t.v), 20, Ui.GOLD, true), new LinearLayout.LayoutParams(0, -2, 1));
            row.addView(Ui.text(this, n.text, 16, Ui.TEXT, false), new LinearLayout.LayoutParams(0, -2, 4));
            if (live) row.setOnClickListener(v -> editThrow(n.t));
            list.addView(row, Ui.margins(Ui.lp(-1, -2), 0, 0, 0, dp(4)));
        }
    }

    private void editThrow(Game.Throw t) {
        Game g = game();
        Game.Player p = g.player(t.pid);
        if (t.v == Game.POINTS) {
            EditText e = Ui.edit(this, "" + t.x, "Punkte");
            e.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_SIGNED);
            FrameLayout f = new FrameLayout(this);
            f.setPadding(dp(20), dp(10), dp(20), 0);
            f.addView(e);
            new AlertDialog.Builder(this).setTitle(p.name + ": Punkte ändern").setView(f)
                    .setPositiveButton("Speichern", (d, w) -> {
                        try {
                            edit(t, Game.POINTS, Integer.parseInt(e.getText().toString().trim()));
                        } catch (NumberFormatException ex) {
                            toast("Bitte eine Zahl eintippen.");
                        }
                    }).setNeutralButton("Löschen", (d, w) -> delete(t)).setNegativeButton("Abbrechen", null).show();
            return;
        }
        Rules r = Rules.of(g.before(t));
        int st = r.standing(t.pid);
        List<String> items = new ArrayList<>();
        List<Integer> vals = new ArrayList<>();
        for (int v = 0; v <= Game.PUDEL; v++) {
            if ((v <= 9 && v > st) || (v == Game.KRANZ && st < 9)) continue;
            items.add(name(v) + (v == t.v ? "   (steht jetzt da)" : ""));
            vals.add(v);
        }
        items.add("Wurf löschen");
        new AlertDialog.Builder(this).setTitle(p.name + ": Wurf verbessern").setItems(items.toArray(new String[0]), (d, w) -> {
            if (w == vals.size()) {
                delete(t);
                return;
            }
            int v = vals.get(w);
            List<Rules.Choice> c = r.choices(t.pid, v);
            if (c == null) {
                edit(t, v, 0);
                return;
            }
            String[] l = new String[c.size()];
            for (int i = 0; i < l.length; i++) l[i] = c.get(i).label;
            new AlertDialog.Builder(this).setTitle(ask(g.variant)).setItems(l, (d2, w2) -> edit(t, v, c.get(w2).x)).setNegativeButton("Abbrechen", null).show();
        }).setNegativeButton("Abbrechen", null).show();
    }

    private void edit(Game.Throw t, int v, int x) {
        try {
            op(Game.opEdit(t.uid, v, x));
        } catch (JSONException ignored) {
        }
    }

    private void delete(Game.Throw t) {
        try {
            op(Game.opDelete(t.uid));
        } catch (JSONException ignored) {
        }
    }

    // ================================================================== Rangliste

    private void showResult() {
        Game g = shown();
        Rules r = Rules.of(g);
        LinearLayout box = page("result", old != null ? title(g) : "🏆 " + g.variant.title);
        for (Rules.Side s : r.ranking()) {
            int place = r.rank(s);
            LinearLayout panel = Ui.panel(this);
            panel.setOrientation(LinearLayout.HORIZONTAL);
            panel.setGravity(Gravity.CENTER_VERTICAL);
            TextView t = Ui.text(this, place + ".", 24, place <= 3 ? Color.BLACK : Ui.TEXT, true);
            t.setGravity(Gravity.CENTER);
            int[] medal = {Ui.ACE, Color.parseColor("#C4C8CE"), Color.parseColor("#D49A62")};
            t.setBackground(Ui.round(place <= 3 ? medal[place - 1] : Ui.PANEL_LIGHT, dp(24)));
            panel.addView(t, Ui.margins(Ui.lp(dp(48), dp(48)), 0, 0, dp(12), 0));
            LinearLayout mid = Ui.vbox(this);
            mid.addView(Ui.text(this, s.name, 21, Ui.TEXT, true));
            for (Game.Player p : s.members) {
                String st = stats(r, p.id);
                if (!st.isEmpty()) mid.addView(Ui.text(this, (g.teams > 0 ? p.name + ": " : "") + st, 15, Ui.MUTED, false));
            }
            panel.addView(mid, new LinearLayout.LayoutParams(0, -2, 1));
            panel.addView(Ui.text(this, r.score(s), 28, Ui.GOLD, true));
            box.addView(panel, gap());
        }
        if (!g.variant.describe(g.opts).isEmpty()) box.addView(Ui.text(this, g.variant.describe(g.opts), 15, Ui.MUTED, false), gap());
        if (old == null && !isClient()) {
            add(box, "Nächstes Spiel, gleiche Spieler", Ui.GREEN, () -> showVariants(true));
            add(box, "Dasselbe noch einmal", Ui.GREEN, () -> {
                Game n = game().next(System.currentTimeMillis(), g.variant, g.opts, g.teams);
                if (session != null) {
                    session.next(n);
                } else {
                    local = n;
                    save();
                    openGame(n);
                }
            });
        }
        add(box, "Ganzen Zettel ansehen", Ui.BLUE, this::showTable);
        add(box, "Ergebnis verschicken", Ui.BLUE, () -> share(g, r));
        if (old != null) {
            add(box, "Spiel löschen", Ui.RED, () -> new AlertDialog.Builder(this).setTitle("Dieses Spiel löschen?")
                    .setPositiveButton("Löschen", (d, w) -> {
                        storeHistory(g.id, null);
                        showHistory();
                    }).setNegativeButton("Abbrechen", null).show());
            add(box, "Zurück", Ui.PANEL_LIGHT, this::showHistory);
            return;
        }
        if (isClient()) {
            box.addView(Ui.text(this, session.isConnected() ? "Startet der Gastgeber das nächste Spiel, geht es hier von selbst weiter."
                    : "Der Gastgeber ist gerade nicht verbunden.", 15, Ui.MUTED, false), gap());
        } else {
            add(box, "Würfe verbessern", Ui.PANEL_LIGHT, () -> finish(false));
        }
        add(box, "Zur Startseite", Ui.PANEL_LIGHT, this::leave);
    }

    private String stats(Rules r, int pid) {
        if (r.g.variant == Variant.FREI) return "";
        int[] s = r.stats(pid);
        if (s[0] == 0) return "kein Wurf";
        String t = s[0] + (s[0] == 1 ? " Wurf" : " Würfe") + " · " + s[1] + " Holz · " + String.format(Locale.GERMANY, "Ø %.1f", s[1] / (float) s[0]);
        if (s[2] > 0) t += " · " + s[2] + "× alle neun";
        if (s[3] > 0) t += " · " + s[3] + "× Kranz";
        if (s[4] > 0) t += " · " + s[4] + "× Pudel";
        return t;
    }

    private void share(Game g, Rules r) {
        try {
            startActivity(Intent.createChooser(new Intent(Intent.ACTION_SEND).setType("text/plain")
                    .putExtra(Intent.EXTRA_TEXT, "🎳 " + title(g) + "\n" + ranks(r, "\n")), "Ergebnis verschicken"));
        } catch (Exception e) {
            toast("Keine passende App zum Verschicken gefunden.");
        }
    }

    // ================================================================== Regeln

    private void showRules(String from) {
        rulesFrom = from;
        LinearLayout box = page("rules", "Regeln und Hilfe");
        if ("play".equals(from)) {
            Game g = game();
            rule(box, g.variant.title, g.variant.rules + (g.opts.length > 0 ? "\n\n" + g.variant.describe(g.opts) : ""));
        }
        rule(box, "Wörter beim Kegeln", "Holz: ein gefallener Kegel. In die Vollen: Wurf auf alle neun. Abräumen: Wurf auf die Kegel, die noch stehen. "
                + "Kranz: acht fallen, nur der König in der Mitte steht noch. Pudel: Die Kugel landet in der Rinne oder berührt die Bande, zählt 0.");
        rule(box, "Eintragen", "Zahl der gefallenen Kegel antippen, fertig. Vertippt? „Zurücknehmen“ löscht den letzten Wurf, über den „Zettel“ lässt sich jeder Wurf verbessern. "
                + "Bei Spielen ohne feste Reihenfolge bestimmst du durch Antippen in der Liste, wer als Nächster wirft.");
        rule(box, "Teams", "Bei Spielen nach Holz wird das Team zusammengezählt. Sind die Teams verschieden groß, zählt der Durchschnitt je Spieler. "
                + "Bei Spielen reihum hat jedes Team einen gemeinsamen Stand, und die Mitglieder werfen abwechselnd.");
        rule(box, "Mehrere Geräte", "Ein Gerät öffnet das Spiel mit „Mehrere Geräte (WLAN)“, die anderen treten bei. Alle sehen denselben Stand, und jedes Gerät darf für alle eintragen, "
                + "zum Beispiel an zwei Bahnen gleichzeitig. Ohne WLAN reicht der Hotspot eines Handys, auch ohne Internet.");
        rule(box, "Hausregeln", "Fast jeder Kegelklub spielt etwas anders. Die Regel, nach der die App rechnet, steht bei jedem Spiel dabei. Passt sie nicht, nehmt „Eigenes Spiel“.");
        if (!"play".equals(from)) for (Variant v : Variant.values()) rule(box, v.title, v.rules);
        box.addView(AppUpdate.button(this), gap());
        add(box, "Zurück", Ui.PANEL_LIGHT, this::closeRules);
    }

    private void rule(LinearLayout box, String title, String text) {
        LinearLayout panel = Ui.panel(this);
        panel.addView(Ui.text(this, title, 20, Ui.GOLD, true));
        panel.addView(Ui.text(this, text, 17, Ui.TEXT, false));
        box.addView(panel, gap());
    }

    private void closeRules() {
        Game g = "play".equals(rulesFrom) ? game() : null;
        if (g == null) showStart();
        else if (g.done) showResult();
        else showPlay();
    }

    // ================================================================== WLAN beitreten

    private int joinCount = 1;

    private void showWaiting() {
        LinearLayout box = page("waiting", "WLAN-Spiel");
        String st = session.status();
        box.addView(Ui.text(this, st.isEmpty() ? "Verbinde …" : st, 18, Ui.TEXT, false), gap());
        add(box, "Zurück", Ui.PANEL_LIGHT, this::leave);
    }

    private void showJoin() {
        LinearLayout box = page("join", "WLAN-Spiel beitreten");
        LinearLayout p = Ui.panel(this);
        box.addView(p, gap());
        p.addView(Ui.text(this, "Wie viele eigene Spieler bringst du mit?", 18, Ui.TEXT, true));
        final List<EditText> edits = new ArrayList<>();
        LinearLayout row = Ui.hbox(this);
        for (int c = 0; c <= 6; c++) {
            final int cc = c;
            row.addView(small("" + c, joinCount == c ? Ui.GOLD : Ui.PANEL_LIGHT, () -> {
                joinNames(edits);
                joinCount = cc;
                nsd.stopDiscovery();
                showJoin();
            }), part(1, c < 6 ? 4 : 0));
        }
        shrink(row);
        p.addView(row, under(6));
        if (joinCount == 0) p.addView(Ui.text(this, "Nur zusehen und mitschreiben.", 15, Ui.MUTED, false), under(4));
        for (int i = 0; i < joinCount; i++) {
            EditText e = Ui.edit(this, prefs.getString("netname" + i, ""), "Name von Spieler " + (i + 1));
            edits.add(e);
            p.addView(e, under(6));
        }
        p = Ui.panel(this);
        box.addView(p, gap());
        p.addView(Ui.text(this, "Gefundene Spiele im WLAN", 18, Ui.TEXT, true));
        final LinearLayout found = Ui.vbox(this);
        final TextView none = Ui.text(this, "Suche läuft … Auf dem anderen Gerät muss das Spiel mit „Mehrere Geräte (WLAN)“ geöffnet sein.", 15, Ui.MUTED, false);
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
        p.addView(row, under(6));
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
