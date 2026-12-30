package de.bb6.kreuzwuerfel;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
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

import org.json.JSONObject;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.UUID;

import de.bb6.kreuzwuerfel.game.Ai;
import de.bb6.kreuzwuerfel.game.Board;
import de.bb6.kreuzwuerfel.game.Game;
import de.bb6.kreuzwuerfel.game.Sheet;
import de.bb6.kreuzwuerfel.net.Connection;
import de.bb6.kreuzwuerfel.net.NsdHelper;
import de.bb6.kreuzwuerfel.net.Session;
import de.bb6.kreuzwuerfel.ui.DiceView;
import de.bb6.kreuzwuerfel.ui.SheetView;
import de.bb6.kreuzwuerfel.ui.Ui;

public class MainActivity extends Activity implements Session.Listener {

    /** Die laufende Partie an einem Tablet (überlebt das Drehen des Bildschirms). */
    private static Game game;
    /** Laufendes WLAN-Spiel (null = Spiel nur an einem Tablet). */
    private static Session session;

    private NsdHelper nsd;
    private String device;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Session.Poster poster = main::post;
    private final Random rnd = new Random();

    private SharedPreferences prefs;
    private FrameLayout root;
    private String screen = "", prevScreen = "";
    private boolean demo;

    // Anzeige-Einstellungen (nur dieses Tablet)
    private boolean hideScore, showLegal;

    // Spielbildschirm
    private LinearLayout playersBox, actionBox;
    private TextView infoView, messageView;
    private SheetView sheetView;
    private DiceView diceView;
    private FrameLayout overlay;
    private String overlayKind = "";
    private boolean overDismissed;
    private int pending = Sheet.PASS;
    private int viewer = -1, seenTurn = -1;
    private String stepKey = "";
    private final Runnable aiTick = this::aiStep;

    // Vorauswahl
    private boolean setupWifi, setupThree, setupSix;
    private int setupCount = 2, setupVariant;
    private final List<String> setupNames = new ArrayList<>();
    private final List<Integer> setupCpu = new ArrayList<>(); // 0 Mensch, 1 gemütlich, 2 schlau

