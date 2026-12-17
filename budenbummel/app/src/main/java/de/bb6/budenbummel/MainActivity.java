package de.bb6.budenbummel;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONObject;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import de.bb6.budenbummel.game.Ai;
import de.bb6.budenbummel.game.Board;
import de.bb6.budenbummel.game.Game;
import de.bb6.budenbummel.net.Connection;
import de.bb6.budenbummel.net.NsdHelper;
import de.bb6.budenbummel.net.Session;
import de.bb6.budenbummel.ui.BoardView;
import de.bb6.budenbummel.ui.Ui;

public class MainActivity extends Activity implements BoardView.Listener, Session.Listener {

    static final String[] ANIMAL = {"Hase", "Bär", "Katze", "Hund", "Frosch", "Schwein"};

    /** Die laufende Partie überlebt das Drehen des Bildschirms. */
    private static Game game;
    /** Laufendes WLAN-Spiel (null = Spiel nur an diesem Tablet). */
    private static Session session;

    private NsdHelper nsd;
    private String device;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Session.Poster poster = new Session.Poster() {
        @Override
        public void post(Runnable r) {
            main.post(r);
        }
    };

    private SharedPreferences prefs;
    private FrameLayout root;
    private String screen = "";
    private boolean demo;

    // Spielbildschirm
    private BoardView board;
    private TextView turnLabel, messageView, netStatus, logView;
    private Button rollBtn, buyBtn, skipBtn, cardBtn, doneBtn, endBtn, reconnectBtn;
    private LinearLayout playersBox;
    private FrameLayout overlay;
    private boolean overDismissed;
    private boolean aiPending;
    private int shownCard = -2;

