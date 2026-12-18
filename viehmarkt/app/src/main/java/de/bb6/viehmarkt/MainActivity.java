package de.bb6.viehmarkt;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONObject;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.UUID;

import de.bb6.viehmarkt.game.Ai;
import de.bb6.viehmarkt.game.Game;
import de.bb6.viehmarkt.net.Connection;
import de.bb6.viehmarkt.net.NsdHelper;
import de.bb6.viehmarkt.net.Session;
import de.bb6.viehmarkt.ui.Cards;
import de.bb6.viehmarkt.ui.Ui;

public class MainActivity extends Activity implements Session.Listener {

    /** Die laufende Partie an einem Tablet (überlebt das Drehen des Bildschirms). */
    private static Game game;
    /** Laufendes WLAN-Spiel (null = Spiel nur an einem Tablet). */
    private static Session session;
    /** Wer am Tablet gerade heimlich sein Geld sehen darf (-1 = niemand). */
    private static int revealedFor = -1;

    private NsdHelper nsd;
    private String device;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Session.Poster poster = main::post;
    private final Random rnd = new Random();

    private SharedPreferences prefs;
    private FrameLayout root;
    private String screen = "";
    private boolean demo;

    // Spielbildschirm
    private LinearLayout playersBox, actionBox, moneyBox;
    private TextView infoView, messageView;
    private FrameLayout overlay;
    private String overlayKind = "";
    private boolean overDismissed;
    private final List<Integer> sel = new ArrayList<>();
    private String selKey = "";
    private TextView selSummary;
    private final List<Cards.MoneyCard> moneyViews = new ArrayList<>();

    // Computer-Spieler
    private long lastSerial = -1, lastBidTime;
    private final Runnable aiTick = this::aiStep;