    // Punktezettel für echte Würfel
    private Sheet pad;
    private boolean[] padClosed = new boolean[4];
    private final List<String> padUndo = new ArrayList<>();

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        prefs = getSharedPreferences("kreuzwuerfel", MODE_PRIVATE);
        device = prefs.getString("device", null);
        if (device == null) {
            device = UUID.randomUUID().toString();
            prefs.edit().putString("device", device).apply();
        }
        Ui.theme(prefs.getBoolean("dark", false));
        hideScore = prefs.getBoolean("hide", false);
        showLegal = prefs.getBoolean("legal", true);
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
            startDemo(d, getIntent().getIntExtra("variant", 0));
        } else if (game != null) {
            showGame();
        } else {
            showStart();
        }
    }

    /** Nur für automatische Tests: öffnet direkt eine vorbereitete Spielsituation. */
    private void startDemo(String mode, int variant) {
        demo = true;
        if ("lobby".equals(mode)) {
            hostGame(Arrays.asList("Anna", "Clara"), Arrays.asList(0, 2), variant, false, false, 7);
            return;
        }
        game = new Game(new String[]{"Anna", "Ben", "Clara"}, new int[]{2, 1, 2}, variant, false, false, 5);
        Random r = new Random(5);
        int until = "over".equals(mode) ? 999 : 13;
        while (game.phase != Game.OVER && !(game.turns >= until && game.phase == Game.ROLL && game.current == 0)) Ai.step(game, r);
        boolean two = "zwei".equals(mode);
        game.level = new int[]{0, two ? 0 : 1, 2};
        game.cpu = new boolean[]{false, !two, true};
        showGame();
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
                if (overlay != null && overlay.getVisibility() == View.VISIBLE && !"over".equals(overlayKind)) {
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
            case "rules":
                closeRules();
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

    private void actAs(int p, String a, int v) {
        pending = Sheet.PASS;
        if (net()) {
            session.act(p, a, v);
            return;
        }
        String err = game.act(p, a, v);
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

    private TextView centered(String s, float sp, int color, boolean bold) {
        TextView t = Ui.text(this, s, sp, color, bold);
        t.setGravity(Gravity.CENTER);
        return t;
    }

    /** Ein Schalter als Knopf mit Häkchen. */
    private Button toggle(String text, boolean on, View.OnClickListener l) {
        Button b = Ui.smallButton(this, (on ? "☑  " : "☐  ") + text, Ui.PANEL_LIGHT);
        b.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        int p = Ui.dp(this, 10);
        b.setPadding(p, p / 2, p, p / 2);
        b.setOnClickListener(l);
        return b;
    }

    private void displayToggles(LinearLayout box, Runnable refresh) {
        int m = Ui.dp(this, 6);
        box.addView(toggle("Dunkles Design", Ui.dark, v -> {
            Ui.theme(!Ui.dark);
            prefs.edit().putBoolean("dark", Ui.dark).apply();
            root.setBackgroundColor(Ui.BG);
            refresh.run();
        }), Ui.margins(Ui.lp(-1, -2), 0, m, 0, 0));
        box.addView(toggle("Punktestand verbergen", hideScore, v -> {
            hideScore = !hideScore;
            prefs.edit().putBoolean("hide", hideScore).apply();
            refresh.run();
        }), Ui.margins(Ui.lp(-1, -2), 0, m, 0, 0));
        box.addView(toggle("Mögliche Felder hervorheben", showLegal, v -> {
            showLegal = !showLegal;
            prefs.edit().putBoolean("legal", showLegal).apply();
            refresh.run();
        }), Ui.margins(Ui.lp(-1, -2), 0, m, 0, 0));
    }

    // ================================================================== Start

    private void showStart() {
        screen = "start";
        prevScreen = "";
        main.removeCallbacks(aiTick);
        root.removeAllViews();
        LinearLayout box = Ui.vbox(this);
        box.setGravity(Gravity.CENTER_HORIZONTAL);
        int pd = Ui.dp(this, 16);
        box.setPadding(pd, pd, pd, pd);
        box.addView(centered("🎲 Kreuzwürfel", 44, Ui.GOLD, true));
        box.addView(centered("Würfeln, ankreuzen, Reihen schließen!", 18, Ui.MUTED, false));
        box.addView(Ui.spacer(this, 16));

        final Game saved = game != null ? game : loadSaved();
        if (saved != null && saved.phase != Game.OVER) {
            startButton(box, "Weiterspielen", Ui.GREEN, () -> {
                game = saved;
                showGame();
            });
        }
        startButton(box, "Neues Spiel", Ui.GOLD, this::showSetup);
        startButton(box, "WLAN-Spiel beitreten", Ui.BLUE, this::showJoin);
        startButton(box, "Punktezettel für echte Würfel", Ui.BLUE, this::showPadSetup);
        startButton(box, "Spielregeln", Ui.PANEL_LIGHT, this::showRules);

        ScrollView sv = new ScrollView(this);
        sv.setFillViewport(true);
        FrameLayout center = new FrameLayout(this);
        center.addView(box, new FrameLayout.LayoutParams(-2, -2, Gravity.CENTER));
        sv.addView(center);
        root.addView(sv);
    }

    private void startButton(LinearLayout box, String text, int color, Runnable r) {
        Button b = Ui.button(this, text, color);
        b.setOnClickListener(v -> r.run());
        box.addView(b, Ui.margins(Ui.lp(Ui.dp(this, 360), -2), 0, 0, 0, Ui.dp(this, 10)));
    }

    // ================================================================== Vorauswahl

    private static final String[] DEFAULT_NAMES = {"Anna", "Ben", "Clara", "David", "Emma", "Felix"};

    private void loadSetup() {
        if (!setupNames.isEmpty()) return;
        for (int i = 0; i < 6; i++) {
            setupNames.add(prefs.getString("name" + i, DEFAULT_NAMES[i]));
            setupCpu.add(prefs.getInt("level" + i, i == 1 ? 1 : 0));
        }
        setupCount = prefs.getInt("count", 2);
        setupVariant = prefs.getInt("variant", 0);
        setupThree = prefs.getBoolean("three", false);
        setupSix = prefs.getBoolean("six", false);
    }

    /** Variante und Spielregel-Schalter (für Spiel und Punktezettel gleich). */
    private void variantPanel(LinearLayout box, Runnable refresh) {
        box.addView(Ui.text(this, "Variante", 18, Ui.TEXT, true));
        LinearLayout row = null;
        for (int id = 0; id < Board.VARIANTS; id++) {
            // Standard steht allein, danach immer zwei nebeneinander
            if (id == 0 || id % 2 == 1) {
                row = Ui.hbox(this);
                box.addView(row, Ui.margins(Ui.lp(-1, -2), 0, Ui.dp(this, 5), 0, 0));
            }
            final int vid = id;
            Button b = Ui.smallButton(this, Board.NAME[id], setupVariant == id ? Ui.GOLD : Ui.PANEL_LIGHT);
            b.setOnClickListener(x -> {
                setupVariant = vid;
                refresh.run();
            });
            row.addView(b, Ui.margins(new LinearLayout.LayoutParams(0, -2, 1), id > 0 && id % 2 == 0 ? Ui.dp(this, 6) : 0, 0, 0, 0));
        }
        box.addView(Ui.text(this, Board.INFO[setupVariant], 15, Ui.MUTED, false), Ui.margins(Ui.lp(-1, -2), 0, Ui.dp(this, 6), 0, Ui.dp(this, 8)));
        box.addView(Ui.text(this, "Regeln", 18, Ui.TEXT, true));
        box.addView(toggle("Längeres Spiel: Ende erst nach 3 geschlossenen Reihen", setupThree, v -> {
            setupThree = !setupThree;
            refresh.run();
        }), Ui.margins(Ui.lp(-1, -2), 0, Ui.dp(this, 6), 0, 0));
        if (Board.of(setupVariant).need(false) == 7) {
            box.addView(Ui.text(this, "Bei „Doppelt“ braucht man immer 7 Kreuze für die letzte Zahl.", 14, Ui.MUTED, false),
                    Ui.margins(Ui.lp(-1, -2), 0, Ui.dp(this, 6), 0, 0));
        } else {
            box.addView(toggle("Letzte Zahl erst ab 6 Kreuzen (statt 5)", setupSix, v -> {
                setupSix = !setupSix;
                refresh.run();
            }), Ui.margins(Ui.lp(-1, -2), 0, Ui.dp(this, 6), 0, 0));
        }
    }

    private int setupScroll;

    private void showSetup() {
        screen = "setup";
        loadSetup();
        root.removeAllViews();
        LinearLayout box = Ui.vbox(this);
        int pd = Ui.dp(this, 16);
        box.setPadding(pd, pd, pd, pd);
        box.addView(Ui.text(this, "Neues Spiel", 28, Ui.GOLD, true));
        box.addView(Ui.spacer(this, 8));
        LinearLayout cols = Ui.hbox(this);
        cols.setGravity(Gravity.TOP);
        box.addView(cols);
        LinearLayout left = Ui.panel(this);
        cols.addView(left, Ui.margins(new LinearLayout.LayoutParams(0, -2, 1), 0, 0, Ui.dp(this, 10), 0));
        LinearLayout right = Ui.panel(this);
        cols.addView(right, new LinearLayout.LayoutParams(0, -2, 1));
        final ScrollView sv = new ScrollView(this);
        final Runnable again = () -> {
            keepNames(left);
            setupScroll = sv.getScrollY();
            showSetup();
        };

        left.addView(Ui.text(this, "Wo wird gespielt?", 18, Ui.TEXT, true));
        LinearLayout mode = Ui.hbox(this);
        String[] modes = {"An einem Tablet", "Mehrere Tablets (WLAN)"};
        for (int i = 0; i < 2; i++) {
            final boolean wifi = i == 1;
            Button b = Ui.smallButton(this, modes[i], setupWifi == wifi ? Ui.GOLD : Ui.PANEL_LIGHT);
            b.setOnClickListener(v -> {
                setupWifi = wifi;
                if (wifi && setupCount > 5) setupCount = 5;
                if (!wifi && setupCount < 2) setupCount = 2;
                again.run();
            });
            mode.addView(b, Ui.margins(new LinearLayout.LayoutParams(0, -2, 1), 0, 0, i == 0 ? Ui.dp(this, 8) : 0, 0));
        }
        left.addView(mode, Ui.margins(Ui.lp(-1, -2), 0, Ui.dp(this, 6), 0, Ui.dp(this, 12)));
        left.addView(Ui.text(this, setupWifi ? "Wie viele Spieler sitzen an DIESEM Tablet?" : "Wie viele Spieler?", 18, Ui.TEXT, true));
        LinearLayout counts = Ui.hbox(this);
        for (int c = setupWifi ? 1 : 2; c <= (setupWifi ? 5 : 6); c++) {
            final int cc = c;
            Button b = Ui.smallButton(this, String.valueOf(c), setupCount == c ? Ui.GOLD : Ui.PANEL_LIGHT);
            b.setOnClickListener(v -> {
                setupCount = cc;
                again.run();
            });
            counts.addView(b, Ui.margins(Ui.lp(Ui.dp(this, 56), -2), 0, 0, Ui.dp(this, 8), 0));
        }
        left.addView(counts, Ui.margins(Ui.lp(-2, -2), 0, Ui.dp(this, 6), 0, Ui.dp(this, 10)));
        for (int i = 0; i < setupCount; i++) {
            final int idx = i;
            LinearLayout r = Ui.hbox(this);
            r.addView(chip(i), Ui.margins(Ui.lp(Ui.dp(this, 22), Ui.dp(this, 22)), 0, 0, Ui.dp(this, 10), 0));
            EditText e = Ui.edit(this, setupNames.get(i), "Name");
            e.setTag("name" + i);
            r.addView(e, Ui.margins(new LinearLayout.LayoutParams(0, -2, 1), 0, 0, Ui.dp(this, 8), 0));
            int lvl = setupCpu.get(i);
            Button t = Ui.smallButton(this, lvl == 0 ? "🙂 Mensch" : "🤖 Computer\n" + Game.levelName(lvl),
                    lvl == 0 ? Ui.GREEN : lvl == 1 ? Ui.BLUE : Color.parseColor("#7A4FB0"));
            t.setOnClickListener(v -> {
                setupCpu.set(idx, (setupCpu.get(idx) + 1) % 3);
                again.run();
            });
            r.addView(t, Ui.lp(Ui.dp(this, 150), -2));
            left.addView(r, Ui.margins(Ui.lp(-1, -2), 0, Ui.dp(this, 6), 0, 0));
        }
        left.addView(Ui.text(this, setupWifi ? "Die anderen Tablets tippen später auf „WLAN-Spiel beitreten“. Dort können auch mehrere Spieler an einem Tablet sitzen."
                : "Auf „Mensch“ tippen macht daraus einen Computer: erst gemütlich, dann schlau.", 14, Ui.MUTED, false),
                Ui.margins(Ui.lp(-1, -2), 0, Ui.dp(this, 10), 0, Ui.dp(this, 10)));
        left.addView(Ui.text(this, "Anzeige auf diesem Tablet", 18, Ui.TEXT, true));
        displayToggles(left, again);
        variantPanel(right, again);

        box.addView(Ui.spacer(this, 12));
        LinearLayout buttons = Ui.hbox(this);
        Button back = Ui.button(this, "Zurück", Ui.PANEL_LIGHT);
        back.setOnClickListener(v -> showStart());
        buttons.addView(back, Ui.margins(Ui.lp(Ui.dp(this, 160), -2), 0, 0, Ui.dp(this, 12), 0));
        Button go = Ui.button(this, setupWifi ? "Spiel im WLAN öffnen" : "Los geht’s!", Ui.GREEN);
        go.setOnClickListener(v -> {
            keepNames(left);
            startFromSetup();
        });
        buttons.addView(go, Ui.lp(Ui.dp(this, 300), -2));

        LinearLayout all = Ui.vbox(this);
        sv.addView(box);
        all.addView(sv, new LinearLayout.LayoutParams(-1, 0, 1));
        all.addView(buttons, Ui.margins(Ui.lp(-1, -2), pd, Ui.dp(this, 6), pd, Ui.dp(this, 8)));
        root.addView(all);
        final int y = setupScroll;
        setupScroll = 0;
        sv.post(() -> sv.scrollTo(0, y));
    }

    private View chip(int i) {
        View c = new View(this);
        c.setBackground(Ui.roundStroke(Ui.PLAYER[i % 6], Ui.dp(this, 12), Ui.dp(this, 1), Ui.MUTED));
        return c;
    }

    private void keepNames(LinearLayout left) {
        for (int i = 0; i < 6; i++) {
            View v = left.findViewWithTag("name" + i);
            if (v instanceof EditText) setupNames.set(i, ((EditText) v).getText().toString());
        }
    }

    private void saveRules() {
        prefs.edit().putInt("variant", setupVariant).putBoolean("three", setupThree).putBoolean("six", setupSix).apply();
    }

    private void startFromSetup() {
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
        if (!human) {
            toast("Mindestens ein Spieler muss ein Mensch sein.");
            return;
        }
        ed.putInt("count", setupCount).apply();
        saveRules();
        overDismissed = false;
        if (setupWifi) {
            hostGame(names, cpu, setupVariant, setupThree, setupSix, System.nanoTime());
            return;
        }
        int[] lv = new int[names.size()];
        for (int i = 0; i < lv.length; i++) lv[i] = cpu.get(i);
        game = new Game(names.toArray(new String[0]), lv, setupVariant, setupThree, setupSix, System.nanoTime());
        save();
        showGame();
    }

    // ================================================================== Punktezettel für echte Würfel

    private void showPadSetup() {
        screen = "padsetup";
        loadSetup();
        root.removeAllViews();
        LinearLayout box = Ui.vbox(this);
        int pd = Ui.dp(this, 16);
        box.setPadding(pd, pd, pd, pd);
        box.addView(Ui.text(this, "Punktezettel für echte Würfel", 28, Ui.GOLD, true));
        box.addView(Ui.text(this, "Ihr würfelt am Tisch, jeder kreuzt auf seinem Tablet an. Die App prüft die Reihenfolge und rechnet die Punkte aus.",
                16, Ui.TEXT, false));
        LinearLayout cols = Ui.hbox(this);
        cols.setGravity(Gravity.TOP);
        LinearLayout left = Ui.panel(this), right = Ui.panel(this);
        cols.addView(left, Ui.margins(new LinearLayout.LayoutParams(0, -2, 1.2f), 0, 0, Ui.dp(this, 10), 0));
        cols.addView(right, new LinearLayout.LayoutParams(0, -2, 1));
        box.addView(cols, Ui.margins(Ui.lp(-1, -2), 0, Ui.dp(this, 10), 0, Ui.dp(this, 12)));
        variantPanel(left, this::showPadSetup);
        right.addView(Ui.text(this, "Anzeige auf diesem Tablet", 18, Ui.TEXT, true));
        displayToggles(right, this::showPadSetup);
        right.addView(Ui.spacer(this, 14));
        if (prefs.getString("pad", null) != null) {
            Button cont = Ui.button(this, "Letzten Zettel fortsetzen", Ui.BLUE);
            cont.setOnClickListener(v -> {
                padReveal = false;
                if (loadPad(prefs.getString("pad", ""))) showPad();
            });
            right.addView(cont, Ui.margins(Ui.lp(-1, -2), 0, 0, 0, Ui.dp(this, 8)));
        }
        Button go = Ui.button(this, "Neuer Punktezettel", Ui.GREEN);
        go.setOnClickListener(v -> {
            saveRules();
            newPad();
        });
        right.addView(go, Ui.margins(Ui.lp(-1, -2), 0, 0, 0, Ui.dp(this, 8)));
        Button back = Ui.button(this, "Zurück", Ui.PANEL_LIGHT);
        back.setOnClickListener(v -> showStart());
        right.addView(back, Ui.lp(-1, -2));
        ScrollView sv = new ScrollView(this);
        sv.addView(box);
        root.addView(sv);
    }

    private boolean padThree, padSix;
    /** Verborgene Punkte zeigen, weil am Tisch Schluss ist (z. B. 4. Fehlwurf bei jemand anderem). */
    private boolean padReveal;

    private void newPad() {
        pad = new Sheet(Board.of(setupVariant));
        padThree = setupThree;
        padSix = setupSix;
        padClosed = new boolean[4];
        padUndo.clear();
        padReveal = false;
        showPad();
    }

    private String padState() {
        StringBuilder b = new StringBuilder().append(pad.board.variant).append(padThree ? 1 : 0).append(padSix ? 1 : 0);
        for (boolean c : padClosed) b.append(c ? 1 : 0);
        return b.append(pad).toString();
    }

    private boolean loadPad(String s) {
        try {
            Sheet h = Sheet.parse(Board.of(s.charAt(0) - '0'), s.substring(7));
            padThree = s.charAt(1) == '1';
            padSix = s.charAt(2) == '1';
            boolean[] c = new boolean[4];
            for (int r = 0; r < 4; r++) c[r] = s.charAt(3 + r) == '1';
            padClosed = c;
            pad = h;
            return true;
        } catch (RuntimeException e) {
            return false;
        }
    }

    private void padChange(Runnable r) {
        padUndo.add(padState());
        r.run();
        showPad();
    }

    private void showPad() {
        screen = "pad";
        prefs.edit().putString("pad", padState()).apply();
        root.removeAllViews();
        LinearLayout box = Ui.vbox(this);
        int pd = Ui.dp(this, 8);
        box.setPadding(pd, pd, pd, pd);
        int shut = 0;
        for (int r = 0; r < 4; r++) if (padClosed[r] || pad.lock[r]) shut++;
        boolean over = shut >= (padThree ? 3 : 2) || pad.miss >= Sheet.MAX_MISS;
        LinearLayout top = Ui.hbox(this);
        TextView t = Ui.text(this, over ? "🏁 Spielende! Du hast " + pad.score() + " Punkte."
                : Board.NAME[pad.board.variant] + " · Feld antippen zum Ankreuzen. Schließt jemand anderes eine Reihe: Schloss antippen.",
                over ? 20 : 15, over ? Ui.GOLD : Ui.TEXT, over);
        top.addView(t, new LinearLayout.LayoutParams(0, -2, 1));
        Button undo = Ui.smallButton(this, "↶ Rückgängig", Ui.BLUE);
        undo.setEnabled(!padUndo.isEmpty());
        undo.setOnClickListener(v -> {
            loadPad(padUndo.remove(padUndo.size() - 1));
            showPad();
        });
        top.addView(undo, Ui.margins(Ui.lp(-2, -2), pd, 0, 0, 0));
        if (hideScore && !over) {
            Button show = Ui.smallButton(this, padReveal ? "Verbergen" : "Punkte zeigen", Ui.PANEL_LIGHT);
            show.setOnClickListener(v -> {
                padReveal = !padReveal;
                showPad();
            });
            top.addView(show, Ui.margins(Ui.lp(-2, -2), pd, 0, 0, 0));
        }
        Button miss = Ui.smallButton(this, "Fehlwurf −5", Ui.RED);
        miss.setEnabled(pad.miss < Sheet.MAX_MISS);
        miss.setOnClickListener(v -> padChange(() -> pad.miss++));
        top.addView(miss, Ui.margins(Ui.lp(-2, -2), pd, 0, 0, 0));
        Button neu = Ui.smallButton(this, "Neu", Ui.PANEL_LIGHT);
        neu.setOnClickListener(v -> new AlertDialog.Builder(this).setTitle("Neuer Punktezettel?")
                .setMessage("Der jetzige Zettel wird gelöscht.")
                .setPositiveButton("Ja, neu", (d, w) -> {
                    setupVariant = pad.board.variant;
                    setupThree = padThree;
                    setupSix = padSix;
                    newPad();
                }).setNegativeButton("Nein", null).show());
        top.addView(neu, Ui.margins(Ui.lp(-2, -2), pd, 0, 0, 0));
        Button menu = Ui.smallButton(this, "Menü", Ui.PANEL_LIGHT);
        menu.setOnClickListener(v -> showStart());
        top.addView(menu, Ui.margins(Ui.lp(-2, -2), pd, 0, 0, 0));
        box.addView(top);
        SheetView sv = new SheetView(this);
        sv.setContentDescription("Punktezettel");
        sv.show(pad, padClosed, Collections.<Integer>emptyList(), -1, -1, hideScore && !over && !padReveal);
        sv.setListener(v -> {
            int r = Sheet.row(v), c = Sheet.col(v);
            if (c == Board.COLS) {
                if (pad.lock[r]) return;
                padChange(() -> padClosed[r] = !padClosed[r]);
            } else if (pad.canCross(v, padClosed, padSix)) {
                padChange(() -> pad.cross(v));
            } else {
                toast(whyNot(pad, v, padClosed, padSix));
            }
        });
        box.addView(sv, Ui.margins(new LinearLayout.LayoutParams(-1, 0, 1), 0, pd, 0, 0));
        root.addView(box);
    }

    /** Erklärt, warum ein Feld nicht angekreuzt werden kann. */
    private String whyNot(Sheet s, int v, boolean[] closed, boolean six) {
        int r = Sheet.row(v), c = Sheet.col(v);
        if (closed[r] || s.lock[r]) return "Diese Reihe ist geschlossen.";
        if (Sheet.second(v) && s.x2[r][c]) return "Dieses Feld ist schon zwei Mal angekreuzt.";
        if (Sheet.second(v) && s.right(r) > c) return "Ein zweites Kreuz geht nur beim zuletzt angekreuzten Feld der Reihe.";
        if (s.x[r][c]) return "Dieses Feld ist schon angekreuzt.";
        if (c < s.right(r)) return "Weiter rechts ist schon angekreuzt. Zurück geht nicht.";
        if (c == Board.COLS - 1 && s.crosses(r) < s.board.need(six))
            return "Für die letzte Zahl brauchst du mindestens " + s.board.need(six) + " Kreuze in dieser Reihe.";
        return "Dieses Feld passt nicht zu den Würfeln.";
    }

    // ================================================================== Regeln

    private void closeRules() {
        if (g() != null && "game".equals(prevScreen)) showGame();
        else showStart();
    }

    private void showRules() {
        screen = "rules";
        root.removeAllViews();
        LinearLayout box = Ui.vbox(this);
        int pd = Ui.dp(this, 20);
        box.setPadding(pd, pd, pd, pd);
        box.addView(Ui.text(this, "So wird gespielt", 30, Ui.GOLD, true));
        box.addView(AppUpdate.button(this));
        box.addView(Ui.spacer(this, 8));
        String[][] parts = {
                {"Ziel", "Kreuze in den vier Reihen möglichst viele Zahlen an. Je mehr Kreuze in einer Reihe, desto mehr ist jedes weitere wert."},
                {"Ankreuzen", "Immer von links nach rechts. Zahlen dürfen übersprungen werden, sind dann aber verloren."},
                {"Ein Zug", "Wer dran ist, würfelt alle Würfel.\n1. Weiß + Weiß: ALLE dürfen diese Summe in einer beliebigen Reihe ankreuzen, müssen aber nicht.\n2. Weiß + Farbe: Nur wer dran ist, darf danach einen weißen und einen farbigen Würfel zusammenzählen und die Summe in dieser Farbe ankreuzen."},
                {"Fehlwurf", "Kreuzt derjenige, der dran ist, in beiden Schritten nichts an, bekommt er einen Fehlwurf: 5 Minuspunkte. Die anderen bekommen nie Fehlwürfe."},
                {"Reihe schließen", "Die letzte Zahl ganz rechts darf nur ankreuzen, wer in dieser Reihe schon mindestens 5 Kreuze hat. Dafür gibt es das Schloss als Extra-Kreuz dazu. Die Reihe ist dann für alle zu und der Farbwürfel kommt weg. Bei Weiß + Weiß können mehrere Spieler dieselbe Reihe gleichzeitig schließen."},
                {"Spielende", "Sofort, wenn zwei Reihen geschlossen sind oder jemand den vierten Fehlwurf hat."},
                {"Punkte", "1 Kreuz = 1, 2 = 3, 3 = 6, 4 = 10, 5 = 15, 6 = 21, 7 = 28, 8 = 36, 9 = 45, 10 = 55, 11 = 66, 12 = 78. Minus 5 je Fehlwurf."},
                {"Gemischt – Farben", "Die Zahlen stehen der Reihe nach, aber die Farben wechseln innerhalb der Reihe. Ein Farbwürfel gilt für alle Felder seiner Farbe. Gezählt und geschlossen wird nach Reihen. Weg kommt der Würfel in der Farbe der letzten Zahl; die übrigen Felder dieser Farbe gehen dann nur noch mit Weiß + Weiß."},
                {"Gemischt – Zahlen", "Jede Reihe hat eine Farbe, die Zahlen stehen durcheinander. Auch hier geht es nur von links nach rechts. Geschlossen wird mit der Zahl ganz rechts."},
                {"Verbunden – Treppe", "Elf Felder haben einen schwarzen Rahmen. Ihre Kreuze zählen in ihrer Farbreihe und am Ende noch einmal zusammen wie eine fünfte Reihe (höchstens 66 Punkte extra)."},
                {"Verbunden – Kette", "Je zwei runde Felder sind mit einer Linie verbunden. Kreuzt du eines an, wird das andere immer mit angekreuzt. Das gilt auch, wenn es schon übersprungen oder seine Reihe geschlossen ist."},
                {"Doppelt – A", "Unter jeder Zahl außer der letzten ist ein kleines Feld. Fällt die zuletzt angekreuzte Zahl einer Reihe noch einmal, darfst du dort ein zweites Kreuz machen. Für die letzte Zahl brauchst du 7 Kreuze. Höchstens 16 Kreuze je Reihe zählen (136 Punkte)."},
                {"Doppelt – B", "In jeder Reihe stehen vier Zahlen doppelt. Wer so ein Feld ankreuzt, bekommt zwei Kreuze. Für die letzte Zahl brauchst du 7 Kreuze."},
                {"Einstellungen", "Längeres Spiel: Ende erst nach drei geschlossenen Reihen. Letzte Zahl erst ab 6 Kreuzen statt 5. Außerdem je Tablet: dunkles Design, Punktestand verbergen (am Spielende wird er wieder gezeigt), mögliche Felder hervorheben."},
                {"Bedienung", "Feld antippen, dann „Ankreuzen“ drücken (oder das Feld noch einmal antippen). Links auf einen Namen tippen zeigt dessen Blatt."},
                {"Computer-Mitspieler", "Beim Einrichten auf „Mensch“ tippen: erst „gemütlich“, dann „schlau“. Der gemütliche kreuzt an, was gerade nahe liegt. Der schlaue rechnet aus, welche Zahlen er noch brauchen kann."},
                {"Mehrere Spieler, mehrere Tablets", "An einem Tablet zeigt die App nacheinander die Blätter aller, die noch entscheiden müssen.\nIm WLAN öffnet ein Tablet das Spiel (Neues Spiel → Mehrere Tablets), die anderen tippen auf „WLAN-Spiel beitreten“. An jedem Tablet können mehrere Spieler sitzen, am Gastgeber-Tablet auch Computer."},
                {"Punktezettel für echte Würfel", "Wer echte Würfel hat, nutzt nur das Blatt: Feld antippen, fertig. Mit „Rückgängig“ lässt sich jeder Schritt zurücknehmen. Sind die Punkte verborgen, erscheinen sie am Spielende von selbst. Endet das Spiel durch den 4. Fehlwurf eines anderen, tippe auf „Punkte zeigen“."},
        };
        for (String[] p : parts) {
            LinearLayout panel = Ui.panel(this);
            panel.addView(Ui.text(this, p[0], 20, Ui.GOLD, true));
            panel.addView(Ui.text(this, p[1], 17, Ui.TEXT, false));
            box.addView(panel, Ui.margins(Ui.lp(-1, -2), 0, 0, 0, Ui.dp(this, 8)));
        }
        Button back = Ui.button(this, "Zurück", Ui.PANEL_LIGHT);
        back.setOnClickListener(v -> closeRules());
        box.addView(back, Ui.lp(Ui.dp(this, 200), -2));
        ScrollView sv = new ScrollView(this);
        sv.addView(box);
        root.addView(sv);
    }

    // ================================================================== Spiel

    private void showGame() {
        screen = "game";
        root.removeAllViews();
        int pd = Ui.dp(this, 6);
        LinearLayout whole = Ui.vbox(this);
        whole.setPadding(pd, pd, pd, pd);

        LinearLayout top = Ui.hbox(this);
        infoView = Ui.text(this, "", 15, Ui.MUTED, false);
        top.addView(infoView, new LinearLayout.LayoutParams(0, -2, 1));
        topButton(top, "Verlauf", this::showLog);
        topButton(top, "Anzeige", this::showDisplay);
        topButton(top, "Regeln", () -> {
            prevScreen = "game";
            showRules();
        });
        topButton(top, "Menü", this::confirmLeave);
        whole.addView(top);

        LinearLayout mid = Ui.hbox(this);
        ScrollView ls = new ScrollView(this);
        playersBox = Ui.vbox(this);
        ls.addView(playersBox);
        mid.addView(ls, Ui.margins(Ui.lp(Ui.dp(this, 170), -1), 0, 0, pd, 0));
        sheetView = new SheetView(this);
        sheetView.setListener(this::onCell);
        mid.addView(sheetView, new LinearLayout.LayoutParams(0, -1, 1));
        whole.addView(mid, Ui.margins(new LinearLayout.LayoutParams(-1, 0, 1), 0, pd, 0, pd));

        LinearLayout low = Ui.hbox(this);
        LinearLayout dl = Ui.vbox(this);
        diceView = new DiceView(this);
        dl.addView(diceView, Ui.lp(-1, Ui.dp(this, 58)));
        messageView = Ui.text(this, "", 15, Ui.TEXT, false);
        messageView.setMaxLines(2);
        dl.addView(messageView, Ui.lp(-1, Ui.dp(this, 42)));
        low.addView(dl, Ui.margins(new LinearLayout.LayoutParams(0, -2, 1), 0, 0, pd, 0));
        actionBox = Ui.vbox(this);
        low.addView(actionBox, new LinearLayout.LayoutParams(0, Ui.dp(this, 104), 1));
        whole.addView(low);

        root.addView(whole);
        overlay = new FrameLayout(this);
        overlay.setVisibility(View.GONE);
        overlay.setClickable(true);
        overlayKind = "";
        root.addView(overlay, new FrameLayout.LayoutParams(-1, -1));
        stepKey = "";
        seenTurn = g() == null ? -1 : g().turns;
        update();
    }

    private void topButton(LinearLayout top, String text, Runnable r) {
        Button b = Ui.smallButton(this, text, Ui.PANEL_LIGHT);
        b.setOnClickListener(v -> r.run());
        top.addView(b, Ui.margins(Ui.lp(-2, -2), Ui.dp(this, 6), 0, 0, 0));
    }

    /** Wessen Blatt gezeigt wird: wer an diesem Tablet gerade entscheiden muss, sonst das letzte eigene. */
    private int autoViewer(Game gg) {
        for (int i = 0; i < gg.n; i++) {
            int p = (gg.current + i) % gg.n;
            if (isMine(p) && gg.mustAct(p)) return p;
        }
        if (isMine(viewer)) return viewer;
        for (int p = 0; p < gg.n; p++) if (isMine(p)) return p;
        return gg.current;
    }

    private void update() {
        if (!"game".equals(screen)) return;
        Game gg = g();
        if (gg == null) return;
        int auto = autoViewer(gg);
        String key = gg.turns + "/" + gg.phase + "/" + auto;
        if (!key.equals(stepKey) || viewer < 0 || viewer >= gg.n) {
            // Neuer Schritt: wieder das passende Blatt zeigen
            stepKey = key;
            viewer = auto;
            pending = Sheet.PASS;
        }
        buildPlayers(gg);
        infoView.setText(Board.NAME[gg.variant] + " · Ende nach " + (gg.threeRows ? 3 : 2) + " Reihen, bisher " + gg.closedCount()
                + (net() ? session.isHost ? " · WLAN (Gastgeber)" : " · WLAN" : ""));
        messageView.setText(gg.message);
        diceView.show(gg.dice, gg.diceOut, gg.turns != seenTurn);
        seenTurn = gg.turns;
        buildSheet(gg);
        buildAction(gg);
        if (gg.phase == Game.OVER) {
            if (!overDismissed) showOver();
        } else {
            overDismissed = false;
            if ("over".equals(overlayKind)) hideOverlay();
        }
        scheduleAi(gg.phase == Game.ROLL ? 1300 : 650);
        if (net() && !session.isConnected()) {
            messageView.setText(session.status());
            actionBox.removeAllViews();
            Button again = Ui.button(this, "Neu verbinden", Ui.BLUE);
            again.setOnClickListener(v -> session.connect());
            actionBox.addView(again, Ui.lp(-1, -2));
        }
    }

    private boolean choosing(Game gg) {
        return (gg.phase == Game.WHITE || gg.phase == Game.COLOR) && isMine(viewer) && gg.mustAct(viewer);
    }

    private void buildSheet(Game gg) {
        List<Integer> legal = choosing(gg) ? gg.moves(viewer) : new ArrayList<Integer>();
        sheetView.show(gg.sheets[viewer], gg.closed, showLegal ? legal : Collections.<Integer>emptyList(), pending, gg.last[viewer],
                hideScore && gg.phase != Game.OVER);
        StringBuilder d = new StringBuilder("Spielblatt von " + gg.names[viewer]);
        if (showLegal) {
            for (int m : legal) d.append(", möglich: ").append(gg.board.cellName(Sheet.row(m), Sheet.col(m)));
        }
        sheetView.setContentDescription(d);
        if (demo) sheetView.post(() -> {
            // Hilfe für den automatischen Test: Pixel der möglichen Felder
            StringBuilder s = new StringBuilder(sheetView.getContentDescription());
            for (int m : legal) {
                int[] c = sheetView.center(m);
                s.append(" @").append(c[0]).append(",").append(c[1]);
            }
            sheetView.setContentDescription(s);
        });
    }

    private void onCell(int v) {
        Game gg = g();
        if (gg == null || Sheet.col(v) >= Board.COLS) return;
        if (!choosing(gg)) {
            if (gg.phase == Game.ROLL && isMine(gg.current)) toast("Erst würfeln.");
            return;
        }
        if (!gg.moves(viewer).contains(v)) {
            toast(gg.sheets[viewer].canCross(v, gg.closed, gg.lockAfter6) ? "Diese Zahl passt nicht zu den Würfeln."
                    : whyNot(gg.sheets[viewer], v, gg.closed, gg.lockAfter6));
            return;
        }
        if (pending == v) {
            actAs(viewer, Ai.action(gg), v);
            return;
        }
        pending = v;
        buildSheet(gg);
        buildAction(gg);
    }

    private void buildPlayers(Game gg) {
        playersBox.removeAllViews();
        for (int p = 0; p < gg.n; p++) {
            final int pp = p;
            LinearLayout panel = Ui.vbox(this);
            int pd = Ui.dp(this, 7);
            panel.setPadding(pd, pd, pd, pd);
            panel.setBackground(Ui.roundStroke(p == viewer ? Ui.PANEL_LIGHT : Ui.PANEL, Ui.dp(this, 10), Ui.dp(this, 3),
                    p == gg.current && gg.phase != Game.OVER ? Ui.GOLD : Ui.PANEL_LIGHT));
            LinearLayout head = Ui.hbox(this);
            head.addView(chip(p), Ui.margins(Ui.lp(Ui.dp(this, 16), Ui.dp(this, 16)), 0, 0, Ui.dp(this, 6), 0));
            TextView nm = Ui.text(this, (gg.cpu[p] ? "🤖 " : "") + gg.names[p], 16, Ui.TEXT, true);
            nm.setSingleLine(true);
            head.addView(nm, new LinearLayout.LayoutParams(0, -2, 1));
            head.addView(Ui.text(this, hideScore && gg.phase != Game.OVER ? "?" : String.valueOf(gg.sheets[p].score()), 18, Ui.GOLD, true));
            panel.addView(head);
            String st;
            if (net() && !session.isConnected(p)) st = "nicht verbunden";
            else if (gg.phase == Game.OVER) st = misses(gg.sheets[p].miss);
            else if (gg.mustAct(p)) st = gg.phase == Game.ROLL ? "würfelt gleich" : "überlegt …";
            else st = p == gg.current ? "ist dran" : gg.phase == Game.WHITE ? "fertig ✓" : misses(gg.sheets[p].miss);
            panel.addView(Ui.text(this, st, 13, Ui.MUTED, false));
            panel.setOnClickListener(v -> {
                viewer = pp;
                pending = Sheet.PASS;
                update();
            });
            playersBox.addView(panel, Ui.margins(Ui.lp(-1, -2), 0, 0, 0, Ui.dp(this, 5)));
        }
    }

    private static String misses(int n) {
        return n == 0 ? "kein Fehlwurf" : n == 1 ? "1 Fehlwurf" : n + " Fehlwürfe";
    }

    private void buildAction(Game gg) {
        actionBox.removeAllViews();
        int m = Ui.dp(this, 5);
        if (gg.phase == Game.OVER) {
            Button b = Ui.button(this, "Ergebnis zeigen", Ui.GREEN);
            b.setOnClickListener(v -> showOver());
            actionBox.addView(b, Ui.lp(-1, -2));
            return;
        }
        if (gg.phase == Game.ROLL && isMine(gg.current)) {
            actionBox.addView(Ui.text(this, gg.names[gg.current] + " ist dran.", 17, Ui.TEXT, true));
            Button b = Ui.button(this, "🎲 Würfeln", Ui.GREEN);
            b.setTextSize(22);
            b.setOnClickListener(v -> actAs(gg.current, "roll", 0));
            actionBox.addView(b, Ui.margins(Ui.lp(-1, 0), 0, m, 0, 0));
            ((LinearLayout.LayoutParams) b.getLayoutParams()).weight = 1;
            return;
        }
        if (choosing(gg)) {
            final int p = viewer;
            boolean none = gg.moves(p).isEmpty();
            String who = gg.names[p] + ": ";
            String t = gg.phase == Game.WHITE ? who + "Weiß + Weiß = " + gg.whiteSum() + ". In welcher Reihe ankreuzen?"
                    : none ? who + "Mit Weiß + Farbe passt nichts." : who + "Jetzt Weiß + Farbe ankreuzen?";
            actionBox.addView(Ui.text(this, t, 16, Ui.TEXT, true));
            LinearLayout r = Ui.hbox(this);
            if (!none) {
                Button ok = Ui.button(this, pending < 0 ? "Feld antippen" : "✕ " + gg.board.cellName(Sheet.row(pending), Sheet.col(pending))
                        + " ankreuzen", Ui.GREEN);
                ok.setEnabled(pending >= 0);
                ok.setOnClickListener(v -> actAs(p, Ai.action(gg), pending));
                r.addView(ok, Ui.margins(new LinearLayout.LayoutParams(0, -1, 1.2f), 0, 0, m, 0));
            }
            boolean miss = gg.passIsMiss();
            Button no = Ui.button(this, miss ? "Fehlwurf (−5)" : none ? "Weiter" : "Nichts ankreuzen", miss ? Ui.RED : Ui.PANEL_LIGHT);
            no.setOnClickListener(v -> actAs(p, Ai.action(gg), Sheet.PASS));
            r.addView(no, new LinearLayout.LayoutParams(0, -1, 1));
            actionBox.addView(r, Ui.margins(new LinearLayout.LayoutParams(-1, 0, 1), 0, m, 0, 0));
            return;
        }
        StringBuilder w = new StringBuilder();
        for (int p = 0; p < gg.n; p++) if (gg.mustAct(p)) w.append(w.length() > 0 ? ", " : "").append(gg.names[p]);
        actionBox.addView(Ui.text(this, "Warten auf " + w + " …", 17, Ui.MUTED, false));
        if (viewer != autoViewer(gg)) {
            Button b = Ui.smallButton(this, "Zurück zum eigenen Blatt", Ui.PANEL_LIGHT);
            b.setOnClickListener(v -> {
                stepKey = "";
                viewer = -1;
                update();
            });
            actionBox.addView(b, Ui.margins(Ui.lp(-1, -2), 0, m, 0, 0));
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
        overlay.setBackgroundColor(Color.argb(190, 0, 0, 0));
        overlayKind = kind;
        LinearLayout p = Ui.panel(this);
        ScrollView sv = new ScrollView(this);
        sv.addView(p);
        overlay.addView(sv, new FrameLayout.LayoutParams(Ui.dp(this, 620), -2, Gravity.CENTER));
        return p;
    }

    private void closeButton(LinearLayout box) {
        Button close = Ui.button(this, "Schließen", Ui.PANEL_LIGHT);
        close.setOnClickListener(v -> hideOverlay());
        box.addView(close, Ui.margins(Ui.lp(-1, -2), 0, Ui.dp(this, 12), 0, 0));
    }

    private void showLog() {
        Game gg = g();
        LinearLayout box = overlayPanel("log");
        box.addView(Ui.text(this, "Verlauf (das Neueste oben)", 22, Ui.GOLD, true));
        for (int i = gg.log.size() - 1; i >= 0; i--) {
            box.addView(Ui.text(this, "• " + gg.log.get(i), 15, Ui.TEXT, false), Ui.margins(Ui.lp(-1, -2), 0, Ui.dp(this, 3), 0, 0));
        }
        closeButton(box);
    }

    private void showDisplay() {
        LinearLayout box = overlayPanel("display");
        box.addView(Ui.text(this, "Anzeige auf diesem Tablet", 22, Ui.GOLD, true));
        displayToggles(box, () -> {
            showGame();
            showDisplay();
        });
        closeButton(box);
    }

    private void showOver() {
        Game gg = g();
        LinearLayout box = overlayPanel("over");
        List<Integer> rank = gg.ranking();
        int bestScore = gg.sheets[rank.get(0)].score();
        StringBuilder win = new StringBuilder();
        int winners = 0;
        for (int p : rank) {
            if (gg.sheets[p].score() != bestScore) continue;
            win.append(winners++ > 0 ? " und " : "").append(gg.names[p]);
        }
        box.addView(centered("🏆 " + win + (winners > 1 ? " gewinnen!" : " gewinnt!"), 28, Ui.GOLD, true));
        box.addView(centered(gg.message, 15, Ui.MUTED, false));
        int place = 0, lastScore = Integer.MIN_VALUE;
        for (int i = 0; i < rank.size(); i++) {
            int p = rank.get(i);
            Sheet s = gg.sheets[p];
            if (s.score() != lastScore) place = i + 1;
            lastScore = s.score();
            LinearLayout r = Ui.vbox(this);
            r.setBackground(Ui.round(Ui.PANEL_LIGHT, Ui.dp(this, 8)));
            int pd = Ui.dp(this, 8);
            r.setPadding(pd, pd, pd, pd);
            r.addView(Ui.text(this, place + ". " + gg.names[p] + ": " + s.score() + " Punkte", 19, Ui.TEXT, true));
            StringBuilder d = new StringBuilder();
            for (int k = 0; k < 4; k++) {
                d.append(k > 0 ? " + " : "").append(gg.variant == Board.MIX_COLORS ? "Reihe " + (k + 1) : Board.COLOR[k])
                        .append(' ').append(Sheet.points(s.crosses(k)));
            }
            if (gg.variant == Board.STEPS) d.append(" + Treppe ").append(Sheet.points(s.stepCrosses()));
            if (s.miss > 0) d.append(" − Fehlwürfe ").append(5 * s.miss);
            r.addView(Ui.text(this, d.toString(), 14, Ui.MUTED, false));
            box.addView(r, Ui.margins(Ui.lp(-1, -2), 0, Ui.dp(this, 6), 0, 0));
        }
        LinearLayout buttons = Ui.hbox(this);
        Button look = Ui.smallButton(this, "Blätter ansehen", Ui.PANEL_LIGHT);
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
            again.setOnClickListener(v -> session.startGame());
            buttons.addView(again, new LinearLayout.LayoutParams(0, -2, 1));
        } else {
            buttons.addView(Ui.text(this, "Der Gastgeber kann eine neue Runde starten.", 14, Ui.MUTED, false),
                    new LinearLayout.LayoutParams(0, -2, 1));
        }
        box.addView(buttons, Ui.margins(Ui.lp(-1, -2), 0, Ui.dp(this, 10), 0, 0));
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

    private void scheduleAi(long delay) {
        main.removeCallbacks(aiTick);
        Game gg = g();
        if (gg == null || gg.phase == Game.OVER || net() && !session.isHost) return;
        for (int p = 0; p < gg.n; p++) {
            if (gg.cpu[p] && gg.mustAct(p)) {
                main.postDelayed(aiTick, delay);
                return;
            }
        }
    }

    private void aiStep() {
        if (!"game".equals(screen) || g() == null) return;
        if (net()) {
            session.cpuStep(rnd); // meldet sich über onChanged
        } else if (Ai.step(game, rnd)) {
            save();
            update();
        }
    }

    // ================================================================== WLAN

    private void leaveSession() {
        if (session != null) {
            session.setListener(null);
            session.close();
            session = null;
        }
        nsd.unregister();
    }

    private void hostGame(List<String> names, List<Integer> cpu, int variant, boolean three, boolean six, long seed) {
        try {
            session = Session.host(names, cpu, variant, three, six, seed, device, poster, Connection.PORT);
        } catch (IOException e) {
            toast("WLAN-Spiel konnte nicht geöffnet werden: " + e.getMessage());
            return;
        }
        session.setListener(this);
        nsd.register("Kreuzwürfel – " + names.get(0), session.port());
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
            r.addView(chip(i), Ui.margins(Ui.lp(Ui.dp(this, 22), Ui.dp(this, 22)), 0, 0, Ui.dp(this, 10), 0));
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
        showLobby();
    }
}