    // Vorauswahl
    private boolean setupNetwork;
    private int setupCount = 3;
    private final boolean[] setupComputer = new boolean[6];
    private int setupAi = 0;
    private boolean setupBuyMandatory = true;
    private int setupRounds = 0;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        prefs = getSharedPreferences("budenbummel", MODE_PRIVATE);
        device = prefs.getString("device", null);
        if (device == null) {
            device = UUID.randomUUID().toString();
            prefs.edit().putString("device", device).apply();
        }
        setupCount = prefs.getInt("count", 3);
        setupAi = prefs.getInt("ai", 0);
        setupBuyMandatory = prefs.getBoolean("buyM", true);
        setupRounds = prefs.getInt("rounds", 0);
        for (int i = 0; i < 6; i++) setupComputer[i] = prefs.getBoolean("comp" + i, false);
        nsd = new NsdHelper(this);
        root = new FrameLayout(this);
        root.setBackgroundColor(Ui.BG);
        setContentView(root);
        String d = getIntent() != null ? getIntent().getStringExtra("demo") : null;
        if (session != null) {
            session.setListener(this);
            if (session.view() != null) {
                game = session.view();
                showGame();
            } else {
                showLobby();
            }
        } else if (d != null) {
            startDemo(d);
        } else if (game != null) {
            showGame();
        } else {
            showStart();
        }
    }

    /** Nur für automatische Tests. */
    private void startDemo(String mode) {
        demo = true;
        if ("lobby".equals(mode)) {
            List<String> n = new ArrayList<>();
            List<Boolean> c = new ArrayList<>();
            n.add("Anna");
            c.add(false);
            n.add("Ben");
            c.add(false);
            n.add("Computer");
            c.add(true);
            hostGame(n, c, 1, true, false, 0, 7);
            return;
        }
        game = new Game(new String[]{"Anna", "Ben", "Computer"}, new boolean[]{false, false, true}, 1, !"free".equals(mode), false, 0, 7);
        if ("card".equals(mode) || "free".equals(mode)) {
            game.nextDie = "card".equals(mode) ? 3 : 2;
        } else if ("over".equals(mode)) {
            // Anna würfelt eine 2, landet bei Bens Bonbonbude (doppelte Miete 4) und hat nur 3 Taler.
            int[] own = {1, 2, 8, 9, 15, 22, 23, 25, 4, 11};
            int[] who = {0, 0, 1, 1, 2, 2, 2, 1, 0, 2};
            for (int i = 0; i < own.length; i++) game.owner[own[i]] = who[i];
            game.money[0] = 3;
            game.money[1] = 25;
            game.money[2] = 18;
            game.pot = 4;
            game.pos[0] = 6;
            game.nextDie = 2;
        }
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
                if (game != null && game.phase == Game.OVER && session == null) {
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

    // ------------------------------------------------------------------ Start

    private void showStart() {
        screen = "start";
        root.removeAllViews();
        LinearLayout box = Ui.vbox(this);
        box.setGravity(Gravity.CENTER_HORIZONTAL);
        int pad = Ui.dp(this, 24);
        box.setPadding(pad, pad, pad, pad);

        TextView icon = centered("🍦🎪🍎", 54, Ui.TEXT, false);
        box.addView(icon);
        box.addView(centered("Budenbummel", 44, Ui.GOLD, true));
        box.addView(centered("Das Markt-Spiel für Kinder: Würfeln, Buden kaufen, Taler kassieren!", 18, Ui.MUTED, false));
        box.addView(Ui.spacer(this, 24));

        final Game saved = game != null ? game : loadSaved();
        if (saved != null && saved.phase != Game.OVER) {
            Button cont = Ui.button(this, "Weiterspielen", Ui.GREEN);
            cont.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    game = saved;
                    showGame();
                }
            });
            box.addView(cont, Ui.margins(Ui.lp(Ui.dp(this, 320), -2), 0, 0, 0, Ui.dp(this, 12)));
        }
        Button neu = Ui.button(this, "Neues Spiel", Ui.GOLD);
        neu.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showSetup();
            }
        });
        box.addView(neu, Ui.margins(Ui.lp(Ui.dp(this, 320), -2), 0, 0, 0, Ui.dp(this, 12)));
        Button rules = Ui.button(this, "Spielregeln", Ui.PANEL_LIGHT);
        rules.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showRules();
            }
        });
        box.addView(rules, Ui.margins(Ui.lp(Ui.dp(this, 320), -2), 0, 0, 0, Ui.dp(this, 12)));
        Button join = Ui.button(this, "WLAN-Spiel beitreten", Color.parseColor("#3A6FB5"));
        join.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showJoin();
            }
        });
        box.addView(join, Ui.lp(Ui.dp(this, 320), -2));

        ScrollView sv = new ScrollView(this);
        sv.setFillViewport(true);
        FrameLayout center = new FrameLayout(this);
        center.addView(box, new FrameLayout.LayoutParams(-2, -2, Gravity.CENTER));
        sv.addView(center);
        root.addView(sv);
    }

    // ---------------------------------------------------------- Vorauswahl

    private void showSetup() {
        screen = "setup";
        root.removeAllViews();
        final MainActivity a = this;
        final LinearLayout box = Ui.vbox(this);
        int pad = Ui.dp(this, 20);
        box.setPadding(pad, pad, pad, pad);
        box.addView(Ui.text(this, "Neues Spiel", 30, Ui.GOLD, true));
        box.addView(Ui.spacer(this, 10));

        LinearLayout cols = Ui.hbox(this);
        cols.setGravity(Gravity.TOP);
        box.addView(cols);
        final LinearLayout left = Ui.panel(this);
        cols.addView(left, Ui.margins(new LinearLayout.LayoutParams(0, -2, 1.15f), 0, 0, Ui.dp(this, 10), 0));
        final LinearLayout right = Ui.panel(this);
        cols.addView(right, new LinearLayout.LayoutParams(0, -2, 1));

        final List<EditText> nameEdits = new ArrayList<>();
        final List<String> keep = new ArrayList<>();
        final Button go = Ui.button(this, "Los geht’s!", Ui.GREEN);
        final CheckBox countStalls = check("Am Ende zählen auch die Buden mit (Kaufpreis)", prefs.getBoolean("countS", false));
        final Runnable[] rebuild = new Runnable[1];
        rebuild[0] = new Runnable() {
            @Override
            public void run() {
                for (int i = 0; i < nameEdits.size(); i++) {
                    if (i < keep.size()) keep.set(i, nameEdits.get(i).getText().toString());
                    else keep.add(nameEdits.get(i).getText().toString());
                }
                left.removeAllViews();
                nameEdits.clear();
                left.addView(Ui.text(a, "Wo wird gespielt?", 18, Ui.TEXT, true));
                LinearLayout mode = Ui.hbox(a);
                String[] modes = {"Nur an diesem Tablet", "Auch mit anderen Tablets (WLAN)"};
                for (int i = 0; i < 2; i++) {
                    final boolean net = i == 1;
                    Button b = Ui.smallButton(a, modes[i], net == setupNetwork ? Ui.GOLD : Ui.PANEL_LIGHT);
                    b.setOnClickListener(new View.OnClickListener() {
                        @Override
                        public void onClick(View v) {
                            setupNetwork = net;
                            rebuild[0].run();
                        }
                    });
                    mode.addView(b, Ui.margins(new LinearLayout.LayoutParams(0, -2, 1), 0, Ui.dp(a, 6), i == 0 ? Ui.dp(a, 8) : 0, 0));
                }
                left.addView(mode);
                left.addView(Ui.spacer(a, 12));
                go.setText(setupNetwork ? "Spiel im WLAN öffnen" : "Los geht’s!");
                int min = setupNetwork ? 1 : 2;
                if (setupCount < min) setupCount = min;
                left.addView(Ui.text(a, setupNetwork ? "Wie viele spielen an DIESEM Tablet?" : "Wie viele spielen mit?", 18, Ui.TEXT, true));
                LinearLayout row = Ui.hbox(a);
                for (int n = min; n <= 6; n++) {
                    final int nn = n;
                    Button b = Ui.smallButton(a, String.valueOf(n), n == setupCount ? Ui.GOLD : Ui.PANEL_LIGHT);
                    b.setOnClickListener(new View.OnClickListener() {
                        @Override
                        public void onClick(View v) {
                            setupCount = nn;
                            rebuild[0].run();
                        }
                    });
                    row.addView(b, Ui.margins(Ui.lp(Ui.dp(a, 52), -2), 0, Ui.dp(a, 6), Ui.dp(a, 8), 0));
                }
                left.addView(row);
                left.addView(Ui.spacer(a, 10));
                left.addView(Ui.text(a, "Namen (🤖 = Computer spielt)", 18, Ui.TEXT, true));
                for (int i = 0; i < setupCount; i++) {
                    final int idx = i;
                    LinearLayout r = Ui.hbox(a);
                    TextView chip = centered(Game.TOKEN[i], 16, Color.BLACK, false);
                    chip.setBackground(Ui.roundStroke(Ui.PLAYER[i], Ui.dp(a, 16), Ui.dp(a, 2), Color.BLACK));
                    r.addView(chip, Ui.margins(Ui.lp(Ui.dp(a, 32), Ui.dp(a, 32)), 0, 0, Ui.dp(a, 8), 0));
                    String def = i < keep.size() ? keep.get(i) : prefs.getString("name" + i, ANIMAL[i]);
                    EditText e = Ui.edit(a, def, "Name " + (i + 1));
                    nameEdits.add(e);
                    r.addView(e, new LinearLayout.LayoutParams(0, -2, 1));
                    Button c = Ui.smallButton(a, setupComputer[i] ? "🤖 Computer" : "Mensch",
                            setupComputer[i] ? Color.parseColor("#7B5CC8") : Ui.PANEL_LIGHT);
                    c.setOnClickListener(new View.OnClickListener() {
                        @Override
                        public void onClick(View v) {
                            setupComputer[idx] = !setupComputer[idx];
                            rebuild[0].run();
                        }
                    });
                    r.addView(c, Ui.margins(Ui.lp(Ui.dp(a, 130), -2), Ui.dp(a, 8), 0, 0, 0));
                    left.addView(r, Ui.margins(Ui.lp(-1, -2), 0, Ui.dp(a, 8), 0, 0));
                }
                if (setupNetwork) {
                    left.addView(Ui.text(a, "Die anderen tippen auf ihrem Tablet auf „WLAN-Spiel beitreten“. Dort können auch mehrere Kinder an einem Tablet mitspielen. Alle Tablets müssen im selben WLAN sein.", 14, Ui.MUTED, false),
                            Ui.margins(Ui.lp(-1, -2), 0, Ui.dp(a, 10), 0, 0));
                } else {
                    boolean anyHuman = false;
                    for (int i = 0; i < setupCount; i++) if (!setupComputer[i]) anyHuman = true;
                    if (!anyHuman) left.addView(Ui.text(a, "Nur Computer? Dann schaust du einfach zu.", 14, Ui.MUTED, false),
                            Ui.margins(Ui.lp(-1, -2), 0, Ui.dp(a, 8), 0, 0));
                }

                // rechte Spalte
                right.removeAllViews();
                right.addView(Ui.text(a, "Computer spielt …", 18, Ui.TEXT, true));
                right.addView(choiceRow(new String[]{"gemütlich", "schlau"}, setupAi, new Pick() {
                    @Override
                    public void pick(int i) {
                        setupAi = i;
                        rebuild[0].run();
                    }
                }));
                right.addView(Ui.spacer(a, 12));
                right.addView(Ui.text(a, "Freie Bude erreicht:", 18, Ui.TEXT, true));
                right.addView(choiceRow(new String[]{"muss kaufen", "darf kaufen"}, setupBuyMandatory ? 0 : 1, new Pick() {
                    @Override
                    public void pick(int i) {
                        setupBuyMandatory = i == 0;
                        rebuild[0].run();
                    }
                }));
                right.addView(Ui.spacer(a, 12));
                right.addView(Ui.text(a, "Spielende:", 18, Ui.TEXT, true));
                final int[] rounds = {0, 10, 15, 20, 30};
                String[] labels = {"bei Pleite", "10 R.", "15 R.", "20 R.", "30 R."};
                int sel = 0;
                for (int i = 0; i < rounds.length; i++) if (rounds[i] == setupRounds) sel = i;
                right.addView(choiceRow(labels, sel, new Pick() {
                    @Override
                    public void pick(int i) {
                        setupRounds = rounds[i];
                        rebuild[0].run();
                    }
                }));
                right.addView(Ui.text(a, "Mit „R.“ endet das Spiel nach so vielen Runden – oder schon vorher, wenn jemand pleite ist.", 14, Ui.MUTED, false),
                        Ui.margins(Ui.lp(-1, -2), 0, Ui.dp(a, 6), 0, Ui.dp(a, 10)));
                right.addView(countStalls);
                right.addView(Ui.text(a, "Startgeld: 2 Spieler 20 Taler, 3 Spieler 18, 4 Spieler 16, 5 Spieler 14, 6 Spieler 12.", 14, Ui.MUTED, false),
                        Ui.margins(Ui.lp(-1, -2), 0, Ui.dp(a, 10), 0, 0));
            }
        };
        rebuild[0].run();

        box.addView(Ui.spacer(this, 14));
        LinearLayout buttons = Ui.hbox(this);
        Button back = Ui.button(this, "Zurück", Ui.PANEL_LIGHT);
        back.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showStart();
            }
        });
        buttons.addView(back, Ui.margins(Ui.lp(Ui.dp(this, 180), -2), 0, 0, Ui.dp(this, 12), 0));
        go.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                List<String> names = new ArrayList<>();
                List<Boolean> comp = new ArrayList<>();
                SharedPreferences.Editor ed = prefs.edit();
                for (int i = 0; i < setupCount; i++) {
                    String n = nameEdits.get(i).getText().toString().trim();
                    if (n.isEmpty()) n = ANIMAL[i];
                    for (String o : names) if (o.equalsIgnoreCase(n)) n = n + " " + (i + 1);
                    names.add(n);
                    comp.add(setupComputer[i]);
                    ed.putString("name" + i, n);
                    ed.putBoolean("comp" + i, setupComputer[i]);
                }
                ed.putInt("count", setupCount).putInt("ai", setupAi).putBoolean("buyM", setupBuyMandatory)
                        .putInt("rounds", setupRounds).putBoolean("countS", countStalls.isChecked()).apply();
                if (setupNetwork) {
                    hostGame(names, comp, setupAi, setupBuyMandatory, countStalls.isChecked(), setupRounds, System.nanoTime());
                    return;
                }
                boolean[] c = new boolean[comp.size()];
                for (int i = 0; i < c.length; i++) c[i] = comp.get(i);
                game = new Game(names.toArray(new String[0]), c, setupAi, setupBuyMandatory, countStalls.isChecked(),
                        setupRounds, System.nanoTime());
                overDismissed = false;
                showGame();
            }
        });
        buttons.addView(go, Ui.lp(Ui.dp(this, 260), -2));
        box.addView(buttons);

        ScrollView sv = new ScrollView(this);
        sv.addView(box);
        root.addView(sv);
    }

    private interface Pick {
        void pick(int i);
    }

    private LinearLayout choiceRow(String[] labels, int selected, final Pick pick) {
        LinearLayout row = Ui.hbox(this);
        for (int i = 0; i < labels.length; i++) {
            final int ii = i;
            Button b = Ui.smallButton(this, labels[i], i == selected ? Ui.GOLD : Ui.PANEL_LIGHT);
            b.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    pick.pick(ii);
                }
            });
            row.addView(b, Ui.margins(Ui.lp(-2, -2), 0, Ui.dp(this, 6), Ui.dp(this, 6), 0));
        }
        return row;
    }

    private CheckBox check(String label, boolean on) {
        CheckBox c = new CheckBox(this);
        c.setText(label);
        c.setChecked(on);
        c.setTextColor(Ui.TEXT);
        c.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        if (Build.VERSION.SDK_INT >= 21) c.setButtonTintList(ColorStateList.valueOf(Ui.GOLD));
        return c;
    }

    // ------------------------------------------------------------- Regeln

    private void showRules() {
        final String before = screen;
        screen = "rules";
        root.removeAllViews();
        LinearLayout box = Ui.vbox(this);
        int pad = Ui.dp(this, 24);
        box.setPadding(pad, pad, pad, pad);
        box.addView(Ui.text(this, "Spielregeln", 30, Ui.GOLD, true));
        box.addView(AppUpdate.button(this));
        String[][] parts = {
                {"Ziel", "Auf dem Markt stehen 16 Buden in 8 Farben. Kauft Buden und kassiert Miete, wenn andere dort landen. Wer am Ende das meiste Geld hat, gewinnt."},
                {"Start", "Jeder bekommt Startgeld (2 Spieler 20 Taler, 3 Spieler 18, 4 Spieler 16, 5 Spieler 14, 6 Spieler 12). Wer dran ist, würfelt mit einem Würfel und läuft so viele Felder weiter. Wer am Start vorbeikommt oder dort landet, bekommt 2 Taler."},
                {"Freie Bude", "Landest du auf einer freien Bude, kaufst du sie für den Preis auf dem Feld. In der Vorauswahl kann man einstellen, ob man kaufen muss oder ob man auch „Nein danke“ sagen darf. Reicht das Geld nicht, passiert nichts."},
                {"Miete", "Gehört die Bude jemand anderem, zahlst du dort Miete – so viel, wie die Bude gekostet hat. Gehören beide Buden einer Farbe demselben Kind, ist die Miete doppelt so hoch!"},
                {"Überraschung ❓", "Du ziehst eine Karte und tippst auf „Karte ausführen“. Bei einer Bummel-Karte tippst du auf eine der zwei leuchtenden Buden: Ist sie frei, bekommst du sie geschenkt; gehört sie jemandem, zahlst du Miete."},
                {"Eintritt 🎫 und Fundkiste 🎁", "Auf einem Eintritt-Feld zahlst du 2 Taler in die Fundkiste in der Brettmitte. Wer genau auf der Fundkiste landet, bekommt alles Geld darin."},
                {"Brunnenbank ⛲", "Wer auf „Ab zur Brunnenbank“ kommt, setzt sich auf die Bank. Im nächsten Zug kostet das Aufstehen 1 Taler (er kommt in die Fundkiste) – oder man nutzt eine Freikarte. Danach würfelt man ganz normal. Wer nur so auf der Brunnenbank landet, schaut bloß vorbei."},
                {"Spielende", "Wer etwas bezahlen muss und nicht genug Geld hat, ist pleite – dann ist das Spiel sofort aus. Gezählt wird das Geld (auf Wunsch auch der Wert der Buden). Wer am meisten hat, gewinnt. Man kann auch ein Ende nach 10, 15, 20 oder 30 Runden einstellen."},
                {"Mitspielen", "Alle können an einem Tablet spielen, das Tablet wird einfach weitergereicht. Mit „Auch mit anderen Tablets (WLAN)“ kommen weitere Tablets dazu – auch dort können mehrere Kinder an einem Tablet sitzen. Plätze können vom Computer gespielt werden („gemütlich“ oder „schlau“)."},
        };
        for (String[] s : parts) {
            box.addView(Ui.spacer(this, 14));
            box.addView(Ui.text(this, s[0], 20, Ui.TEXT, true));
            box.addView(Ui.text(this, s[1], 17, Ui.MUTED, false));
        }
        box.addView(Ui.spacer(this, 20));
        Button back = Ui.button(this, "Zurück", Ui.GOLD);
        back.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if ("game".equals(before) && game != null) showGame();
                else showStart();
            }
        });
        box.addView(back, Ui.lp(Ui.dp(this, 220), -2));
        ScrollView sv = new ScrollView(this);
        sv.addView(box);
        root.addView(sv);
    }

    // --------------------------------------------------------------- Spiel

    private void showGame() {
        screen = "game";
        shownCard = -2;
        root.removeAllViews();
        LinearLayout row = Ui.hbox(this);
        row.setGravity(Gravity.TOP);
        board = new BoardView(this);
        board.setGame(game, this);
        int m = Ui.dp(this, 6);
        row.addView(board, Ui.margins(new LinearLayout.LayoutParams(0, -1, 1), m, m, m, m));

        LinearLayout side = Ui.vbox(this);
        int pad = Ui.dp(this, 10);
        side.setPadding(pad, pad, pad, pad);

        turnLabel = Ui.text(this, "", 21, Ui.TEXT, true);
        turnLabel.setGravity(Gravity.CENTER);
        int tp = Ui.dp(this, 8);
        turnLabel.setPadding(tp, tp, tp, tp);
        side.addView(turnLabel, Ui.lp(-1, -2));

        messageView = Ui.text(this, "", 16, Color.parseColor("#2A1A08"), false);
        messageView.setBackground(Ui.roundStroke(Ui.PARCHMENT, Ui.dp(this, 10), Ui.dp(this, 2), Color.parseColor("#8A6A3A")));
        messageView.setPadding(tp, tp, tp, tp);
        messageView.setMinHeight(Ui.dp(this, 70));
        side.addView(messageView, Ui.margins(Ui.lp(-1, -2), 0, Ui.dp(this, 8), 0, Ui.dp(this, 8)));

        rollBtn = actionButton("🎲 Würfeln", Ui.GOLD, "roll", -1, side);
        buyBtn = actionButton("Kaufen", Ui.GREEN, "buy", 1, side);
        skipBtn = actionButton("Nein danke", Ui.PANEL_LIGHT, "buy", 0, side);
        cardBtn = actionButton("Karte ausführen", Color.parseColor("#7B5CC8"), "card", -1, side);
        doneBtn = actionButton("Weiter ➜", Ui.GREEN, "done", -1, side);

        netStatus = Ui.text(this, "", 15, Ui.GOLD, false);
        side.addView(netStatus, Ui.margins(Ui.lp(-1, -2), 0, Ui.dp(this, 6), 0, Ui.dp(this, 6)));
        reconnectBtn = Ui.button(this, "Neu verbinden", Color.parseColor("#3A6FB5"));
        reconnectBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (session != null) session.connect();
            }
        });
        side.addView(reconnectBtn, Ui.margins(Ui.lp(-1, -2), 0, 0, 0, Ui.dp(this, 8)));

        playersBox = Ui.panel(this);
        int pp = Ui.dp(this, 8);
        playersBox.setPadding(pp, pp, pp, pp);
        side.addView(playersBox, Ui.margins(Ui.lp(-1, -2), 0, Ui.dp(this, 6), 0, 0));

        logView = Ui.text(this, "", 13, Ui.MUTED, false);
        side.addView(logView, Ui.margins(Ui.lp(-1, -2), 0, Ui.dp(this, 8), 0, 0));

        LinearLayout bottom = Ui.hbox(this);
        Button rules = Ui.smallButton(this, "Regeln", Ui.PANEL_LIGHT);
        rules.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showRules();
            }
        });
        bottom.addView(rules, Ui.margins(new LinearLayout.LayoutParams(0, -2, 1), 0, 0, Ui.dp(this, 6), 0));
        endBtn = Ui.smallButton(this, "Menü", Ui.PANEL_LIGHT);
        endBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (game.phase == Game.OVER && session != null && session.isHost) {
                    session.startGame();
                } else if (game.phase == Game.OVER && session == null) {
                    game = null;
                    clearSave();
                    showSetup();
                } else {
                    confirmLeave();
                }
            }
        });
        bottom.addView(endBtn, new LinearLayout.LayoutParams(0, -2, 1));
        side.addView(bottom, Ui.margins(Ui.lp(-1, -2), 0, Ui.dp(this, 10), 0, 0));

        if (demo) {
            Button test = Ui.smallButton(this, "Test-Zug", Color.DKGRAY);
            test.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    if (game.phase == Game.CHOOSE && !game.targets.isEmpty()) onField(game.targets.get(0));
                }
            });
            side.addView(test, Ui.margins(Ui.lp(-1, -2), 0, Ui.dp(this, 6), 0, 0));
        }

        ScrollView sv = new ScrollView(this);
        sv.addView(side);
        sv.setBackgroundColor(Ui.PANEL);
        row.addView(sv, new LinearLayout.LayoutParams(Ui.dp(this, 330), -1));
        root.addView(row, new FrameLayout.LayoutParams(-1, -1));

        overlay = new FrameLayout(this);
        overlay.setBackgroundColor(Color.argb(200, 10, 25, 30));
        overlay.setClickable(true);
        overlay.setVisibility(View.GONE);
        root.addView(overlay, new FrameLayout.LayoutParams(-1, -1));
        update();
    }

    private Button actionButton(String label, int color, final String a, final int v, LinearLayout parent) {
        Button b = Ui.button(this, label, color);
        b.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                act(a, v);
            }
        });
        parent.addView(b, Ui.margins(Ui.lp(-1, -2), 0, Ui.dp(this, 6), 0, 0));
        return b;
    }

    @Override
    public void onField(int field) {
        if (myTurn() && game.phase == Game.CHOOSE) {
            if (game.targets.contains(field)) act("choose", field);
            else Toast.makeText(this, "Bitte eine leuchtende Bude antippen.", Toast.LENGTH_SHORT).show();
        }
    }

    /** Darf an diesem Tablet gerade jemand etwas tun? */
    private boolean myTurn() {
        if (game == null || game.phase == Game.OVER || game.computer[game.current]) return false;
        return session == null || session.isMine(game.current);
    }

    /** Laufen Computer-Spieler auf diesem Tablet? */
    private boolean runsComputer() {
        return session == null || session.isHost;
    }

    private void act(String a, int v) {
        if (session != null) {
            session.act(a, v);
            return;
        }
        game.act(a, v);
        update();
    }

    private void update() {
        if (game == null || !"game".equals(screen)) return;
        int cur = game.current;
        boolean over = game.phase == Game.OVER;
        int col = over ? Ui.GOLD : Ui.PLAYER[cur];
        boolean mine = myTurn();
        if (!over) overDismissed = false;

        String who = game.names[cur] + " " + Game.TOKEN[cur % Game.TOKEN.length];
        turnLabel.setText(over ? "Spielende"
                : game.computer[cur] ? who + " (Computer) ist dran"
                : session != null && mine && session.mineCount() == 1 ? "Du bist dran, " + who + "!"
                : who + " ist dran");
        turnLabel.setBackground(Ui.round(col, Ui.dp(this, 10)));
        turnLabel.setTextColor(Ui.isLight(col) ? Color.BLACK : Color.WHITE);

        String msg = game.message;
        if (game.phase == Game.CARD && game.card >= 0) msg += "\n\n❓ " + Game.CARD_TEXT[game.card];
        if (game.computer[cur] && !over && game.phase == Game.ROLL) msg += (msg.isEmpty() ? "" : "\n") + "Der Computer überlegt …";
        messageView.setText(msg);

        boolean anim = board.animating();
        rollBtn.setVisibility(mine && game.phase == Game.ROLL ? View.VISIBLE : View.GONE);
        buyBtn.setVisibility(mine && game.phase == Game.BUY ? View.VISIBLE : View.GONE);
        if (game.phase == Game.BUY) buyBtn.setText("Kaufen für " + Game.taler(Board.price(game.pos[cur])));
        skipBtn.setVisibility(mine && game.phase == Game.BUY ? View.VISIBLE : View.GONE);
        // Die Karte erscheint groß in der Mitte – dort ist auch der Knopf.
        cardBtn.setVisibility(View.GONE);
        doneBtn.setVisibility(mine && game.phase == Game.DONE ? View.VISIBLE : View.GONE);
        int next = (cur + 1) % game.players();
        doneBtn.setText("Weiter ➜ " + game.names[next] + " ist dran");
        endBtn.setText(session != null ? (session.isHost && over ? "Neue Runde" : "Spiel verlassen") : over ? "Neues Spiel" : "Menü");

        String st = "";
        boolean showReconnect = false;
        if (session != null) {
            if (!session.isHost && !session.isConnected()) {
                st = session.status().isEmpty() ? "Keine Verbindung zum Gastgeber." : session.status();
                showReconnect = !session.wasRejected();
            } else if (!session.isConnected(cur)) {
                st = game.names[cur] + " ist nicht verbunden. Warten, bis das Tablet wieder da ist.";
            }
        }
        netStatus.setText(st);
        netStatus.setVisibility(st.isEmpty() ? View.GONE : View.VISIBLE);
        reconnectBtn.setVisibility(showReconnect ? View.VISIBLE : View.GONE);

        playersBox.removeAllViews();
        playersBox.addView(Ui.text(this, "Geld und Buden", 15, Ui.MUTED, true));
        for (int p = 0; p < game.players(); p++) {
            LinearLayout r = Ui.hbox(this);
            TextView chip = centered(Game.TOKEN[p % Game.TOKEN.length], 13, Color.BLACK, false);
            chip.setBackground(Ui.roundStroke(Ui.PLAYER[p], Ui.dp(this, 13), Ui.dp(this, 2), Color.BLACK));
            r.addView(chip, Ui.margins(Ui.lp(Ui.dp(this, 26), Ui.dp(this, 26)), 0, 0, Ui.dp(this, 8), 0));
            String label = game.names[p] + (game.computer[p] ? " 🤖" : "")
                    + (session != null && session.isMine(p) && !game.computer[p] ? " (hier)" : "")
                    + (session != null && !session.isConnected(p) ? " – getrennt" : "");
            LinearLayout info = Ui.vbox(this);
            info.addView(Ui.text(this, label, 16, p == cur && !over ? Ui.GOLD : Ui.TEXT, p == cur));
            String extra = game.stallCount(p) + " Buden"
                    + (game.freeCards[p] > 0 ? " · Freikarte" : "")
                    + (game.onBench[p] ? " · auf der Brunnenbank" : "");
            info.addView(Ui.text(this, extra, 13, Ui.MUTED, false));
            r.addView(info, new LinearLayout.LayoutParams(0, -2, 1));
            TextView money = Ui.text(this, game.money[p] + " T", 20, Ui.GOLD, true);
            r.addView(money);
            playersBox.addView(r, Ui.margins(Ui.lp(-1, -2), 0, Ui.dp(this, 6), 0, 0));
        }

        StringBuilder lg = new StringBuilder("Was zuletzt passiert ist:");
        int from = Math.max(0, game.log.size() - 6);
        for (int i = from; i < game.log.size(); i++) lg.append("\n• ").append(game.log.get(i));
        logView.setText(lg.toString());

        board.setGame(game, this);
        board.invalidate();

        if (over && !overDismissed) {
            if (anim) {
                main.postDelayed(new Runnable() {
                    @Override
                    public void run() {
                        update();
                    }
                }, 300);
            } else {
                showOver();
            }
        } else if (game.phase == Game.CARD && mine && game.card != shownCard) {
            if (anim) {
                main.postDelayed(new Runnable() {
                    @Override
                    public void run() {
                        update();
                    }
                }, 300);
            } else {
                showCard();
            }
        } else if (game.phase != Game.CARD || !mine) {
            overlay.setVisibility(View.GONE);
            shownCard = -2;
        }
        scheduleComputer();
    }

    // ------------------------------------------------------------ Computer

    private void scheduleComputer() {
        if (!runsComputer() || game == null || game.phase == Game.OVER || !game.computer[game.current] || aiPending) return;
        aiPending = true;
        final Game g = game;
        main.postDelayed(new Runnable() {
            @Override
            public void run() {
                if (g != game || !"game".equals(screen) || game.phase == Game.OVER || !game.computer[game.current]) {
                    aiPending = false;
                    return;
                }
                if (board.animating()) {
                    main.postDelayed(this, 300);
                    return;
                }
                aiPending = false;
                Object[] a = Ai.next(game);
                if (a != null) act((String) a[0], (Integer) a[1]);
            }
        }, game.phase == Game.DONE ? 1300 : 1000);
    }

    // ------------------------------------------------------------ Überlagerungen

    private LinearLayout overlayPanel() {
        overlay.removeAllViews();
        overlay.setVisibility(View.VISIBLE);
        LinearLayout box = Ui.panel(this);
        box.setGravity(Gravity.CENTER_HORIZONTAL);
        int pad = Ui.dp(this, 26);
        box.setPadding(pad, pad, pad, pad);
        overlay.addView(box, new FrameLayout.LayoutParams(Ui.dp(this, 520), ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));
        return box;
    }

    private TextView centered(String s, float sp, int color, boolean bold) {
        TextView t = Ui.text(this, s, sp, color, bold);
        t.setGravity(Gravity.CENTER);
        return t;
    }

    private void showCard() {
        shownCard = game.card;
        LinearLayout box = overlayPanel();
        overlay.setBackgroundColor(Color.argb(160, 10, 25, 30));
        box.setBackground(Ui.roundStroke(Color.parseColor("#7B5CC8"), Ui.dp(this, 18), Ui.dp(this, 4), Color.WHITE));
        box.addView(centered("❓", 56, Color.WHITE, false));
        box.addView(centered("Überraschung für " + game.names[game.current] + "!", 24, Color.WHITE, true));
        box.addView(Ui.spacer(this, 10));
        TextView t = centered(Game.CARD_TEXT[game.card], 21, Color.parseColor("#2A1A08"), false);
        t.setBackground(Ui.round(Ui.PARCHMENT, Ui.dp(this, 12)));
        int p = Ui.dp(this, 16);
        t.setPadding(p, p, p, p);
        box.addView(t, Ui.lp(-1, -2));
        box.addView(Ui.spacer(this, 16));
        Button ok = Ui.button(this, "Karte ausführen", Ui.GOLD);
        ok.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                overlay.setVisibility(View.GONE);
                act("card", -1);
            }
        });
        box.addView(ok, Ui.lp(Ui.dp(this, 280), -2));
    }

    private void showOver() {
        LinearLayout box = overlayPanel();
        overlay.setBackgroundColor(Color.argb(200, 10, 25, 30));
        box.addView(centered("🏆", 60, Ui.TEXT, false));
        box.addView(centered(game.winnerText(), 26, Ui.GOLD, true));
        if (game.bankrupt >= 0) box.addView(centered(game.names[game.bankrupt] + " ist pleite – darum ist das Spiel aus.", 16, Ui.MUTED, false));
        box.addView(Ui.spacer(this, 10));
        int place = 0, last = Integer.MIN_VALUE;
        List<Integer> rank = game.ranking();
        for (int i = 0; i < rank.size(); i++) {
            int p = rank.get(i);
            int sc = game.score(p);
            if (sc != last) place = i + 1;
            last = sc;
            String s = place + ". " + game.names[p] + " " + Game.TOKEN[p % Game.TOKEN.length] + ": " + Game.taler(game.money[p])
                    + (game.countStalls ? " + Buden " + Game.taler(game.stallValue(p)) : "")
                    + " · " + game.stallCount(p) + " Buden";
            box.addView(centered(s, 18, Ui.TEXT, place == 1));
        }
        box.addView(Ui.spacer(this, 16));
        Button look = Ui.button(this, "Brett ansehen", Ui.GREEN);
        look.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                overDismissed = true;
                overlay.setVisibility(View.GONE);
            }
        });
        box.addView(look, Ui.lp(Ui.dp(this, 300), -2));
        if (session != null && !session.isHost) {
            box.addView(centered("Der Gastgeber kann eine neue Runde starten.", 16, Ui.MUTED, false),
                    Ui.margins(Ui.lp(-1, -2), 0, Ui.dp(this, 8), 0, 0));
            return;
        }
        Button neu = Ui.button(this, session != null ? "Neue Runde (gleiche Spieler)" : "Neues Spiel", Ui.GOLD);
        neu.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (session != null) {
                    session.startGame();
                    return;
                }
                game = null;
                clearSave();
                showSetup();
            }
        });
        box.addView(neu, Ui.margins(Ui.lp(Ui.dp(this, 300), -2), 0, Ui.dp(this, 8), 0, 0));
    }

    private void confirmLeave() {
        if (session != null) {
            new AlertDialog.Builder(this)
                    .setTitle("WLAN-Spiel verlassen?")
                    .setMessage(session.isHost
                            ? "Du bist Gastgeber. Wenn du gehst, endet das Spiel für alle."
                            : "Du kannst später über „WLAN-Spiel beitreten“ wieder einsteigen.")
                    .setPositiveButton("Ja, verlassen", new DialogInterface.OnClickListener() {
                        @Override
                        public void onClick(DialogInterface d, int which) {
                            leaveSession();
                            showStart();
                        }
                    })
                    .setNegativeButton("Bleiben", null)
                    .show();
            return;
        }
        new AlertDialog.Builder(this)
                .setTitle("Zum Hauptmenü?")
                .setMessage("Das Spiel wird gespeichert. Mit „Weiterspielen“ geht es später genau hier weiter.")
                .setPositiveButton("Ja, zum Hauptmenü", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int which) {
                        save();
                        game = null;
                        showStart();
                    }
                })
                .setNegativeButton("Weiterspielen", null)
                .show();
    }

    // ------------------------------------------------------------ WLAN

    private void leaveSession() {
        if (session != null) {
            session.setListener(null);
            session.close();
            session = null;
        }
        nsd.unregister();
        game = null;
    }

    private void hostGame(List<String> names, List<Boolean> comp, int ai, boolean buyM, boolean countS, int rounds, long seed) {
        try {
            session = Session.host(names, comp, ai, buyM, countS, rounds, seed, device, poster, Connection.PORT);
        } catch (IOException e) {
            Toast.makeText(this, "WLAN-Spiel konnte nicht geöffnet werden: " + e.getMessage(), Toast.LENGTH_LONG).show();
            return;
        }
        session.setListener(this);
        game = null;
        String first = names.get(0);
        for (int i = 0; i < names.size(); i++) {
            if (!comp.get(i)) {
                first = names.get(i);
                break;
            }
        }
        nsd.register("Budenbummel – " + first, session.port());
        showLobby();
    }

    private boolean retryScheduled;

    /** Verbindung zum Gastgeber verloren: alle paar Sekunden selbst neu versuchen. */
    private void autoReconnect() {
        if (session == null || session.isHost || session.isConnected() || session.wasRejected() || retryScheduled) return;
        retryScheduled = true;
        final Session s = session;
        main.postDelayed(new Runnable() {
            @Override
            public void run() {
                retryScheduled = false;
                if (s == session && !s.isConnected() && !s.wasRejected()) s.connect();
            }
        }, 4000);
    }

    @Override
    public void onChanged() {
        if (session == null) return;
        autoReconnect();
        Game v = session.view();
        if (v != null) {
            game = v;
            if ("game".equals(screen)) update();
            else if ("lobby".equals(screen)) {
                overDismissed = false;
                showGame();
            }
        } else if ("lobby".equals(screen)) {
            showLobby();
        }
    }

    @Override
    public void onMessage(String text) {
        if (text != null && !text.isEmpty()) Toast.makeText(this, text, Toast.LENGTH_SHORT).show();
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
        List<String[]> entries = session.lobbyEntries();
        panel.addView(Ui.text(this, "Dabei sind (" + entries.size() + " von höchstens " + Session.MAX_PLAYERS + "):", 18, Ui.TEXT, true));
        for (int i = 0; i < entries.size(); i++) {
            LinearLayout r = Ui.hbox(this);
            TextView chip = centered(Game.TOKEN[i], 14, Color.BLACK, false);
            chip.setBackground(Ui.roundStroke(Ui.PLAYER[i], Ui.dp(this, 14), Ui.dp(this, 2), Color.BLACK));
            r.addView(chip, Ui.margins(Ui.lp(Ui.dp(this, 28), Ui.dp(this, 28)), 0, 0, Ui.dp(this, 10), 0));
            r.addView(Ui.text(this, entries.get(i)[0], 18, Ui.TEXT, true));
            r.addView(Ui.text(this, "  – " + entries.get(i)[1], 15, Ui.MUTED, false));
            panel.addView(r, Ui.margins(Ui.lp(-1, -2), 0, Ui.dp(this, 8), 0, 0));
        }
        panel.addView(Ui.text(this, session.lobbyRules(), 15, Ui.MUTED, false), Ui.margins(Ui.lp(-1, -2), 0, Ui.dp(this, 12), 0, 0));
        box.addView(panel, Ui.lp(Ui.dp(this, 600), -2));
        box.addView(Ui.spacer(this, 16));
        LinearLayout buttons = Ui.hbox(this);
        Button leave = Ui.button(this, "Verlassen", Ui.PANEL_LIGHT);
        leave.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                confirmLeave();
            }
        });
        buttons.addView(leave, Ui.margins(Ui.lp(Ui.dp(this, 180), -2), 0, 0, Ui.dp(this, 12), 0));
        if (session.isHost) {
            Button start = Ui.button(this, "Spiel starten", Ui.GREEN);
            start.setEnabled(session.canStart());
            start.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    session.startGame();
                }
            });
            buttons.addView(start, Ui.lp(Ui.dp(this, 260), -2));
        } else if (!session.isConnected() && !session.wasRejected()) {
            Button again = Ui.button(this, "Neu verbinden", Color.parseColor("#3A6FB5"));
            again.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    session.connect();
                }
            });
            buttons.addView(again, Ui.lp(Ui.dp(this, 260), -2));
        }
        box.addView(buttons);
        if (session.isHost && !session.canStart()) {
            box.addView(Ui.text(this, "Zum Starten braucht es mindestens 2 Spieler.", 15, Ui.MUTED, false),
                    Ui.margins(Ui.lp(-2, -2), 0, Ui.dp(this, 8), 0, 0));
        }
        ScrollView sv = new ScrollView(this);
        sv.addView(box);
        root.addView(sv);
    }

    private void showJoin() {
        screen = "join";
        root.removeAllViews();
        LinearLayout box = Ui.vbox(this);
        int pad = Ui.dp(this, 24);
        box.setPadding(pad, pad, pad, pad);
        box.addView(Ui.text(this, "WLAN-Spiel beitreten", 30, Ui.GOLD, true));
        box.addView(Ui.spacer(this, 10));
        box.addView(Ui.text(this, "Wer spielt an diesem Tablet? (Mehrere Namen mit Komma trennen, z. B. „Mia, Tom“)", 18, Ui.TEXT, true));
        final EditText name = Ui.edit(this, prefs.getString("netname", ""), "Name");
        box.addView(name, Ui.margins(Ui.lp(Ui.dp(this, 480), -2), 0, Ui.dp(this, 6), 0, Ui.dp(this, 16)));
        box.addView(Ui.text(this, "Gefundene Spiele im WLAN:", 18, Ui.TEXT, true));
        final LinearLayout found = Ui.vbox(this);
        final TextView none = Ui.text(this, "Suche läuft … (Das Gastgeber-Tablet muss „Spiel im WLAN öffnen“ gedrückt haben.)", 15, Ui.MUTED, false);
        found.addView(none);
        box.addView(found, Ui.margins(Ui.lp(Ui.dp(this, 560), -2), 0, Ui.dp(this, 6), 0, Ui.dp(this, 16)));
        box.addView(Ui.text(this, "Oder Adresse des Gastgebers eintippen:", 18, Ui.TEXT, true));
        LinearLayout row = Ui.hbox(this);
        final EditText ip = Ui.edit(this, prefs.getString("lastip", ""), "z. B. 192.168.178.20");
        ip.setInputType(android.text.InputType.TYPE_CLASS_PHONE);
        row.addView(ip, Ui.margins(Ui.lp(Ui.dp(this, 300), -2), 0, 0, Ui.dp(this, 10), 0));
        Button connect = Ui.button(this, "Verbinden", Ui.GREEN);
        connect.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                String a = ip.getText().toString().trim();
                if (a.isEmpty()) {
                    Toast.makeText(MainActivity.this, "Bitte eine Adresse eintippen.", Toast.LENGTH_SHORT).show();
                    return;
                }
                prefs.edit().putString("lastip", a).apply();
                joinGame(a, name.getText().toString());
            }
        });
        row.addView(connect, Ui.lp(Ui.dp(this, 200), -2));
        box.addView(row, Ui.margins(Ui.lp(-2, -2), 0, Ui.dp(this, 6), 0, Ui.dp(this, 20)));
        Button back = Ui.button(this, "Zurück", Ui.PANEL_LIGHT);
        back.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                nsd.stopDiscovery();
                showStart();
            }
        });
        box.addView(back, Ui.lp(Ui.dp(this, 180), -2));
        ScrollView sv = new ScrollView(this);
        sv.addView(box);
        root.addView(sv);

        nsd.discover(new NsdHelper.FoundListener() {
            @Override
            public void onGamesChanged(Map<String, String> games) {
                if (!"join".equals(screen)) return;
                found.removeAllViews();
                if (games.isEmpty()) found.addView(none);
                for (final Map.Entry<String, String> g : games.entrySet()) {
                    Button b = Ui.button(MainActivity.this, g.getKey(), Color.parseColor("#3A6FB5"));
                    b.setOnClickListener(new View.OnClickListener() {
                        @Override
                        public void onClick(View v) {
                            joinGame(g.getValue(), name.getText().toString());
                        }
                    });
                    found.addView(b, Ui.margins(Ui.lp(-1, -2), 0, Ui.dp(MainActivity.this, 6), 0, 0));
                }
            }
        });
    }

    private void joinGame(String address, String nameText) {
        nameText = nameText.trim();
        if (nameText.isEmpty()) nameText = "Spieler";
        prefs.edit().putString("netname", nameText).apply();
        List<String> names = new ArrayList<>();
        for (String n : nameText.split("[,;]")) {
            n = n.trim();
            if (!n.isEmpty() && names.size() < Session.MAX_PLAYERS) names.add(n);
        }
        if (names.isEmpty()) names.add("Spieler");
        nsd.stopDiscovery();
        session = Session.join(address, names, device, poster);
        session.setListener(this);
        game = null;
        showLobby();
    }
}