    // Vorauswahl
    private boolean setupWifi;
    private int setupCount = 3;
    private int setupLength = 1;
    private boolean setupOpen;
    private final List<String> setupNames = new ArrayList<>();
    private final List<Integer> setupCpu = new ArrayList<>(); // 0 Mensch, 1 gemütlich, 2 schlau

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        prefs = getSharedPreferences("viehmarkt", MODE_PRIVATE);
        device = prefs.getString("device", null);
        if (device == null) {
            device = UUID.randomUUID().toString();
            prefs.edit().putString("device", device).apply();
        }
        nsd = new NsdHelper(this);
        root = new FrameLayout(this);
        root.setBackgroundColor(Ui.BG);
        setContentView(root);
        String d = getIntent() != null ? getIntent().getStringExtra("demo") : null;
        if (session != null) {
            session.setListener(this);
            if (session.view() != null) showGame();
            else showLobby();
        } else if (d != null) {
            startDemo(d);
        } else if (game != null) {
            showGame();
        } else {
            showStart();
        }
    }

    /** Nur für automatische Tests: öffnet direkt eine vorbereitete Spielsituation. */
    private void startDemo(String mode) {
        demo = true;
        revealedFor = -1;
        switch (mode) {
            case "lobby": {
                List<String> n = new ArrayList<>();
                List<Integer> c = new ArrayList<>();
                n.add("Anna");
                c.add(0);
                n.add("Clara");
                c.add(2);
                hostGame(n, c, 0, false, 7);
                return;
            }
            case "trade": {
                game = new Game(new String[]{"Anna", "Ben", "Clara"}, new boolean[]{false, false, true}, 1, false, 11);
                takeFromDeck(0, 7, 2);
                takeFromDeck(1, 7, 2);
                takeFromDeck(2, 3, 1);
                takeFromDeck(0, 3, 1);
                game.current = 0;
                game.message = "Anna ist dran.";
                break;
            }
            case "over": {
                game = new Game(new String[]{"Anna", "Ben", "Clara", "David"}, new boolean[]{true, true, true, true}, 1, false, 3);
                Random r = new Random(3);
                for (int i = 0; i < 5000 && game.phase != Game.OVER; i++) {
                    Ai.Step s = Ai.next(game, r, 99999);
                    if (s == null) break;
                    if (!s.isWait()) game.act(s.p, s.m.a, s.m.v, s.m.cards);
                    else if (game.cdActive) game.act(game.current, "hammer", game.cdId, null);
                }
                game.cpu = new boolean[]{false, true, true, true};
                game.level = new int[]{0, 2, 1, 2};
                break;
            }
            default: // "solo"
                game = new Game(new String[]{"Anna", "Ben", "Clara"}, new boolean[]{false, true, true}, 1, false, 5);
                game.setLevels(new int[]{0, 1, 2});
                game.current = 0;
                game.message = "Anna fängt an.";
        }
        showGame();
    }

    private static void takeFromDeck(int p, int type, int count) {
        for (int k = 0; k < count; k++) {
            if (game.deck.remove(Integer.valueOf(type))) game.animals[p][type]++;
        }
    }

    @Override
    protected void onPause() {
        super.onPause();
        save();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        main.removeCallbacks(aiTick);
        main.removeCallbacks(cdTick);
        nsd.stopDiscovery();
        if (isFinishing() && session != null) leaveSession();
    }

    private void save() {
        if (demo || game == null || session != null) return;
        try {
            if (game.phase != Game.OVER) prefs.edit().putString("save", game.toJson().toString()).apply();
            else clearSave();
        } catch (Exception ignored) {
        }
    }

    private void clearSave() {
        if (!demo) prefs.edit().remove("save").apply();
    }

    private Game loadSaved() {
        String s = prefs.getString("save", null);
        if (s == null) return null;
        try {
            return Game.fromJson(new JSONObject(s));
        } catch (Exception e) {
            return null;
        }
    }

    @Override
    public void onBackPressed() {
        switch (screen) {
            case "game":
                if (overlay != null && overlay.getVisibility() == View.VISIBLE && "log".equals(overlayKind)) {
                    hideOverlay();
                } else if (g() != null && g().phase == Game.OVER && session == null) {
                    game = null;
                    clearSave();
                    showStart();
                } else {
                    confirmLeave();
                }
                break;
            case "start":
                super.onBackPressed();
                break;
            case "lobby":
                confirmLeave();
                break;
            case "join":
                nsd.stopDiscovery();
                showStart();
                break;
            default:
                showStart();
        }
    }

    // ================================================================== Hilfen

    private Game g() {
        return session != null ? session.view() : game;
    }

    private boolean net() {
        return session != null;
    }

    private boolean isMine(int p) {
        Game gg = g();
        if (gg == null || p < 0 || p >= gg.n) return false;
        return net() ? session.isMine(p) : !gg.cpu[p];
    }

    private int myCount() {
        Game gg = g();
        int c = 0;
        for (int p = 0; gg != null && p < gg.n; p++) if (isMine(p)) c++;
        return c;
    }

    /** Muss das Geld an diesem Tablet versteckt werden (mehrere Menschen teilen sich das Tablet)? */
    private boolean secret() {
        Game gg = g();
        return gg != null && !gg.openMoney && gg.phase != Game.OVER && myCount() > 1;
    }

    private boolean canSee(int p) {
        Game gg = g();
        if (gg.openMoney || gg.phase == Game.OVER) return true;
        if (!isMine(p)) return false;
        return !secret() || revealedFor == p;
    }

    /** Wessen Geld unten angezeigt wird (-1 = keins). */
    private int viewer() {
        Game gg = g();
        if (secret()) return isMine(revealedFor) ? revealedFor : -1;
        int pa = gg.privateActor();
        if (pa >= 0 && (isMine(pa) || gg.openMoney && !net())) return pa;
        if (isMine(gg.current)) return gg.current;
        for (int p = 0; p < gg.n; p++) if (isMine(p)) return p;
        return gg.openMoney ? gg.current : -1;
    }

    private void actAs(int p, String a, int v, String cards) {
        boolean priv = a.equals("pay") || a.equals("offer") || a.equals("counter") || a.equals("accept");
        if (priv && secret()) revealedFor = -1;
        if (net()) {
            session.act(p, a, v, cards);
            return;
        }
        String err = game.act(p, a, v, cards);
        if (err != null) {
            toast(err);
            return;
        }
        save();
        update();
    }

    private void toast(String s) {
        Toast.makeText(this, s, Toast.LENGTH_SHORT).show();
    }

    private static String taler(int v) {
        return String.format(java.util.Locale.GERMANY, "%,d", v) + " Taler";
    }

    private TextView centered(String s, float sp, int color, boolean bold) {
        TextView t = Ui.text(this, s, sp, color, bold);
        t.setGravity(Gravity.CENTER);
        return t;
    }

    // ================================================================== Start

    private void showStart() {
        screen = "start";
        prevScreen = "";
        main.removeCallbacks(aiTick);
        root.removeAllViews();
        LinearLayout box = Ui.vbox(this);
        box.setGravity(Gravity.CENTER_HORIZONTAL);
        int pad = Ui.dp(this, 24);
        box.setPadding(pad, pad, pad, pad);

        box.addView(centered("🐄 🐖 🐑 🐎 🐫", 46, Ui.TEXT, false));
        box.addView(centered("Viehmarkt", 46, Ui.GOLD, true));
        box.addView(centered("Versteigern, feilschen, Viererpacks sammeln!", 18, Ui.MUTED, false));
        box.addView(Ui.spacer(this, 22));

        final Game saved = game != null ? game : loadSaved();
        if (saved != null && saved.phase != Game.OVER) {
            Button cont = Ui.button(this, "Weiterspielen", Ui.GREEN);
            cont.setOnClickListener(v -> {
                game = saved;
                revealedFor = -1;
                showGame();
            });
            box.addView(cont, Ui.margins(Ui.lp(Ui.dp(this, 340), -2), 0, 0, 0, Ui.dp(this, 12)));
        }
        Button neu = Ui.button(this, "Neues Spiel", Ui.GOLD);
        neu.setOnClickListener(v -> showSetup());
        box.addView(neu, Ui.margins(Ui.lp(Ui.dp(this, 340), -2), 0, 0, 0, Ui.dp(this, 12)));
        Button join = Ui.button(this, "WLAN-Spiel beitreten", Ui.BLUE);
        join.setOnClickListener(v -> showJoin());
        box.addView(join, Ui.margins(Ui.lp(Ui.dp(this, 340), -2), 0, 0, 0, Ui.dp(this, 12)));
        Button rules = Ui.button(this, "Spielregeln", Ui.PANEL_LIGHT);
        rules.setOnClickListener(v -> showRules());
        box.addView(rules, Ui.lp(Ui.dp(this, 340), -2));

        ScrollView sv = new ScrollView(this);
        sv.setFillViewport(true);
        FrameLayout center = new FrameLayout(this);
        center.addView(box, new FrameLayout.LayoutParams(-2, -2, Gravity.CENTER));
        sv.addView(center);
        root.addView(sv);
    }

    // ================================================================== Vorauswahl

    private static final String[] DEFAULT_NAMES = {"Anna", "Ben", "Clara", "David", "Emma", "Felix"};

    private void showSetup() {
        screen = "setup";
        if (setupNames.isEmpty()) {
            for (int i = 0; i < 6; i++) {
                setupNames.add(prefs.getString("name" + i, DEFAULT_NAMES[i]));
                setupCpu.add(prefs.getInt("level" + i, 0));
            }
            setupCount = prefs.getInt("count", 3);
            setupLength = prefs.getInt("length", 1);
            setupOpen = prefs.getBoolean("open", false);
        }
        root.removeAllViews();
        LinearLayout box = Ui.vbox(this);
        int pad = Ui.dp(this, 20);
        box.setPadding(pad, pad, pad, pad);
        box.addView(Ui.text(this, "Neues Spiel", 30, Ui.GOLD, true));
        box.addView(Ui.spacer(this, 10));

        LinearLayout cols = Ui.hbox(this);
        cols.setGravity(Gravity.TOP);
        box.addView(cols);
        LinearLayout left = Ui.panel(this);
        cols.addView(left, Ui.margins(new LinearLayout.LayoutParams(0, -2, 1.1f), 0, 0, Ui.dp(this, 10), 0));
        LinearLayout right = Ui.panel(this);
        cols.addView(right, new LinearLayout.LayoutParams(0, -2, 1));

        // ---- Wo wird gespielt?
        left.addView(Ui.text(this, "Wo wird gespielt?", 18, Ui.TEXT, true));
        LinearLayout mode = Ui.hbox(this);
        String[] modes = {"An einem Tablet", "Mehrere Tablets (WLAN)"};
        for (int i = 0; i < 2; i++) {
            final boolean wifi = i == 1;
            Button b = Ui.smallButton(this, modes[i], setupWifi == wifi ? Ui.GOLD : Ui.PANEL_LIGHT);
            b.setOnClickListener(v -> {
                keepNames(left);
                setupWifi = wifi;
                if (wifi && setupCount > 5) setupCount = 5;
                if (!wifi && setupCount < 2) setupCount = 2;
                showSetup();
            });
            mode.addView(b, Ui.margins(new LinearLayout.LayoutParams(0, -2, 1), 0, 0, i == 0 ? Ui.dp(this, 8) : 0, 0));
        }
        left.addView(mode, Ui.margins(Ui.lp(-1, -2), 0, Ui.dp(this, 6), 0, Ui.dp(this, 12)));

        left.addView(Ui.text(this, setupWifi ? "Wie viele Spieler sitzen an DIESEM Tablet?" : "Wie viele Spieler?", 18, Ui.TEXT, true));
        LinearLayout counts = Ui.hbox(this);
        int min = setupWifi ? 1 : 2, max = setupWifi ? 5 : 6;
        for (int c = min; c <= max; c++) {
            final int cc = c;
            Button b = Ui.smallButton(this, String.valueOf(c), setupCount == c ? Ui.GOLD : Ui.PANEL_LIGHT);
            b.setOnClickListener(v -> {
                keepNames(left);
                setupCount = cc;
                showSetup();
            });
            counts.addView(b, Ui.margins(Ui.lp(Ui.dp(this, 56), -2), 0, 0, Ui.dp(this, 8), 0));
        }
        left.addView(counts, Ui.margins(Ui.lp(-2, -2), 0, Ui.dp(this, 6), 0, Ui.dp(this, 12)));

        for (int i = 0; i < setupCount; i++) {
            final int idx = i;
            LinearLayout r = Ui.hbox(this);
            View chip = new View(this);
            chip.setBackground(Ui.roundStroke(Ui.PLAYER[i], Ui.dp(this, 12), Ui.dp(this, 2), Color.BLACK));
            r.addView(chip, Ui.margins(Ui.lp(Ui.dp(this, 24), Ui.dp(this, 24)), 0, 0, Ui.dp(this, 10), 0));
            EditText e = Ui.edit(this, setupNames.get(i), "Name");
            e.setTag("name" + i);
            r.addView(e, Ui.margins(new LinearLayout.LayoutParams(0, -2, 1), 0, 0, Ui.dp(this, 8), 0));
            int lvl = setupCpu.get(i);
            Button t = Ui.smallButton(this, lvl == 0 ? "🙂 Mensch" : "🤖 Computer\n" + Game.levelName(lvl),
                    lvl == 0 ? Ui.GREEN : lvl == 1 ? Ui.BLUE : Color.parseColor("#7A4FB0"));
            t.setOnClickListener(v -> {
                keepNames(left);
                setupCpu.set(idx, (setupCpu.get(idx) + 1) % 3);
                showSetup();
            });
            r.addView(t, Ui.lp(Ui.dp(this, 170), -2));
            left.addView(r, Ui.margins(Ui.lp(-1, -2), 0, Ui.dp(this, 6), 0, 0));
        }
        if (setupWifi) {
            left.addView(Ui.text(this, "Die anderen Tablets tippen später auf „WLAN-Spiel beitreten“. "
                    + "Dort können auch mehrere Spieler an einem Tablet sitzen.", 15, Ui.MUTED, false),
                    Ui.margins(Ui.lp(-1, -2), 0, Ui.dp(this, 10), 0, 0));
        }

        // ---- Einstellungen
        right.addView(Ui.text(this, "Spieldauer", 18, Ui.TEXT, true));
        for (int l = 0; l < 3; l++) {
            final int ll = l;
            Button b = Ui.smallButton(this, Game.LENGTH_NAME[l], setupLength == l ? Ui.GOLD : Ui.PANEL_LIGHT);
            b.setOnClickListener(v -> {
                keepNames(left);
                setupLength = ll;
                showSetup();
            });
            right.addView(b, Ui.margins(Ui.lp(-1, -2), 0, Ui.dp(this, 6), 0, 0));
        }
        right.addView(Ui.spacer(this, 14));
        final CheckBox open = new CheckBox(this);
        open.setText("Geld offen zeigen (alle sehen alles – gut zum Lernen)");
        open.setTextColor(Ui.TEXT);
        open.setTextSize(16);
        open.setChecked(setupOpen);
        open.setOnCheckedChangeListener((cb, on) -> setupOpen = on);
        right.addView(open);
        right.addView(Ui.text(this, "Sonst ist das Geld geheim. Sitzen mehrere Menschen an einem Tablet, "
                + "wird das Tablet zum Bezahlen und Bieten kurz weitergegeben.", 14, Ui.MUTED, false));

        box.addView(Ui.spacer(this, 14));
        LinearLayout buttons = Ui.hbox(this);
        Button back = Ui.button(this, "Zurück", Ui.PANEL_LIGHT);
        back.setOnClickListener(v -> showStart());
        buttons.addView(back, Ui.margins(Ui.lp(Ui.dp(this, 160), -2), 0, 0, Ui.dp(this, 12), 0));
        Button go = Ui.button(this, setupWifi ? "Spiel im WLAN öffnen" : "Los geht’s!", Ui.GREEN);
        go.setOnClickListener(v -> {
            keepNames(left);
            SharedPreferences.Editor ed = prefs.edit();
            List<String> names = new ArrayList<>();
            List<Integer> cpu = new ArrayList<>();
            boolean human = false;
            for (int i = 0; i < setupCount; i++) {
                String n = setupNames.get(i).trim();
                if (n.isEmpty()) n = DEFAULT_NAMES[i];
                if (names.contains(n)) n = n + " " + (i + 1);
                names.add(n);
                cpu.add(setupCpu.get(i));
                if (setupCpu.get(i) == 0) human = true;
                ed.putString("name" + i, n).putInt("level" + i, setupCpu.get(i));
            }
            ed.putInt("count", setupCount).putInt("length", setupLength).putBoolean("open", setupOpen).apply();
            if (!human) {
                toast("Mindestens ein Spieler muss ein Mensch sein.");
                return;
            }
            if (setupWifi) {
                hostGame(names, cpu, setupLength, setupOpen, System.nanoTime());
            } else {
                boolean[] c = new boolean[names.size()];
                int[] lv = new int[names.size()];
                for (int i = 0; i < c.length; i++) {
                    c[i] = cpu.get(i) > 0;
                    lv[i] = cpu.get(i);
                }
                game = new Game(names.toArray(new String[0]), c, setupLength, setupOpen, System.nanoTime());
                game.setLevels(lv);
                revealedFor = -1;
                overDismissed = false;
                save();
                showGame();
            }
        });
        buttons.addView(go, Ui.lp(Ui.dp(this, 300), -2));
        box.addView(buttons);

        ScrollView sv = new ScrollView(this);
        sv.addView(box);
        root.addView(sv);
    }

    private void keepNames(LinearLayout left) {
        for (int i = 0; i < 6; i++) {
            View v = left.findViewWithTag("name" + i);
            if (v instanceof EditText) setupNames.set(i, ((EditText) v).getText().toString());
        }
    }

    // ================================================================== Regeln

    private void showRules() {
        screen = "rules";
        root.removeAllViews();
        LinearLayout box = Ui.vbox(this);
        int pad = Ui.dp(this, 24);
        box.setPadding(pad, pad, pad, pad);
        box.addView(Ui.text(this, "So wird gespielt", 30, Ui.GOLD, true));
        box.addView(AppUpdate.button(this));
        box.addView(Ui.spacer(this, 8));
        StringBuilder vals = new StringBuilder();
        for (int t = 0; t < 10; t++) {
            if (t > 0) vals.append(" · ");
            vals.append(Game.EMOJI[t]).append(' ').append(Game.NAME[t]).append(' ').append(Game.VALUE[t]);
        }
        String[][] parts = {
                {"Ziel", "Sammle von möglichst wertvollen Tieren alle vier Karten (Viererpack). Wer am Ende die meisten Punkte hat, gewinnt."},
                {"Tiere und Werte", vals.toString() + "\nVon jedem Tier gibt es 4 Karten. Bei kurzem Spiel sind nur 5 Tierarten dabei, bei mittlerem 7."},
                {"Geld", "Jeder beginnt mit 7 Geldkarten: 0, 0, 10, 10, 20, 20, 50 Taler. Wie viel Geld die anderen haben, ist geheim – man sieht nur, wie viele Karten sie haben. Die 0-Karten sind zum Bluffen da."},
                {"Wer dran ist", "… wählt: ein Tier versteigern (oberste Karte vom Stapel) ODER einen Mitspieler zum Tierhandel herausfordern. Ist der Stapel leer, wird nur noch gehandelt."},
                {"Versteigern", "Alle anderen bieten offen in 10er-Schritten. Mehr bieten, als man hat, geht nicht. Will keiner mehr bieten, startet der Versteigerer den Zuschlag-Countdown: 3 … 2 … 1. Kommt in diesen 3 Sekunden ein neues Gebot, stoppt der Countdown und der Versteigerer muss ihn neu starten. Läuft er ab, ist zugeschlagen. Dann darf der Versteigerer wählen: verkaufen (der Höchstbietende zahlt ihm das Gebot) oder das Tier für denselben Betrag selbst kaufen (dann zahlt er das Gebot an den Höchstbietenden). Bietet niemand, bekommt der Versteigerer das Tier umsonst. Rückgeld gibt es nicht."},
                {"Glücksschwein", "Wird ein Schwein aufgedeckt, bekommen alle Spieler Geld von der Bank: beim 1. Schwein 50, beim 2. 100, beim 3. 150, beim 4. 250 Taler."},
                {"Tierhandel", "Du darfst jemanden herausfordern, wenn ihr beide dasselbe Tier habt (aber noch keinen Viererpack). Habt ihr beide genau 2, geht es um 2 Tiere, sonst um 1. Du legst verdeckt Geldkarten hin. Der andere sieht nur die Anzahl der Karten. Er kann annehmen (nimmt dein Geld und gibt die Tiere ab) oder verdeckt dagegenbieten. Dann gewinnt das höhere Gebot die Tiere – und die Gebote werden getauscht: jeder bekommt das Geld des anderen! Bei Gleichstand wird noch einmal geboten; bei erneutem Gleichstand bekommt der Herausforderer die Tiere und beide behalten ihr Geld."},
                {"Spielende", "Wenn alle Viererpacks verteilt sind. Punkte = Summe der Werte deiner Viererpacks × Anzahl deiner Viererpacks. Geld zählt nicht. Beispiel: Kuh (600) + Hund (180) = 780 × 2 = 1.560 Punkte."},
                {"Computer-Mitspieler", "Beim Einrichten auf „Mensch“ tippen, dann wird daraus ein Computer – einmal tippen „gemütlich“, nochmal tippen „schlau“. Der gemütliche Computer bietet vorsichtig und handelt selten, der schlaue rechnet genauer, geht anderen bei fast fertigen Viererpacks dazwischen und schätzt verdeckte Angebote ab."},
                {"Mehrere Spieler, mehrere Tablets", "An einem Tablet: Wenn jemand bezahlen oder heimlich bieten muss, erscheint „Tablet an … geben“. Sein Geld sieht man außerdem, wenn man auf seinen eigenen Namen tippt.\nIm WLAN: Ein Tablet öffnet das Spiel (Neues Spiel → Mehrere Tablets), die anderen tippen auf „WLAN-Spiel beitreten“. An jedem Tablet können ein oder mehrere Spieler sitzen, am Gastgeber-Tablet auch Computer-Spieler. Jedes Tablet zeigt nur das Geld der eigenen Spieler."},
        };
        for (String[] p : parts) {
            LinearLayout panel = Ui.panel(this);
            panel.addView(Ui.text(this, p[0], 20, Ui.GOLD, true));
            panel.addView(Ui.text(this, p[1], 17, Ui.TEXT, false));
            box.addView(panel, Ui.margins(Ui.lp(-1, -2), 0, 0, 0, Ui.dp(this, 10)));
        }
        Button back = Ui.button(this, "Zurück", Ui.PANEL_LIGHT);
        back.setOnClickListener(v -> {
            if (g() != null && (game != null || session != null) && "game".equals(prevScreen)) showGame();
            else showStart();
        });
        box.addView(back, Ui.lp(Ui.dp(this, 200), -2));
        ScrollView sv = new ScrollView(this);
        sv.addView(box);
        root.addView(sv);
    }

    private String prevScreen = "";

    // ================================================================== Spiel

    private void showGame() {
        screen = "game";
        root.removeAllViews();
        overlay = null;
        LinearLayout whole = Ui.hbox(this);
        whole.setGravity(Gravity.TOP);
        int pad = Ui.dp(this, 8);
        whole.setPadding(pad, pad, pad, pad);

        // links: Spieler
        ScrollView ls = new ScrollView(this);
        playersBox = Ui.vbox(this);
        ls.addView(playersBox);
        whole.addView(ls, Ui.margins(new LinearLayout.LayoutParams(0, -1, 0.40f), 0, 0, pad, 0));

        // rechts: Info, Nachricht, Aktion, Geld
        LinearLayout right = Ui.vbox(this);
        whole.addView(right, new LinearLayout.LayoutParams(0, -1, 0.60f));

        LinearLayout top = Ui.hbox(this);
        infoView = Ui.text(this, "", 16, Ui.MUTED, false);
        top.addView(infoView, new LinearLayout.LayoutParams(0, -2, 1));
        Button logB = Ui.smallButton(this, "Verlauf", Ui.PANEL_LIGHT);
        logB.setOnClickListener(v -> showLog());
        top.addView(logB, Ui.margins(Ui.lp(-2, -2), Ui.dp(this, 6), 0, 0, 0));
        Button rulesB = Ui.smallButton(this, "Regeln", Ui.PANEL_LIGHT);
        rulesB.setOnClickListener(v -> {
            prevScreen = "game";
            showRules();
        });
        top.addView(rulesB, Ui.margins(Ui.lp(-2, -2), Ui.dp(this, 6), 0, 0, 0));
        Button menuB = Ui.smallButton(this, "Menü", Ui.PANEL_LIGHT);
        menuB.setOnClickListener(v -> confirmLeave());
        top.addView(menuB, Ui.margins(Ui.lp(-2, -2), Ui.dp(this, 6), 0, 0, 0));
        right.addView(top);

        messageView = Ui.text(this, "", 17, Ui.TEXT, false);
        messageView.setBackground(Ui.round(Ui.PANEL_LIGHT, Ui.dp(this, 10)));
        int mp = Ui.dp(this, 10);
        messageView.setPadding(mp, mp, mp, mp);
        right.addView(messageView, Ui.margins(Ui.lp(-1, -2), 0, Ui.dp(this, 6), 0, Ui.dp(this, 6)));

        ScrollView as = new ScrollView(this);
        actionBox = Ui.vbox(this);
        as.addView(actionBox);
        right.addView(as, new LinearLayout.LayoutParams(-1, 0, 1));

        moneyBox = Ui.panel(this);
        int p6 = Ui.dp(this, 8);
        moneyBox.setPadding(p6, p6, p6, p6);
        right.addView(moneyBox, Ui.margins(Ui.lp(-1, -2), 0, Ui.dp(this, 6), 0, 0));

        root.addView(whole);
        overlay = new FrameLayout(this);
        overlay.setVisibility(View.GONE);
        overlay.setClickable(true);
        root.addView(overlay, new FrameLayout.LayoutParams(-1, -1));
        update();
    }

    private void update() {
        if (!"game".equals(screen)) return;
        Game gg = g();
        if (gg == null) return;
        // Wer heimlich etwas tun muss, bekommt das Tablet
        int pa = gg.privateActor();
        if (revealedFor >= 0 && (!isMine(revealedFor) || (pa >= 0 && pa != revealedFor))) revealedFor = -1;

        String key = gg.phase + "/" + gg.turns + "/" + gg.tieRound + "/" + viewer();
        if (!key.equals(selKey)) {
            selKey = key;
            sel.clear();
        }

        buildPlayers(gg);
        StringBuilder info = new StringBuilder("Stapel: " + gg.deck.size() + " Tierkarten · Glücksschweine: " + gg.pigs + " von 4");
        if (net()) info.append(session.isHost ? " · WLAN (Gastgeber)" : " · WLAN");
        infoView.setText(info.toString());
        messageView.setText(gg.message);
        cdView = null;
        buildAction(gg);
        buildMoney(gg);
        syncCountdown(gg);

        if (gg.phase == Game.OVER) {
            if (!overDismissed) showOver();
        } else {
            overDismissed = false;
            if (secret() && pa >= 0 && isMine(pa) && revealedFor != pa) showCover(pa, true);
            else if ("cover".equals(overlayKind) || "over".equals(overlayKind)) hideOverlay();
        }
        scheduleAi(net() ? 700 : 1000);
    }

    // ------------------------------------------------------------------ Spielerliste

    private void buildPlayers(Game gg) {
        playersBox.removeAllViews();
        for (int p = 0; p < gg.n; p++) {
            final int pp = p;
            LinearLayout panel = Ui.vbox(this);
            int pad = Ui.dp(this, 8);
            panel.setPadding(pad, pad, pad, pad);
            boolean active = gg.phase != Game.OVER && (p == gg.actor() || (gg.phase == Game.AUCTION && p == gg.highBidder));
            panel.setBackground(Ui.roundStroke(Ui.PANEL, Ui.dp(this, 10), Ui.dp(this, active ? 3 : 1),
                    p == gg.actor() && gg.phase != Game.OVER ? Ui.GOLD : active ? Ui.MUTED : Ui.PANEL_LIGHT));

            LinearLayout head = Ui.hbox(this);
            View chip = new View(this);
            chip.setBackground(Ui.roundStroke(Ui.PLAYER[p % 6], Ui.dp(this, 9), Ui.dp(this, 2), Color.BLACK));
            head.addView(chip, Ui.margins(Ui.lp(Ui.dp(this, 18), Ui.dp(this, 18)), 0, 0, Ui.dp(this, 8), 0));
            String tag = "";
            if (gg.cpu[p]) tag = " 🤖 " + Game.levelName(gg.level[p]);
            else if (net() && isMine(p)) tag = " (hier)";
            if (net() && !session.isConnected(p)) tag += " ⚠ getrennt";
            TextView nm = Ui.text(this, gg.names[p] + tag, 18, Ui.TEXT, true);
            head.addView(nm, new LinearLayout.LayoutParams(0, -2, 1));
            String m = canSee(p) ? "💰 " + gg.total(p) : "💰 " + gg.money[p].size() + " Karten";
            head.addView(Ui.text(this, m, 16, canSee(p) ? Ui.GOLD : Ui.MUTED, true));
            panel.addView(head);

            // Tiere
            LinearLayout row = null;
            int inRow = 0;
            int q = 0;
            for (int t : gg.types) {
                int c = gg.animals[p][t];
                if (c == 0) continue;
                if (c == 4) q++;
                if (row == null || inRow == 5) {
                    row = Ui.hbox(this);
                    panel.addView(row, Ui.margins(Ui.lp(-2, -2), 0, Ui.dp(this, 4), 0, 0));
                    inRow = 0;
                }
                TextView a = Ui.text(this, Game.EMOJI[t] + (c > 1 ? "×" + c : ""), 16, Color.parseColor("#2A1A0C"), true);
                a.setGravity(Gravity.CENTER);
                a.setBackground(Ui.roundStroke(Cards.ANIMAL_COLOR[t], Ui.dp(this, 6), Ui.dp(this, c == 4 ? 3 : 1),
                        c == 4 ? Ui.GOLD : Color.parseColor("#5A3A22")));
                int ap = Ui.dp(this, 3);
                a.setPadding(ap * 2, ap, ap * 2, ap);
                row.addView(a, Ui.margins(Ui.lp(-2, -2), 0, 0, Ui.dp(this, 4), 0));
                inRow++;
            }
            if (row == null) panel.addView(Ui.text(this, "noch keine Tiere", 14, Ui.MUTED, false));
            if (q > 0 || gg.phase == Game.OVER) {
                panel.addView(Ui.text(this, "Viererpacks: " + q + " · Punkte jetzt: " + gg.score(p), 14, Ui.MUTED, false));
            }
            if (secret() && isMine(p)) {
                panel.setOnClickListener(v -> {
                    if (revealedFor == pp) return;
                    showCover(pp, false);
                });
            }
            playersBox.addView(panel, Ui.margins(Ui.lp(-1, -2), 0, 0, 0, Ui.dp(this, 6)));
        }
        if (secret()) {
            playersBox.addView(Ui.text(this, "Tipp: Auf den eigenen Namen tippen, um heimlich das eigene Geld anzusehen.", 13, Ui.MUTED, false));
        }
    }

    // ------------------------------------------------------------------ Aktionsbereich

    private void buildAction(Game gg) {
        actionBox.removeAllViews();
        LinearLayout row = Ui.hbox(this);
        row.setGravity(Gravity.TOP);
        actionBox.addView(row);
        int cw = Ui.dp(this, 118), ch = Ui.dp(this, 160);
        Cards.AnimalCard card;
        if (gg.phase == Game.AUCTION || gg.phase == Game.DECIDE || gg.phase == Game.PAY) {
            card = new Cards.AnimalCard(this, gg.card);
        } else if ((gg.phase == Game.OFFER || gg.phase == Game.RESPOND) && gg.tradeType >= 0) {
            card = new Cards.AnimalCard(this, gg.tradeType);
        } else {
            card = new Cards.AnimalCard(this, -1);
            card.setSub(gg.deck.size() + " Karten");
        }
        row.addView(card, Ui.margins(Ui.lp(cw, ch), 0, 0, Ui.dp(this, 10), 0));
        LinearLayout col = Ui.vbox(this);
        row.addView(col, new LinearLayout.LayoutParams(0, -2, 1));

        switch (gg.phase) {
            case Game.CHOOSE:
                buildChoose(gg, col);
                break;
            case Game.AUCTION:
                buildAuction(gg, col);
                break;
            case Game.DECIDE:
                buildDecide(gg, col);
                break;
            case Game.PAY:
                buildPay(gg, col);
                break;
            case Game.OFFER:
                buildOffer(gg, col);
                break;
            case Game.RESPOND:
                buildRespond(gg, col);
                break;
            case Game.OVER:
                Button res = Ui.button(this, "Ergebnis zeigen", Ui.GOLD);
                res.setOnClickListener(v -> {
                    overDismissed = false;
                    showOver();
                });
                col.addView(res, Ui.lp(-1, -2));
                break;
        }
    }

    private void waitText(LinearLayout col, String s) {
        col.addView(Ui.text(this, s, 18, Ui.MUTED, false));
    }

    private String who(Game gg, int p) {
        return gg.names[p] + (gg.cpu[p] ? " (Computer, " + Game.levelName(gg.level[p]) + ")" : "");
    }

    private void buildChoose(Game gg, LinearLayout col) {
        final int p = gg.current;
        if (!isMine(p)) {
            waitText(col, who(gg, p) + " ist dran und überlegt …");
            return;
        }
        col.addView(Ui.text(this, gg.names[p] + ", du bist dran!", 20, Ui.GOLD, true));
        if (!gg.deck.isEmpty()) {
            Button auc = Ui.button(this, "🔨 Tier versteigern", Ui.GOLD);
            auc.setOnClickListener(v -> actAs(p, "auction", 0, null));
            col.addView(auc, Ui.margins(Ui.lp(-1, -2), 0, Ui.dp(this, 6), 0, Ui.dp(this, 8)));
        } else {
            col.addView(Ui.text(this, "Der Stapel ist leer – jetzt wird nur noch gehandelt.", 16, Ui.TEXT, false));
        }
        boolean any = false;
        for (int o = 0; o < gg.n; o++) {
            for (int t : gg.types) {
                if (!gg.canTrade(p, o, t)) continue;
                if (!any) col.addView(Ui.text(this, gg.deck.isEmpty() ? "Wen forderst du heraus?" : "… oder handeln:", 17, Ui.TEXT, true));
                any = true;
                int cnt = Game.tradeCountFor(gg.animals[p][t], gg.animals[o][t]);
                final int v = o * 100 + t;
                Button b = Ui.smallButton(this, "🤝 " + Game.EMOJI[t] + " mit " + gg.names[o] + " um " + cnt + " "
                        + Game.animalWord(t, cnt) + " (du " + gg.animals[p][t] + ", " + gg.names[o] + " " + gg.animals[o][t] + ")", Ui.PANEL_LIGHT);
                b.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
                b.setOnClickListener(x -> actAs(p, "challenge", v, null));
                col.addView(b, Ui.margins(Ui.lp(-1, -2), 0, Ui.dp(this, 4), 0, 0));
            }
        }
        if (!any && !gg.deck.isEmpty()) {
            col.addView(Ui.text(this, "Handeln geht gerade nicht: Dafür müsst ihr beide dasselbe Tier haben.", 14, Ui.MUTED, false));
        }
    }

    private void buildAuction(Game gg, LinearLayout col) {
        final int auc = gg.current;
        col.addView(Ui.text(this, gg.highBidder < 0 ? "Noch kein Gebot" : "Höchstes Gebot: " + taler(gg.highBid) + " von " + gg.names[gg.highBidder],
                20, Ui.GOLD, true));
        col.addView(Ui.text(this, "Versteigerer: " + who(gg, auc), 15, Ui.MUTED, false));
        int[] steps = {10, 20, 50, 100};
        for (int p = 0; p < gg.n; p++) {
            if (p == auc || !isMine(p)) continue;
            final int pp = p;
            LinearLayout r = Ui.hbox(this);
            TextView nm = Ui.text(this, gg.names[p] + ":", 16, Ui.TEXT, true);
            r.addView(nm, Ui.lp(Ui.dp(this, 90), -2));
            for (int s : steps) {
                final int amount = gg.highBid + s;
                Button b = Ui.smallButton(this, String.valueOf(amount), Ui.PLAYER[p % 6]);
                b.setEnabled(p != gg.highBidder);
                b.setOnClickListener(v -> actAs(pp, "bid", amount, null));
                r.addView(b, Ui.margins(new LinearLayout.LayoutParams(0, -2, 1), 0, 0, Ui.dp(this, 4), 0));
            }
            col.addView(r, Ui.margins(Ui.lp(-1, -2), 0, Ui.dp(this, 6), 0, 0));
        }
        if (gg.cdActive) {
            cdView = Ui.text(this, "", 34, Ui.RED, true);
            cdView.setGravity(Gravity.CENTER);
            cdView.setBackground(Ui.roundStroke(Ui.PANEL, Ui.dp(this, 10), Ui.dp(this, 3), Ui.RED));
            col.addView(cdView, Ui.margins(Ui.lp(-1, -2), 0, Ui.dp(this, 10), 0, 0));
            col.addView(Ui.text(this, "Ein neues Gebot stoppt den Countdown. Dann muss " + gg.names[auc]
                    + " ihn neu starten.", 14, Ui.MUTED, false), Ui.margins(Ui.lp(-1, -2), 0, Ui.dp(this, 4), 0, 0));
        } else if (isMine(auc)) {
            Button h = Ui.button(this, gg.highBidder < 0 ? "🔨 Zuschlag-Countdown starten (niemand bietet – Tier umsonst)"
                    : "🔨 Zuschlag-Countdown starten: 3 … 2 … 1", Ui.RED);
            h.setOnClickListener(v -> actAs(auc, "countdown", 0, null));
            col.addView(h, Ui.margins(Ui.lp(-1, -2), 0, Ui.dp(this, 10), 0, 0));
            col.addView(Ui.text(this, "Kommt in den 3 Sekunden kein neues Gebot, bekommt der Meistbietende den Zuschlag – "
                    + "oder du behältst das Tier selbst.", 14, Ui.MUTED, false));
        } else if (gg.cpu[auc]) {
            col.addView(Ui.text(this, "Der Computer startet den Zuschlag-Countdown, wenn kurz niemand mehr bietet.", 14, Ui.MUTED, false),
                    Ui.margins(Ui.lp(-1, -2), 0, Ui.dp(this, 8), 0, 0));
        } else {
            col.addView(Ui.text(this, gg.names[auc] + " startet den Zuschlag-Countdown, wenn niemand mehr bietet.", 14, Ui.MUTED, false),
                    Ui.margins(Ui.lp(-1, -2), 0, Ui.dp(this, 8), 0, 0));
        }
    }

    // ------------------------------------------------------------------ Zuschlag-Countdown

    private TextView cdView;
    private int cdSeenId = -1;
    private long cdSeenAt;
    private final Runnable cdTick = this::countdownTick;

    private void syncCountdown(Game gg) {
        main.removeCallbacks(cdTick);
        if (gg.phase != Game.AUCTION || !gg.cdActive) return;
        if (gg.cdId != cdSeenId) {
            cdSeenId = gg.cdId;
            cdSeenAt = SystemClock.uptimeMillis();
        }
        countdownTick();
    }

    private void countdownTick() {
        main.removeCallbacks(cdTick);
        if (!"game".equals(screen)) return;
        Game gg = g();
        if (gg == null || gg.phase != Game.AUCTION || !gg.cdActive || gg.cdId != cdSeenId) return;
        long left = Game.COUNTDOWN_MS - (SystemClock.uptimeMillis() - cdSeenAt);
        if (left <= 0) {
            if (cdView != null) cdView.setText("🔨 Zugeschlagen!");
            if (!net()) {
                // An einem Tablet schlägt die App selbst zu; im WLAN macht das der Gastgeber.
                if (game.act(game.current, "hammer", game.cdId, null) == null) {
                    save();
                    update();
                }
            }
            return;
        }
        int sec = (int) ((left + 999) / 1000);
        String[] words = {"", "Zum Dritten!", "Zum Zweiten!", "Zum Ersten!"};
        if (cdView != null) cdView.setText("⏱ " + sec + " … " + words[Math.min(3, sec)]);
        main.postDelayed(cdTick, 100);
    }

    private void buildDecide(Game gg, LinearLayout col) {
        final int auc = gg.current;
        col.addView(Ui.text(this, "Höchstes Gebot: " + taler(gg.highBid) + " von " + gg.names[gg.highBidder], 20, Ui.GOLD, true));
        if (!isMine(auc)) {
            waitText(col, who(gg, auc) + " entscheidet: verkaufen oder selbst kaufen?");
            return;
        }
        Button sell = Ui.button(this, "An " + gg.names[gg.highBidder] + " verkaufen (du bekommst " + gg.highBid + ")", Ui.GREEN);
        sell.setOnClickListener(v -> actAs(auc, "sell", 0, null));
        col.addView(sell, Ui.margins(Ui.lp(-1, -2), 0, Ui.dp(this, 8), 0, 0));
        Button buy = Ui.button(this, "Selbst kaufen (du zahlst " + gg.highBid + " an " + gg.names[gg.highBidder] + ")", Ui.BLUE);
        buy.setOnClickListener(v -> actAs(auc, "buy", 0, null));
        col.addView(buy, Ui.margins(Ui.lp(-1, -2), 0, Ui.dp(this, 8), 0, 0));
    }

    private void buildPay(Game gg, LinearLayout col) {
        final int p = gg.payer;
        col.addView(Ui.text(this, gg.names[p] + " zahlt " + taler(gg.amount) + " an " + gg.names[gg.payee] + ".", 20, Ui.GOLD, true));
        if (!isMine(p)) {
            waitText(col, who(gg, p) + " sucht die Geldkarten aus …");
            return;
        }
        if (viewer() != p) {
            waitText(col, "Tablet an " + gg.names[p] + " geben …");
            return;
        }
        col.addView(Ui.text(this, "Tippe unten die Geldkarten an (mindestens " + gg.amount + "). Rückgeld gibt es nicht.", 16, Ui.TEXT, false));
        selSummary = Ui.text(this, "", 17, Ui.GOLD, true);
        col.addView(selSummary, Ui.margins(Ui.lp(-1, -2), 0, Ui.dp(this, 6), 0, 0));
        LinearLayout r = Ui.hbox(this);
        Button fit = Ui.smallButton(this, "Passend wählen", Ui.PANEL_LIGHT);
        fit.setOnClickListener(v -> {
            List<Integer> pick = Ai.pick(gg.money[p], gg.amount);
            sel.clear();
            List<Integer> pool = new ArrayList<>(gg.money[p]);
            for (int val : pick) {
                for (int i = 0; i < pool.size(); i++) {
                    if (pool.get(i) == val && !sel.contains(i)) {
                        sel.add(i);
                        break;
                    }
                }
            }
            refreshSelection();
        });
        r.addView(fit, Ui.margins(new LinearLayout.LayoutParams(0, -2, 1), 0, 0, Ui.dp(this, 8), 0));
        Button pay = Ui.button(this, "Bezahlen", Ui.GREEN);
        pay.setOnClickListener(v -> actAs(p, "pay", 0, selectedCards(gg, p)));
        r.addView(pay, new LinearLayout.LayoutParams(0, -2, 1));
        col.addView(r, Ui.margins(Ui.lp(-1, -2), 0, Ui.dp(this, 6), 0, 0));
    }

    private void buildOffer(Game gg, LinearLayout col) {
        final int p = gg.current;
        String what = gg.tradeCount + " " + Game.animalWord(gg.tradeType, gg.tradeCount);
        col.addView(Ui.text(this, "Tierhandel: " + gg.names[p] + " gegen " + gg.names[gg.tradeOpp] + " um " + what
                + (gg.tieRound > 0 ? " (2. Runde nach Gleichstand)" : ""), 19, Ui.GOLD, true));
        if (!isMine(p)) {
            waitText(col, who(gg, p) + " legt verdeckt Geld hin …");
            return;
        }
        if (viewer() != p) {
            waitText(col, "Tablet an " + gg.names[p] + " geben …");
            return;
        }
        col.addView(Ui.text(this, "Tippe unten die Geldkarten für dein verdecktes Angebot an. "
                + gg.names[gg.tradeOpp] + " sieht nur, wie viele Karten es sind.", 16, Ui.TEXT, false));
        selSummary = Ui.text(this, "", 17, Ui.GOLD, true);
        col.addView(selSummary, Ui.margins(Ui.lp(-1, -2), 0, Ui.dp(this, 6), 0, 0));
        LinearLayout r = Ui.hbox(this);
        if (gg.tieRound == 0) {
            Button cancel = Ui.smallButton(this, "Doch nicht handeln", Ui.PANEL_LIGHT);
            cancel.setOnClickListener(v -> actAs(p, "cancel", 0, null));
            r.addView(cancel, Ui.margins(new LinearLayout.LayoutParams(0, -2, 1), 0, 0, Ui.dp(this, 8), 0));
        }
        Button ok = Ui.button(this, "Verdeckt hinlegen", Ui.GREEN);
        ok.setOnClickListener(v -> actAs(p, "offer", 0, selectedCards(gg, p)));
        r.addView(ok, new LinearLayout.LayoutParams(0, -2, 1));
        col.addView(r, Ui.margins(Ui.lp(-1, -2), 0, Ui.dp(this, 6), 0, 0));
    }

    private void buildRespond(Game gg, LinearLayout col) {
        final int p = gg.tradeOpp;
        String what = gg.tradeCount + " " + Game.animalWord(gg.tradeType, gg.tradeCount);
        col.addView(Ui.text(this, gg.names[gg.current] + " bietet " + gg.names[p] + " " + gg.offerA.size() + " Geldkarte"
                + (gg.offerA.size() == 1 ? "" : "n") + " für " + what + ".", 19, Ui.GOLD, true));
        if (!isMine(p)) {
            waitText(col, who(gg, p) + " überlegt: annehmen oder dagegenbieten?");
            return;
        }
        if (viewer() != p) {
            waitText(col, "Tablet an " + gg.names[p] + " geben …");
            return;
        }
        Button acc = Ui.button(this, "Annehmen: Geld nehmen, " + what + " abgeben", Ui.BLUE);
        acc.setOnClickListener(v -> actAs(p, "accept", 0, null));
        col.addView(acc, Ui.margins(Ui.lp(-1, -2), 0, Ui.dp(this, 6), 0, 0));
        col.addView(Ui.text(this, "… oder unten Geldkarten antippen und dagegenbieten. Das höhere Gebot gewinnt, die Gebote werden getauscht.",
                15, Ui.TEXT, false), Ui.margins(Ui.lp(-1, -2), 0, Ui.dp(this, 8), 0, 0));
        selSummary = Ui.text(this, "", 17, Ui.GOLD, true);
        col.addView(selSummary, Ui.margins(Ui.lp(-1, -2), 0, Ui.dp(this, 4), 0, 0));
        Button ctr = Ui.button(this, "Verdeckt dagegenbieten", Ui.GREEN);
        ctr.setOnClickListener(v -> actAs(p, "counter", 0, selectedCards(gg, p)));
        col.addView(ctr, Ui.margins(Ui.lp(-1, -2), 0, Ui.dp(this, 6), 0, 0));
    }

    private String selectedCards(Game gg, int p) {
        List<Integer> l = new ArrayList<>();
        for (int i : sel) if (i < gg.money[p].size()) l.add(gg.money[p].get(i));
        return Game.join(l);
    }

    // ------------------------------------------------------------------ Geldleiste

    private boolean selecting(Game gg, int v) {
        return v >= 0 && v == gg.privateActor() && isMine(v)
                && (gg.phase == Game.PAY || gg.phase == Game.OFFER || gg.phase == Game.RESPOND);
    }

    private void buildMoney(Game gg) {
        moneyBox.removeAllViews();
        moneyViews.clear();
        final int v = viewer();
        if (v < 0) {
            String s = myCount() == 0 ? "Dieses Tablet schaut nur zu." : "Das Geld ist verdeckt. Zum heimlichen Ansehen links auf den eigenen Namen tippen.";
            moneyBox.addView(Ui.text(this, "🔒 " + s, 16, Ui.MUTED, false));
            return;
        }
        LinearLayout head = Ui.hbox(this);
        head.addView(Ui.text(this, "Geld von " + gg.names[v] + ": " + taler(gg.total(v)) + " (" + gg.money[v].size() + " Karten)",
                17, Ui.TEXT, true), new LinearLayout.LayoutParams(0, -2, 1));
        if (secret() && revealedFor == v && !selecting(gg, v)) {
            Button hide = Ui.smallButton(this, "Verdecken", Ui.PANEL_LIGHT);
            hide.setOnClickListener(x -> {
                revealedFor = -1;
                update();
            });
            head.addView(hide);
        }
        moneyBox.addView(head);
        if (gg.note[v] != null && !gg.note[v].isEmpty() && isMine(v)) {
            moneyBox.addView(Ui.text(this, "🔒 " + gg.note[v], 14, Ui.MUTED, false));
        }
        HorizontalScrollView hs = new HorizontalScrollView(this);
        LinearLayout cards = Ui.hbox(this);
        hs.addView(cards);
        final boolean selectable = selecting(gg, v);
        int w = Ui.dp(this, 58), h = Ui.dp(this, 82);
        for (int i = 0; i < gg.money[v].size(); i++) {
            final int idx = i;
            final Cards.MoneyCard mc = new Cards.MoneyCard(this, gg.money[v].get(i));
            mc.setSelectedCard(selectable && sel.contains(i));
            if (selectable) {
                mc.setOnClickListener(x -> {
                    if (sel.contains(idx)) sel.remove(Integer.valueOf(idx));
                    else sel.add(idx);
                    refreshSelection();
                });
            }
            moneyViews.add(mc);
            cards.addView(mc, Ui.margins(Ui.lp(w, h), 0, 0, Ui.dp(this, 4), 0));
        }
        if (gg.money[v].isEmpty()) cards.addView(Ui.text(this, "keine Geldkarten", 16, Ui.MUTED, false));
        moneyBox.addView(hs, Ui.margins(Ui.lp(-1, -2), 0, Ui.dp(this, 4), 0, 0));
        refreshSelection();
    }

    private void refreshSelection() {
        Game gg = g();
        int v = viewer();
        int sum = 0;
        for (int i = 0; i < moneyViews.size(); i++) {
            boolean s = sel.contains(i);
            moneyViews.get(i).setSelectedCard(s);
            if (s && v >= 0 && i < gg.money[v].size()) sum += gg.money[v].get(i);
        }
        if (selSummary != null) {
            selSummary.setText("Ausgewählt: " + sel.size() + " Karte" + (sel.size() == 1 ? "" : "n") + " = " + taler(sum));
        }
    }

    // ------------------------------------------------------------------ Überlagerungen

    private void hideOverlay() {
        if (overlay == null) return;
        overlay.removeAllViews();
        overlay.setVisibility(View.GONE);
        overlayKind = "";
    }

    private LinearLayout overlayPanel(String kind) {
        overlay.removeAllViews();
        overlay.setVisibility(View.VISIBLE);
        overlay.setBackgroundColor(Color.argb(240, 20, 12, 6));
        overlayKind = kind;
        LinearLayout p = Ui.panel(this);
        p.setGravity(Gravity.CENTER_HORIZONTAL);
        ScrollView sv = new ScrollView(this);
        sv.addView(p);
        overlay.addView(sv, new FrameLayout.LayoutParams(Ui.dp(this, 620), -2, Gravity.CENTER));
        return p;
    }

    /** Tablet weitergeben: nur ein Spieler soll jetzt hinschauen. */
    private void showCover(final int p, boolean forced) {
        Game gg = g();
        LinearLayout box = overlayPanel("cover");
        box.addView(centered("🔒", 54, Ui.TEXT, false));
        box.addView(centered("Tablet an " + gg.names[p] + " geben", 28, Ui.PLAYER[p % 6], true));
        String why;
        switch (forced ? gg.phase : -1) {
            case Game.PAY:
                why = gg.names[p] + " muss " + taler(gg.amount) + " bezahlen.";
                break;
            case Game.OFFER:
                why = gg.names[p] + " legt verdeckt Geld für den Tierhandel hin.";
                break;
            case Game.RESPOND:
                why = gg.names[p] + " entscheidet über das Angebot von " + gg.names[gg.current] + ".";
                break;
            default:
                why = gg.names[p] + " möchte heimlich das eigene Geld ansehen.";
        }
        box.addView(centered(why + "\nAlle anderen bitte wegschauen!", 18, Ui.TEXT, false));
        box.addView(Ui.spacer(this, 14));
        Button show = Ui.button(this, "Ich bin " + gg.names[p] + " – Geld zeigen", Ui.GREEN);
        show.setOnClickListener(v -> {
            revealedFor = p;
            hideOverlay();
            update();
        });
        box.addView(show, Ui.lp(-1, -2));
        if (!forced) {
            Button cancel = Ui.button(this, "Abbrechen", Ui.PANEL_LIGHT);
            cancel.setOnClickListener(v -> hideOverlay());
            box.addView(cancel, Ui.margins(Ui.lp(-1, -2), 0, Ui.dp(this, 8), 0, 0));
        }
    }

    private void showLog() {
        Game gg = g();
        LinearLayout box = overlayPanel("log");
        box.addView(Ui.text(this, "Verlauf", 24, Ui.GOLD, true));
        for (int i = gg.log.size() - 1; i >= 0; i--) {
            box.addView(Ui.text(this, "• " + gg.log.get(i), 15, Ui.TEXT, false), Ui.margins(Ui.lp(-1, -2), 0, Ui.dp(this, 4), 0, 0));
        }
        Button close = Ui.button(this, "Schließen", Ui.PANEL_LIGHT);
        close.setOnClickListener(v -> hideOverlay());
        box.addView(close, Ui.margins(Ui.lp(-1, -2), 0, Ui.dp(this, 12), 0, 0));
    }

    private void showOver() {
        Game gg = g();
        LinearLayout box = overlayPanel("over");
        List<Integer> rank = gg.ranking();
        box.addView(centered("🏆 " + gg.names[rank.get(0)] + " gewinnt!", 30, Ui.GOLD, true));
        box.addView(Ui.spacer(this, 8));
        int place = 0, lastScore = -1;
        for (int i = 0; i < rank.size(); i++) {
            int p = rank.get(i);
            if (gg.score(p) != lastScore) place = i + 1;
            lastScore = gg.score(p);
            LinearLayout r = Ui.vbox(this);
            r.setBackground(Ui.round(Ui.PANEL_LIGHT, Ui.dp(this, 8)));
            int pad = Ui.dp(this, 8);
            r.setPadding(pad, pad, pad, pad);
            r.addView(Ui.text(this, place + ". " + gg.names[p] + " – " + String.format(java.util.Locale.GERMANY, "%,d", gg.score(p)) + " Punkte",
                    20, Ui.PLAYER[p % 6], true));
            StringBuilder s = new StringBuilder();
            int sum = 0;
            for (int t : gg.types) {
                if (gg.animals[p][t] == 4) {
                    s.append(Game.EMOJI[t]).append(' ').append(Game.NAME[t]).append(' ').append(Game.VALUE[t]).append("   ");
                    sum += Game.VALUE[t];
                }
            }
            int q = gg.quartets(p);
            r.addView(Ui.text(this, q == 0 ? "kein Viererpack" : s.toString().trim(), 16, Ui.TEXT, false));
            r.addView(Ui.text(this, q == 0 ? "0 Punkte" : sum + " × " + q + " Viererpack" + (q == 1 ? "" : "s") + " = " + gg.score(p)
                    + " Punkte · Geld übrig: " + taler(gg.total(p)), 14, Ui.MUTED, false));
            box.addView(r, Ui.margins(Ui.lp(-1, -2), 0, Ui.dp(this, 6), 0, 0));
        }
        box.addView(Ui.spacer(this, 10));
        LinearLayout buttons = Ui.hbox(this);
        Button look = Ui.smallButton(this, "Spielfeld ansehen", Ui.PANEL_LIGHT);
        look.setOnClickListener(v -> {
            overDismissed = true;
            hideOverlay();
        });
        buttons.addView(look, Ui.margins(new LinearLayout.LayoutParams(0, -2, 1), 0, 0, Ui.dp(this, 8), 0));
        if (!net()) {
            Button again = Ui.smallButton(this, "Neues Spiel", Ui.GREEN);
            again.setOnClickListener(v -> {
                game = null;
                clearSave();
                showSetup();
            });
            buttons.addView(again, new LinearLayout.LayoutParams(0, -2, 1));
        } else if (session.isHost) {
            Button again = Ui.smallButton(this, "Neue Runde", Ui.GREEN);
            again.setOnClickListener(v -> {
                overDismissed = false;
                session.startGame();
            });
            buttons.addView(again, new LinearLayout.LayoutParams(0, -2, 1));
        } else {
            buttons.addView(Ui.text(this, "Der Gastgeber kann eine neue Runde starten.", 14, Ui.MUTED, false),
                    new LinearLayout.LayoutParams(0, -2, 1));
        }
        box.addView(buttons, Ui.lp(-1, -2));
    }

    private void confirmLeave() {
        if (session != null) {
            new AlertDialog.Builder(this)
                    .setTitle("WLAN-Spiel verlassen?")
                    .setMessage(session.isHost
                            ? "Du bist Gastgeber. Wenn du gehst, endet das Spiel für alle."
                            : "Du kannst später über „WLAN-Spiel beitreten“ wieder einsteigen.")
                    .setPositiveButton("Ja, verlassen", (d, w) -> {
                        leaveSession();
                        showStart();
                    })
                    .setNegativeButton("Bleiben", null)
                    .show();
            return;
        }
        new AlertDialog.Builder(this)
                .setTitle("Zum Hauptmenü?")
                .setMessage("Das Spiel wird gespeichert. Mit „Weiterspielen“ geht es später genau hier weiter.")
                .setPositiveButton("Ja, zum Hauptmenü", (d, w) -> {
                    save();
                    game = null;
                    showStart();
                })
                .setNegativeButton("Weiterspielen", null)
                .show();
    }

    // ================================================================== Computer-Spieler

    private boolean hasCpu(Game gg) {
        for (boolean c : gg.cpu) if (c) return true;
        return false;
    }

    private void scheduleAi(long delay) {
        main.removeCallbacks(aiTick);
        Game gg = g();
        if (gg == null || gg.phase == Game.OVER || !hasCpu(gg)) return;
        if (net() && !session.isHost) return;
        main.postDelayed(aiTick, delay);
    }

    private void aiStep() {
        if (!"game".equals(screen)) return;
        Game gg = g();
        if (gg == null) return;
        long now = SystemClock.uptimeMillis();
        if (gg.bidSerial != lastSerial) {
            lastSerial = gg.bidSerial;
            lastBidTime = now;
        }
        long ms = now - lastBidTime;
        if (net()) {
            if (session.isHost && session.cpuStep(rnd, ms)) scheduleAi(600);
            return;
        }
        Ai.Step s = Ai.next(game, rnd, ms);
        if (s == null) return;
        if (s.isWait()) {
            scheduleAi(500);
            return;
        }
        String err = game.act(s.p, s.m.a, s.m.v, s.m.cards);
        if (err != null) return;
        save();
        update();
    }

    // ================================================================== WLAN

    private void leaveSession() {
        if (session != null) {
            session.setListener(null);
            session.close();
            session = null;
        }
        nsd.unregister();
        revealedFor = -1;
    }

    private void hostGame(List<String> names, List<Integer> cpu, int length, boolean open, long seed) {
        try {
            session = Session.host(names, cpu, length, open, seed, device, poster, Connection.PORT);
        } catch (IOException e) {
            toast("WLAN-Spiel konnte nicht geöffnet werden: " + e.getMessage());
            return;
        }
        session.setListener(this);
        revealedFor = -1;
        nsd.register("Viehmarkt – " + names.get(0), session.port());
        showLobby();
    }

    @Override
    public void onChanged() {
        if (session == null) return;
        Game v = session.view();
        if (v != null) {
            if ("game".equals(screen)) update();
            else if ("lobby".equals(screen)) showGame();
        } else if ("lobby".equals(screen)) {
            showLobby();
        }
    }

    @Override
    public void onMessage(String text) {
        if (text != null && !text.isEmpty()) toast(text);
    }

    private void showLobby() {
        screen = "lobby";
        root.removeAllViews();
        LinearLayout box = Ui.vbox(this);
        int pad = Ui.dp(this, 24);
        box.setPadding(pad, pad, pad, pad);
        box.addView(Ui.text(this, "WLAN-Spiel", 30, Ui.GOLD, true));
        if (session.isHost) {
            String ip = NsdHelper.localIp();
            box.addView(Ui.text(this, "Die anderen tippen auf ihrem Tablet auf „WLAN-Spiel beitreten“. "
                    + "Taucht dieses Spiel dort nicht auf, die Adresse eintippen: "
                    + (ip == null ? "(kein WLAN gefunden)" : ip), 17, Ui.TEXT, false));
        } else {
            String st = session.status();
            box.addView(Ui.text(this, st.isEmpty() ? "Verbunden. Warte, bis der Gastgeber das Spiel startet …" : st,
                    17, Ui.TEXT, false));
        }
        box.addView(Ui.spacer(this, 12));
        LinearLayout panel = Ui.panel(this);
        List<String[]> ps = session.lobbyPlayers();
        panel.addView(Ui.text(this, "Dabei sind (" + ps.size() + " von höchstens " + Session.MAX_PLAYERS + "):", 18, Ui.TEXT, true));
        for (int i = 0; i < ps.size(); i++) {
            LinearLayout r = Ui.hbox(this);
            View chip = new View(this);
            chip.setBackground(Ui.roundStroke(Ui.PLAYER[i % 6], Ui.dp(this, 12), Ui.dp(this, 2), Color.BLACK));
            r.addView(chip, Ui.margins(Ui.lp(Ui.dp(this, 24), Ui.dp(this, 24)), 0, 0, Ui.dp(this, 10), 0));
            r.addView(Ui.text(this, ps.get(i)[0] + "  (" + ps.get(i)[1] + ")", 18, Ui.TEXT, false));
            panel.addView(r, Ui.margins(Ui.lp(-1, -2), 0, Ui.dp(this, 8), 0, 0));
        }
        panel.addView(Ui.text(this, session.lobbyRules(), 15, Ui.MUTED, false), Ui.margins(Ui.lp(-1, -2), 0, Ui.dp(this, 12), 0, 0));
        box.addView(panel, Ui.lp(Ui.dp(this, 600), -2));
        box.addView(Ui.spacer(this, 16));
        LinearLayout buttons = Ui.hbox(this);
        Button leave = Ui.button(this, "Verlassen", Ui.PANEL_LIGHT);
        leave.setOnClickListener(v -> confirmLeave());
        buttons.addView(leave, Ui.margins(Ui.lp(Ui.dp(this, 180), -2), 0, 0, Ui.dp(this, 12), 0));
        if (session.isHost) {
            Button start = Ui.button(this, "Spiel starten", Ui.GREEN);
            start.setEnabled(session.canStart());
            start.setOnClickListener(v -> session.startGame());
            buttons.addView(start, Ui.lp(Ui.dp(this, 260), -2));
        } else if (!session.isConnected() && !session.wasRejected()) {
            Button again = Ui.button(this, "Neu verbinden", Ui.BLUE);
            again.setOnClickListener(v -> session.connect());
            buttons.addView(again, Ui.lp(Ui.dp(this, 260), -2));
        }
        box.addView(buttons);
        if (session.isHost && !session.canStart()) {
            box.addView(Ui.text(this, "„Spiel starten“ geht, sobald mindestens ein anderes Tablet beigetreten ist.", 14, Ui.MUTED, false),
                    Ui.margins(Ui.lp(-1, -2), 0, Ui.dp(this, 8), 0, 0));
        }
        ScrollView sv = new ScrollView(this);
        sv.addView(box);
        root.addView(sv);
    }

    private int joinCount = 1;

    private void showJoin() {
        screen = "join";
        root.removeAllViews();
        LinearLayout box = Ui.vbox(this);
        int pad = Ui.dp(this, 24);
        box.setPadding(pad, pad, pad, pad);
        box.addView(Ui.text(this, "WLAN-Spiel beitreten", 30, Ui.GOLD, true));
        box.addView(Ui.spacer(this, 10));
        box.addView(Ui.text(this, "Wie viele Spieler sitzen an diesem Tablet?", 18, Ui.TEXT, true));
        LinearLayout counts = Ui.hbox(this);
        final List<EditText> edits = new ArrayList<>();
        final LinearLayout namesBox = Ui.vbox(this);
        for (int c = 1; c <= 4; c++) {
            final int cc = c;
            Button b = Ui.smallButton(this, String.valueOf(c), joinCount == c ? Ui.GOLD : Ui.PANEL_LIGHT);
            b.setOnClickListener(v -> {
                for (int i = 0; i < edits.size(); i++) prefs.edit().putString("netname" + i, edits.get(i).getText().toString()).apply();
                joinCount = cc;
                nsd.stopDiscovery();
                showJoin();
            });
            counts.addView(b, Ui.margins(Ui.lp(Ui.dp(this, 56), -2), 0, 0, Ui.dp(this, 8), 0));
        }
        box.addView(counts, Ui.margins(Ui.lp(-2, -2), 0, Ui.dp(this, 6), 0, Ui.dp(this, 8)));
        for (int i = 0; i < joinCount; i++) {
            EditText e = Ui.edit(this, prefs.getString("netname" + i, i == 0 ? prefs.getString("netname", "") : ""), "Name von Spieler " + (i + 1));
            edits.add(e);
            namesBox.addView(e, Ui.margins(Ui.lp(Ui.dp(this, 400), -2), 0, Ui.dp(this, 6), 0, 0));
        }
        box.addView(namesBox, Ui.margins(Ui.lp(-2, -2), 0, 0, 0, Ui.dp(this, 16)));
        box.addView(Ui.text(this, "Gefundene Spiele im WLAN:", 18, Ui.TEXT, true));
        final LinearLayout found = Ui.vbox(this);
        final TextView none = Ui.text(this, "Suche läuft … (Das Gastgeber-Tablet muss „Spiel im WLAN öffnen“ gedrückt haben.)", 15, Ui.MUTED, false);
        found.addView(none);
        box.addView(found, Ui.margins(Ui.lp(Ui.dp(this, 560), -2), 0, Ui.dp(this, 6), 0, Ui.dp(this, 16)));
        box.addView(Ui.text(this, "Oder Adresse des Gastgebers eintippen:", 18, Ui.TEXT, true));
        LinearLayout row = Ui.hbox(this);
        final EditText ip = Ui.edit(this, prefs.getString("lastip", ""), "z. B. 192.168.178.20");
        ip.setInputType(InputType.TYPE_CLASS_PHONE);
        row.addView(ip, Ui.margins(Ui.lp(Ui.dp(this, 300), -2), 0, 0, Ui.dp(this, 10), 0));
        Button connect = Ui.button(this, "Verbinden", Ui.GREEN);
        connect.setOnClickListener(v -> {
            String a = ip.getText().toString().trim();
            if (a.isEmpty()) {
                toast("Bitte eine Adresse eintippen.");
                return;
            }
            prefs.edit().putString("lastip", a).apply();
            joinGame(a, edits);
        });
        row.addView(connect, Ui.lp(Ui.dp(this, 200), -2));
        box.addView(row, Ui.margins(Ui.lp(-2, -2), 0, Ui.dp(this, 6), 0, Ui.dp(this, 20)));
        Button back = Ui.button(this, "Zurück", Ui.PANEL_LIGHT);
        back.setOnClickListener(v -> {
            nsd.stopDiscovery();
            showStart();
        });
        box.addView(back, Ui.lp(Ui.dp(this, 180), -2));
        ScrollView sv = new ScrollView(this);
        sv.addView(box);
        root.addView(sv);

        nsd.discover(games -> {
            if (!"join".equals(screen)) return;
            found.removeAllViews();
            if (games.isEmpty()) found.addView(none);
            for (final Map.Entry<String, String> e : games.entrySet()) {
                Button b = Ui.button(MainActivity.this, e.getKey(), Ui.BLUE);
                b.setOnClickListener(v -> joinGame(e.getValue(), edits));
                found.addView(b, Ui.margins(Ui.lp(-1, -2), 0, Ui.dp(MainActivity.this, 6), 0, 0));
            }
        });
    }

    private void joinGame(String address, List<EditText> edits) {
        List<String> names = new ArrayList<>();
        SharedPreferences.Editor ed = prefs.edit();
        for (int i = 0; i < edits.size(); i++) {
            String n = edits.get(i).getText().toString().trim();
            ed.putString("netname" + i, n);
            if (n.isEmpty()) n = "Spieler " + (i + 1);
            names.add(n);
        }
        ed.apply();
        nsd.stopDiscovery();
        session = Session.join(address, names, device, poster);
        session.setListener(this);
        revealedFor = -1;
        showLobby();
    }
}
