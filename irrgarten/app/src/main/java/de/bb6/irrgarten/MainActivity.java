package de.bb6.irrgarten;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.graphics.Color;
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
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.UUID;

import de.bb6.irrgarten.game.Ai;
import de.bb6.irrgarten.game.Game;
import de.bb6.irrgarten.net.Connection;
import de.bb6.irrgarten.net.NsdHelper;
import de.bb6.irrgarten.net.Session;
import de.bb6.irrgarten.ui.BoardView;
import de.bb6.irrgarten.ui.SpareView;
import de.bb6.irrgarten.ui.Ui;

public class MainActivity extends Activity implements BoardView.Listener, Session.Listener {

    /** Die laufende Partie überlebt das Drehen des Bildschirms. */
    private static Game game;
    /** Laufendes WLAN-Spiel (null = Spiel an einem Tablet). */
    private static Session session;
    /** Nur an einem Tablet: Zielkarten geheim? Computer schlau? */
    private static boolean secret = true;
    private static boolean strongAi = false;

    private NsdHelper nsd;
    private String device;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Session.Poster poster = new Session.Poster() {
        @Override
        public void post(Runnable r) {
            main.post(r);
        }
    };
    private final Random rnd = new Random();

    private SharedPreferences prefs;
    private FrameLayout root;
    private String screen = "";
    private boolean demo;

    // Spielbildschirm
    private BoardView board;
    private SpareView spare;
    private TextView turnLabel, targetSymbol, targetName, targetHint, messageView, netStatus;
    private Button showCardBtn, rotateBtn, pushBtn, stayBtn, reconnectBtn, endBtn;
    private LinearLayout playersBox, cardBox;
    private FrameLayout overlay;
    private int selectedSlot = -1;
    private boolean cardShown;
    private String turnKey = "";
    private boolean overDismissed;
    private int aiToken;
    private String aiKey = "";

    // Vorauswahl
    private int setupPlayers = 2;
    private boolean setupNetwork;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        prefs = getSharedPreferences("irrgarten", MODE_PRIVATE);
        device = prefs.getString("device", null);
        if (device == null) {
            device = UUID.randomUUID().toString();
            prefs.edit().putString("device", device).apply();
        }
        setupPlayers = prefs.getInt("players", 2);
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
            strongAi = true;
            hostGame(new String[]{"Anna", "Ben", "Computer"}, new boolean[]{false, false, true}, 3, true, 7);
            return;
        }
        secret = true;
        strongAi = true;
        game = new Game(new String[]{"Anna", "Ben", "Computer"}, new boolean[]{false, false, true}, 5, true, 7);
        if ("over".equals(mode)) {
            game.found.get(1).addAll(game.cards.get(1));
            game.cards.get(1).clear();
            game.found.get(0).add(game.cards.get(0).remove(0));
            game.phase = Game.OVER;
            game.winner = 1;
            game.message = "Ben hat gewonnen!";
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
        aiToken++;
        nsd.stopDiscovery();
        if (isFinishing() && session != null) leaveSession();
    }

    private void save() {
        if (demo || game == null || session != null) return;
        try {
            if (game.phase != Game.OVER) {
                prefs.edit().putString("save", game.toJson().toString())
                        .putBoolean("saveSecret", secret).putBoolean("saveStrong", strongAi).apply();
            } else {
                clearSave();
            }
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

    private LinearLayout.LayoutParams wide() {
        return Ui.margins(Ui.lp(Ui.dp(this, 330), -2), 0, 0, 0, Ui.dp(this, 12));
    }

    // ------------------------------------------------------------------ Start

    private void showStart() {
        screen = "start";
        aiToken++;
        root.removeAllViews();
        LinearLayout box = Ui.vbox(this);
        box.setGravity(Gravity.CENTER_HORIZONTAL);
        int pad = Ui.dp(this, 24);
        box.setPadding(pad, pad, pad, pad);

        TextView icon = Ui.text(this, "🍀🐌🎁", 50, Ui.TEXT, false);
        icon.setGravity(Gravity.CENTER);
        box.addView(icon);
        TextView title = Ui.text(this, "Schiebe-Irrgarten", 42, Ui.GOLD, true);
        title.setGravity(Gravity.CENTER);
        box.addView(title);
        TextView sub = Ui.text(this, "Gänge verschieben, Wege bauen, Schätze finden!", 18, Ui.MUTED, false);
        sub.setGravity(Gravity.CENTER);
        box.addView(sub);
        box.addView(Ui.spacer(this, 22));

        final Game saved = game != null ? game : loadSaved();
        if (saved != null && saved.phase != Game.OVER) {
            Button cont = Ui.button(this, "Weiterspielen", Ui.GREEN);
            cont.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    if (game == null) {
                        secret = prefs.getBoolean("saveSecret", true);
                        strongAi = prefs.getBoolean("saveStrong", false);
                    }
                    game = saved;
                    showGame();
                }
            });
            box.addView(cont, wide());
        }
        Button neu = Ui.button(this, "Neues Spiel", Ui.GOLD);
        neu.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showSetup();
            }
        });
        box.addView(neu, wide());
        Button rules = Ui.button(this, "Spielregeln", Ui.PANEL_LIGHT);
        rules.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showRules();
            }
        });
        box.addView(rules, wide());
        Button join = Ui.button(this, "WLAN-Spiel beitreten", Color.parseColor("#3A6FB5"));
        join.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showJoin();
            }
        });
        box.addView(join, Ui.lp(Ui.dp(this, 330), -2));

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
        final LinearLayout box = Ui.vbox(this);
        int pad = Ui.dp(this, 20);
        box.setPadding(pad, pad, pad, pad);
        box.addView(Ui.text(this, "Neues Spiel", 30, Ui.GOLD, true));
        box.addView(Ui.spacer(this, 10));

        LinearLayout cols = Ui.hbox(this);
        cols.setGravity(Gravity.TOP);
        box.addView(cols);
        final LinearLayout left = Ui.panel(this);
        cols.addView(left, Ui.margins(new LinearLayout.LayoutParams(0, -2, 1), 0, 0, Ui.dp(this, 10), 0));
        final LinearLayout right = Ui.panel(this);
        cols.addView(right, new LinearLayout.LayoutParams(0, -2, 1));

        final List<EditText> nameEdits = new ArrayList<>();
        final boolean[] comp = new boolean[4];
        for (int i = 0; i < 4; i++) comp[i] = prefs.getBoolean("comp" + i, false);
        final int[] cards = {prefs.getInt("cards", 0)};
        final CheckBox[] boxes = new CheckBox[2];
        final Button go = Ui.button(this, "Los geht’s!", Ui.GREEN);
        final Runnable[] rebuild = new Runnable[1];
        rebuild[0] = new Runnable() {
            @Override
            public void run() {
                final MainActivity a = MainActivity.this;
                List<String> keep = new ArrayList<>();
                for (EditText e : nameEdits) keep.add(e.getText().toString());
                left.removeAllViews();
                right.removeAllViews();
                nameEdits.clear();
                left.addView(Ui.text(a, "Wo wird gespielt?", 18, Ui.TEXT, true));
                LinearLayout mode = Ui.hbox(a);
                String[] modes = {"An einem Tablet", "Mehrere Tablets (WLAN)"};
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
                {
                    if (setupNetwork && setupPlayers > 3) setupPlayers = 3;
                    if (setupNetwork) {
                        left.addView(Ui.text(a, "Die anderen tippen auf ihrem Tablet auf „WLAN-Spiel beitreten“. "
                                        + "Alle Tablets müssen im selben WLAN sein. Zusammen höchstens 4 Spieler.",
                                14, Ui.MUTED, false), Ui.margins(Ui.lp(-1, -2), 0, 0, 0, Ui.dp(a, 8)));
                    }
                    left.addView(Ui.text(a, setupNetwork ? "Wie viele spielen an DIESEM Tablet?" : "Wie viele spielen mit?", 18, Ui.TEXT, true));
                    LinearLayout row = Ui.hbox(a);
                    for (int n = 1; n <= (setupNetwork ? 3 : 4); n++) {
                        final int nn = n;
                        Button b = Ui.smallButton(a, String.valueOf(n), n == setupPlayers ? Ui.GOLD : Ui.PANEL_LIGHT);
                        b.setOnClickListener(new View.OnClickListener() {
                            @Override
                            public void onClick(View v) {
                                setupPlayers = nn;
                                rebuild[0].run();
                            }
                        });
                        row.addView(b, Ui.margins(Ui.lp(Ui.dp(a, 56), -2), 0, Ui.dp(a, 6), Ui.dp(a, 8), 0));
                    }
                    left.addView(row);
                    left.addView(Ui.spacer(a, 10));
                    left.addView(Ui.text(a, "Namen (🤖 = Computer spielt)", 18, Ui.TEXT, true));
                    for (int i = 0; i < setupPlayers; i++) {
                        final int ii = i;
                        LinearLayout r = Ui.hbox(a);
                        View chip = new View(a);
                        chip.setBackground(Ui.roundStroke(Ui.PLAYER[i], Ui.dp(a, 14), Ui.dp(a, 2), Color.BLACK));
                        r.addView(chip, Ui.margins(Ui.lp(Ui.dp(a, 28), Ui.dp(a, 28)), 0, 0, Ui.dp(a, 10), 0));
                        String def = i < keep.size() ? keep.get(i) : prefs.getString("name" + i, Ui.PLAYER_COLOR_NAME[i]);
                        EditText e = Ui.edit(a, def, "Name " + (i + 1));
                        nameEdits.add(e);
                        r.addView(e, new LinearLayout.LayoutParams(0, -2, 1));
                        Button c = Ui.smallButton(a, comp[i] ? "🤖 Computer" : "Mensch", comp[i] ? Color.parseColor("#7B5CC8") : Ui.PANEL_LIGHT);
                        c.setOnClickListener(new View.OnClickListener() {
                            @Override
                            public void onClick(View v) {
                                comp[ii] = !comp[ii];
                                rebuild[0].run();
                            }
                        });
                        r.addView(c, Ui.margins(Ui.lp(Ui.dp(a, 130), -2), Ui.dp(a, 8), 0, 0, 0));
                        left.addView(r, Ui.margins(Ui.lp(-1, -2), 0, Ui.dp(a, 8), 0, 0));
                    }
                }

                // rechte Spalte
                int players = setupNetwork ? 4 : setupPlayers;
                right.addView(Ui.text(a, "Schatzkarten pro Spieler", 18, Ui.TEXT, true));
                LinearLayout cr = Ui.hbox(a);
                int[] opts = {3, 5, 8, 0};
                for (final int o : opts) {
                    Button b = Ui.smallButton(a, o == 0 ? "alle" : String.valueOf(o), o == cards[0] ? Ui.GOLD : Ui.PANEL_LIGHT);
                    b.setOnClickListener(new View.OnClickListener() {
                        @Override
                        public void onClick(View v) {
                            cards[0] = o;
                            rebuild[0].run();
                        }
                    });
                    cr.addView(b, Ui.margins(Ui.lp(-2, -2), 0, Ui.dp(a, 6), Ui.dp(a, 8), 0));
                }
                right.addView(cr);
                right.addView(Ui.text(a, "„alle“: Die 24 Karten werden gleichmäßig verteilt (bei "
                                + (setupNetwork ? "2 / 3 / 4 Spielern 12 / 8 / 6" : players + " Spieler" + (players == 1 ? "" : "n") + " je " + (24 / players))
                                + " Karten). Weniger Karten = kürzeres Spiel.", 14, Ui.MUTED, false),
                        Ui.margins(Ui.lp(-1, -2), 0, Ui.dp(a, 6), 0, Ui.dp(a, 10)));
                boolean oldHome = boxes[0] != null ? boxes[0].isChecked() : prefs.getBoolean("home", true);
                boolean oldSecret = boxes[1] != null ? boxes[1].isChecked() : prefs.getBoolean("secret", true);
                boxes[0] = check("Zum Schluss zurück zur eigenen Startecke, um zu gewinnen", oldHome);
                right.addView(boxes[0]);
                boxes[1] = check("Zielkarten geheim (sonst sieht jeder alle Ziele – gut für kleine Kinder)", oldSecret);
                if (!setupNetwork) right.addView(boxes[1], Ui.margins(Ui.lp(-1, -2), 0, Ui.dp(a, 8), 0, 0));
                {
                    boolean anyComp = false;
                    for (int i = 0; i < setupPlayers; i++) anyComp |= comp[i];
                    if (anyComp) {
                        right.addView(Ui.text(a, "Computer spielt …", 18, Ui.TEXT, true), Ui.margins(Ui.lp(-1, -2), 0, Ui.dp(a, 12), 0, 0));
                        LinearLayout sr = Ui.hbox(a);
                        String[] lv = {"gemütlich", "schlau"};
                        for (int i = 0; i < 2; i++) {
                            final boolean strong = i == 1;
                            Button b = Ui.smallButton(a, lv[i], strong == strongAi ? Ui.GOLD : Ui.PANEL_LIGHT);
                            b.setOnClickListener(new View.OnClickListener() {
                                @Override
                                public void onClick(View v) {
                                    strongAi = strong;
                                    rebuild[0].run();
                                }
                            });
                            sr.addView(b, Ui.margins(new LinearLayout.LayoutParams(0, -2, 1), 0, Ui.dp(a, 6), i == 0 ? Ui.dp(a, 8) : 0, 0));
                        }
                        right.addView(sr);
                    }
                }
            }
        };
        strongAi = prefs.getBoolean("strong", false);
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
                boolean home = boxes[0].isChecked();
                SharedPreferences.Editor ed = prefs.edit();
                ed.putInt("cards", cards[0]).putBoolean("home", home).putInt("players", setupPlayers);
                String[] names = new String[setupPlayers];
                boolean[] c = new boolean[setupPlayers];
                for (int i = 0; i < setupPlayers; i++) {
                    String n = nameEdits.get(i).getText().toString().trim();
                    if (n.isEmpty()) n = Ui.PLAYER_COLOR_NAME[i];
                    names[i] = n;
                    c[i] = comp[i];
                    ed.putString("name" + i, n).putBoolean("comp" + i, comp[i]);
                }
                ed.putBoolean("strong", strongAi);
                if (setupNetwork) {
                    ed.apply();
                    hostGame(names, c, cards[0], home, System.nanoTime());
                    return;
                }
                secret = boxes[1].isChecked();
                ed.putBoolean("secret", secret).apply();
                game = new Game(names, c, cards[0], home, System.nanoTime());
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

    private CheckBox check(String label, boolean on) {
        CheckBox c = new CheckBox(this);
        c.setText(label);
        c.setChecked(on);
        c.setTextColor(Ui.TEXT);
        c.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        c.setButtonTintList(ColorStateList.valueOf(Ui.GOLD));
        return c;
    }

    // ------------------------------------------------------------- Regeln

    private void showRules() {
        final String before = screen;
        screen = "rules";
        aiToken++;
        root.removeAllViews();
        LinearLayout box = Ui.vbox(this);
        int pad = Ui.dp(this, 24);
        box.setPadding(pad, pad, pad, pad);
        box.addView(Ui.text(this, "Spielregeln", 30, Ui.GOLD, true));
        box.addView(AppUpdate.button(this));
        String[][] parts = {
                {"Ziel", "Im Irrgarten liegen 24 Schätze. Jeder bekommt geheime Schatzkarten. Wer zuerst alle eigenen Schätze eingesammelt hat und wieder in seiner Startecke steht, gewinnt."},
                {"1. Platte einschieben", "Eine Platte liegt immer übrig (rechts neben dem Brett). Tippe sie an oder drücke „Drehen“, bis die Gänge passen. Dann tippe auf einen goldenen Pfeil am Rand: Die Platte erscheint dort als Vorschau. Nochmal auf den Pfeil tippen (oder „Einschieben“) – die ganze Reihe rutscht um ein Feld weiter. Die Platte, die auf der anderen Seite herausfällt, ist die neue übrige Platte."},
                {"Feste Platten", "Platten mit vier grauen Steinchen in den Ecken liegen fest. Deshalb kann man nur jede zweite Reihe und Spalte verschieben."},
                {"Nicht zurückschieben", "Man darf die Platte nicht genau dort wieder einschieben, wo sie gerade herausgefallen ist (das würde den letzten Zug einfach rückgängig machen). Dieser Pfeil ist grau und durchgestrichen."},
                {"Figuren auf der Platte", "Wird eine Figur mit ihrer Platte aus dem Brett geschoben, kommt sie auf der anderen Seite auf der neu eingeschobenen Platte wieder herein."},
                {"2. Figur ziehen", "Danach darf die Figur beliebig weit über offene Gänge laufen. Alle erreichbaren Felder leuchten. Tippe auf eines. Man darf auch stehen bleiben. Mehrere Figuren dürfen auf einem Feld stehen."},
                {"Schatz finden", "Endet der Zug genau auf dem Schatz der eigenen, obersten Karte, ist er gefunden. Dann gilt die nächste Karte. Andere Schätze zählen nicht."},
                {"Geheime Karten", "Sitzen mehrere an einem Tablet: Wer dran ist, drückt „Karte zeigen“ – die anderen schauen weg. Beim nächsten Spieler wird die Karte automatisch wieder verdeckt. Wer alleine an einem Tablet sitzt, sieht seine Karte immer. Andere Tablets bekommen fremde Karten gar nicht zu sehen."},
                {"WLAN und gemischt", "Ein Tablet öffnet das Spiel im WLAN („Mehrere Tablets“), die anderen tippen auf „WLAN-Spiel beitreten“. An jedem Tablet können 1 bis 3 Personen sitzen – zusammen höchstens 4 Spieler. So lässt sich gemischt spielen: z. B. zwei an einem Tablet und eine Person am zweiten Tablet."},
                {"Computer", "Plätze können vom Computer gespielt werden („gemütlich“ oder „schlau“) – an einem Tablet und auch im WLAN-Spiel (dort stellt sie das Gastgeber-Tablet ein). Mit nur einem Spieler kann man auch alleine üben."},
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
        root.removeAllViews();
        LinearLayout row = Ui.hbox(this);
        row.setGravity(Gravity.TOP);
        board = new BoardView(this);
        board.setGame(game, this);
        int m = Ui.dp(this, 4);
        row.addView(board, Ui.margins(new LinearLayout.LayoutParams(0, -1, 1), m, m, m, m));

        LinearLayout side = Ui.vbox(this);
        int pad = Ui.dp(this, 10);
        side.setPadding(pad, pad, pad, pad);

        turnLabel = Ui.text(this, "", 21, Ui.TEXT, true);
        turnLabel.setGravity(Gravity.CENTER);
        int tp = Ui.dp(this, 7);
        turnLabel.setPadding(tp, tp, tp, tp);
        side.addView(turnLabel, Ui.lp(-1, -2));

        // Zielkarte
        cardBox = Ui.hbox(this);
        cardBox.setPadding(tp, tp / 2, tp, tp / 2);
        targetSymbol = Ui.text(this, "", 40, Color.BLACK, false);
        targetSymbol.setGravity(Gravity.CENTER);
        cardBox.addView(targetSymbol, Ui.margins(Ui.lp(Ui.dp(this, 64), -2), 0, 0, Ui.dp(this, 8), 0));
        LinearLayout ct = Ui.vbox(this);
        targetHint = Ui.text(this, "", 13, Color.parseColor("#5A3D1A"), false);
        ct.addView(targetHint);
        targetName = Ui.text(this, "", 20, Color.parseColor("#2A1A08"), true);
        ct.addView(targetName);
        cardBox.addView(ct, new LinearLayout.LayoutParams(0, -2, 1));
        side.addView(cardBox, Ui.margins(Ui.lp(-1, -2), 0, Ui.dp(this, 8), 0, 0));
        showCardBtn = Ui.smallButton(this, "Karte zeigen", Color.parseColor("#8A6A3A"));
        showCardBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                cardShown = !cardShown;
                update();
            }
        });
        side.addView(showCardBtn, Ui.margins(Ui.lp(-1, -2), 0, Ui.dp(this, 4), 0, 0));

        // Übrige Platte
        LinearLayout spareRow = Ui.hbox(this);
        spare = new SpareView(this);
        spare.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (myTurn() && game.phase == Game.PUSH) act("rot", -1);
            }
        });
        spareRow.addView(spare, Ui.margins(Ui.lp(Ui.dp(this, 92), Ui.dp(this, 92)), 0, 0, Ui.dp(this, 10), 0));
        LinearLayout spareBtns = Ui.vbox(this);
        rotateBtn = Ui.smallButton(this, "↻ Drehen", Ui.GOLD);
        rotateBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                act("rot", -1);
            }
        });
        spareBtns.addView(rotateBtn, Ui.lp(-1, -2));
        pushBtn = Ui.smallButton(this, "Einschieben", Ui.GREEN);
        pushBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (selectedSlot >= 0) act("push", selectedSlot);
            }
        });
        spareBtns.addView(pushBtn, Ui.margins(Ui.lp(-1, -2), 0, Ui.dp(this, 6), 0, 0));
        stayBtn = Ui.smallButton(this, "Stehen bleiben", Ui.PANEL_LIGHT);
        stayBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                act("move", game.pos[game.current]);
            }
        });
        spareBtns.addView(stayBtn, Ui.margins(Ui.lp(-1, -2), 0, Ui.dp(this, 6), 0, 0));
        spareRow.addView(spareBtns, new LinearLayout.LayoutParams(0, -2, 1));
        side.addView(spareRow, Ui.margins(Ui.lp(-1, -2), 0, Ui.dp(this, 10), 0, 0));

        messageView = Ui.text(this, "", 15, Ui.TEXT, false);
        side.addView(messageView, Ui.margins(Ui.lp(-1, -2), 0, Ui.dp(this, 8), 0, Ui.dp(this, 8)));

        netStatus = Ui.text(this, "", 15, Ui.GOLD, false);
        side.addView(netStatus, Ui.margins(Ui.lp(-1, -2), 0, 0, 0, Ui.dp(this, 6)));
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
        side.addView(playersBox, Ui.lp(-1, -2));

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
                    testMove();
                }
            });
            side.addView(test, 0, Ui.margins(Ui.lp(-1, -2), 0, 0, 0, Ui.dp(this, 6)));
        }

        ScrollView sv = new ScrollView(this);
        sv.addView(side);
        sv.setBackgroundColor(Ui.PANEL);
        row.addView(sv, new LinearLayout.LayoutParams(Ui.dp(this, 320), -1));
        root.addView(row, new FrameLayout.LayoutParams(-1, -1));

        overlay = new FrameLayout(this);
        overlay.setBackgroundColor(Color.argb(200, 10, 20, 14));
        overlay.setClickable(true);
        overlay.setVisibility(View.GONE);
        root.addView(overlay, new FrameLayout.LayoutParams(-1, -1));
        aiKey = "";
        update();
    }

    /** Nur für automatische Tests: macht einen sinnvollen Zug für den Spieler, der dran ist. */
    private void testMove() {
        if (game.phase == Game.PUSH) {
            Ai.Plan p = Ai.plan(game, rnd, true);
            for (int k = 0; k < p.rotations; k++) act("rot", -1);
            act("push", p.slot);
        } else if (game.phase == Game.MOVE) {
            act("move", Ai.moveTarget(game));
        }
    }

    @Override
    public void onCell(int cell) {
        if (myTurn() && game.phase == Game.MOVE) act("move", cell);
    }

    @Override
    public void onSlot(int slot) {
        if (!myTurn() || game.phase != Game.PUSH) return;
        if (slot == game.blockedSlot()) {
            Toast.makeText(this, "Hier ist die Platte gerade herausgefallen – dort darf sie nicht zurück.", Toast.LENGTH_SHORT).show();
            return;
        }
        if (slot == selectedSlot) {
            act("push", slot);
        } else {
            selectedSlot = slot;
            update();
        }
    }

    private boolean isLocal(int p) {
        return session == null || session.isMine(p);
    }

    /** Ist ein Mensch an DIESEM Tablet dran? */
    private boolean myTurn() {
        if (game == null) return false;
        return isLocal(game.current) && !game.computer[game.current];
    }

    /** Menschliche Spieler an diesem Tablet. */
    private List<Integer> localHumans() {
        List<Integer> r = new ArrayList<>();
        for (int p = 0; p < game.players(); p++) if (isLocal(p) && !game.computer[p]) r.add(p);
        return r;
    }

    /** Spieler, dessen Karte dieses Tablet zeigt (-1 = keiner). */
    private int viewer() {
        if (myTurn()) return game.current;
        List<Integer> h = localHumans();
        return h.size() == 1 ? h.get(0) : -1;
    }

    /** Führt eine Spielaktion aus – direkt oder über den WLAN-Gastgeber. */
    private void act(String a, int v) {
        if ("push".equals(a)) selectedSlot = -1;
        if (session != null) {
            session.act(a, v);
            return;
        }
        switch (a) {
            case "rot":
                game.rotateSpare();
                break;
            case "push":
                game.push(v);
                break;
            case "move":
                game.move(v);
                break;
        }
        update();
    }

    private void update() {
        if (game == null || board == null) return;
        int cur = game.current;
        boolean mine = myTurn();
        boolean over = game.phase == Game.OVER;
        String key = game.turns + "/" + cur;
        if (!key.equals(turnKey)) {
            turnKey = key;
            cardShown = false;
            selectedSlot = -1;
        }
        if (game.phase != Game.PUSH) selectedSlot = -1;
        if (!over) overDismissed = false;

        int col = Ui.PLAYER[cur];
        turnLabel.setText(over ? "Spielende"
                : session != null && mine ? (localHumans().size() == 1 ? "Du bist dran, " : "Hier dran: ") + game.names[cur] + "!"
                : game.computer[cur] ? game.names[cur] + " (Computer) ist dran" : game.names[cur] + " ist dran");
        turnLabel.setBackground(Ui.round(over ? Ui.GOLD : col, Ui.dp(this, 10)));
        turnLabel.setTextColor(Ui.isLight(over ? Ui.GOLD : col) ? Color.BLACK : Color.WHITE);

        // Zielkarte
        int vw = viewer();
        int t = vw >= 0 ? game.target(vw) : -1;
        boolean hideMode = session != null || secret;
        boolean needsHiding = hideMode && t >= 0 && localHumans().size() > 1;
        boolean visible = vw >= 0 && (!needsHiding || cardShown);
        int targetCell = -1;
        cardBox.setBackground(Ui.roundStroke(visible || vw < 0 ? Ui.PARCHMENT : Color.parseColor("#C9A86A"),
                Ui.dp(this, 12), Ui.dp(this, 3), Color.parseColor("#8A6A3A")));
        String who = vw >= 0 ? game.names[vw] : "";
        if (vw < 0) {
            targetSymbol.setText(game.computer[cur] ? "🤖" : "⏳");
            targetHint.setText(over ? "" : game.computer[cur] ? "Der Computer überlegt …" : "Gerade am Zug:");
            targetName.setText(over ? "" : game.names[cur]);
        } else if (t == -2) {
            targetSymbol.setText("🏠");
            targetHint.setText(who + ": alle Schätze gefunden!");
            targetName.setText("Zurück zur Startecke");
            targetCell = Game.HOME[vw];
        } else if (t < 0) {
            targetSymbol.setText("🏆");
            targetHint.setText(who);
            targetName.setText("Alle Schätze gefunden");
        } else if (!visible) {
            targetSymbol.setText("❓");
            targetHint.setText("Karte von " + who + " (" + game.cards.get(vw).size() + " übrig)");
            targetName.setText("Verdeckt");
        } else {
            targetSymbol.setText(Game.SYMBOL[t]);
            int c = game.cellOf(t);
            targetHint.setText((localHumans().size() == 1 && session != null ? "Deine Karte" : "Karte von " + who) + " (" + game.cards.get(vw).size() + " übrig)");
            targetName.setText(Game.SYMBOL_NAME[t] + (c < 0 ? " – liegt auf der übrigen Platte!" : ""));
            targetCell = c;
        }
        showCardBtn.setText(cardShown ? "Karte verdecken" : "Karte zeigen (andere wegsehen!)");
        showCardBtn.setVisibility(needsHiding && !over ? View.VISIBLE : View.GONE);

        spare.set(game.spareOpen, game.spareTreasure);
        boolean push = mine && game.phase == Game.PUSH;
        boolean move = mine && game.phase == Game.MOVE;
        rotateBtn.setVisibility(push ? View.VISIBLE : View.GONE);
        pushBtn.setVisibility(push ? View.VISIBLE : View.GONE);
        pushBtn.setEnabled(selectedSlot >= 0);
        stayBtn.setVisibility(move ? View.VISIBLE : View.GONE);
        endBtn.setText(session != null ? (session.isHost && over ? "Neue Runde" : "Spiel verlassen") : over ? "Neues Spiel" : "Menü");

        String msg = game.message;
        if (push && selectedSlot >= 0) msg = "Vorschau: So kommt die Platte hinein. Nochmal auf dieselbe Stelle tippen oder „Einschieben“ drücken. Drehen geht weiterhin.";
        if (!mine && !over) {
            msg = game.computer[cur] ? game.names[cur] + " (Computer) ist am Zug …"
                    : game.names[cur] + (game.phase == Game.PUSH ? " schiebt gerade eine Platte ein …" : " zieht gerade die Figur …");
            if (!game.message.isEmpty() && game.message.contains("gefunden")) msg = game.message.split("\n")[0] + "\n" + msg;
        }
        messageView.setText(msg);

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
        playersBox.addView(Ui.text(this, "Gefundene Schätze", 15, Ui.MUTED, true));
        for (int p = 0; p < game.players(); p++) {
            LinearLayout r = Ui.hbox(this);
            View chip = new View(this);
            chip.setBackground(Ui.roundStroke(Ui.PLAYER[p], Ui.dp(this, 10), Ui.dp(this, 2), Color.BLACK));
            r.addView(chip, Ui.margins(Ui.lp(Ui.dp(this, 20), Ui.dp(this, 20)), 0, 0, Ui.dp(this, 8), 0));
            StringBuilder s = new StringBuilder();
            for (int c : game.found.get(p)) s.append(Game.SYMBOL[c]);
            int left = game.cards.get(p).size();
            String label = game.names[p] + (session != null && session.isMine(p) && !game.computer[p] ? " (hier)" : "") + (game.computer[p] ? " 🤖" : "")
                    + (session != null && !session.isConnected(p) ? " – getrennt" : "")
                    + " · " + game.found.get(p).size() + "/" + game.cardsEach
                    + (left == 0 && !over && game.returnHome ? " · 🏠" : "");
            LinearLayout tx = Ui.vbox(this);
            tx.addView(Ui.text(this, label, 15, p == cur && !over ? Ui.GOLD : Ui.TEXT, p == cur));
            if (s.length() > 0) tx.addView(Ui.text(this, s.toString(), 15, Ui.TEXT, false));
            r.addView(tx, new LinearLayout.LayoutParams(0, -2, 1));
            playersBox.addView(r, Ui.margins(Ui.lp(-1, -2), 0, Ui.dp(this, 5), 0, 0));
        }

        board.update(game);
        board.setModes(push, move, move ? game.reachable() : null, push ? selectedSlot : -1, targetCell);

        if (over && !overDismissed) showOver();
        else overlay.setVisibility(View.GONE);

        scheduleComputer();
    }

    /** Gleiche Partie? (Im WLAN kommt nach jeder Aktion ein neues Spielstand-Objekt.) */
    private boolean sameGame(Game g) {
        return game != null && (session != null ? game.turns == g.turns && game.current == g.current : g == game);
    }

    // ------------------------------------------------------------ Computer

    private void scheduleComputer() {
        if (game == null || game.phase == Game.OVER || !game.computer[game.current]) return;
        if (session != null && !(session.isHost && session.isMine(game.current))) return;
        String key = game.turns + "/" + game.phase + "/" + game.pushCount;
        if (key.equals(aiKey)) return;
        aiKey = key;
        final int token = ++aiToken;
        final Game g = game;
        if (game.phase == Game.PUSH) {
            final Ai.Plan p = Ai.plan(game, rnd, strongAi);
            final int[] step = {0};
            main.postDelayed(new Runnable() {
                @Override
                public void run() {
                    if (token != aiToken || !sameGame(g) || !"game".equals(screen)) return;
                    if (step[0] < p.rotations) {
                        step[0]++;
                        act("rot", -1);
                        main.postDelayed(this, 450);
                    } else if (step[0] == p.rotations) {
                        step[0]++;
                        board.setModes(true, false, null, p.slot, -1);
                        main.postDelayed(this, 900);
                    } else {
                        aiKey = "";
                        act("push", p.slot);
                    }
                }
            }, 900);
        } else {
            main.postDelayed(new Runnable() {
                @Override
                public void run() {
                    if (token != aiToken || !sameGame(g) || !"game".equals(screen)) return;
                    act("move", Ai.moveTarget(game));
                }
            }, 1100);
        }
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

    private void showOver() {
        LinearLayout box = overlayPanel();
        box.addView(centered("🏆", 60, Ui.TEXT, false));
        box.addView(centered(game.winner >= 0 ? game.names[game.winner] + " hat gewonnen!" : "Spielende", 30, Ui.GOLD, true));
        box.addView(Ui.spacer(this, 10));
        List<Integer> order = new ArrayList<>();
        for (int p = 0; p < game.players(); p++) order.add(p);
        Collections.sort(order, new Comparator<Integer>() {
            @Override
            public int compare(Integer a, Integer b) {
                if (a == game.winner) return -1;
                if (b == game.winner) return 1;
                return game.found.get(b).size() - game.found.get(a).size();
            }
        });
        for (int p : order) {
            StringBuilder s = new StringBuilder(game.names[p] + ": " + game.found.get(p).size() + " von " + game.cardsEach + "  ");
            for (int c : game.found.get(p)) s.append(Game.SYMBOL[c]);
            box.addView(centered(s.toString(), 18, Ui.TEXT, false));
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
                    .setPositiveButton("Ja, verlassen", new android.content.DialogInterface.OnClickListener() {
                        @Override
                        public void onClick(android.content.DialogInterface d, int which) {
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
                .setPositiveButton("Ja, zum Hauptmenü", new android.content.DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(android.content.DialogInterface d, int which) {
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

    private void hostGame(String[] names, boolean[] comp, int cards, boolean home, long seed) {
        try {
            session = Session.host(names, comp, cards, home, seed, device, poster, Connection.PORT);
        } catch (IOException e) {
            Toast.makeText(this, "WLAN-Spiel konnte nicht geöffnet werden: " + e.getMessage(), Toast.LENGTH_LONG).show();
            return;
        }
        session.setListener(this);
        game = null;
        nsd.register("Schiebe-Irrgarten – " + names[0], session.port());
        showLobby();
    }

    @Override
    public void onChanged() {
        if (session == null) return;
        Game v = session.view();
        if (v != null) {
            boolean newRound = game == null || v.pushCount < game.pushCount;
            game = v;
            if ("game".equals(screen) && !newRound) update();
            else if ("game".equals(screen) || "lobby".equals(screen)) showGame();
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
        List<String> names = session.lobbyNames();
        panel.addView(Ui.text(this, "Dabei sind (" + names.size() + " von höchstens 4):", 18, Ui.TEXT, true));
        for (int i = 0; i < names.size(); i++) {
            LinearLayout r = Ui.hbox(this);
            View chip = new View(this);
            chip.setBackground(Ui.roundStroke(Ui.PLAYER[i], Ui.dp(this, 12), Ui.dp(this, 2), Color.BLACK));
            r.addView(chip, Ui.margins(Ui.lp(Ui.dp(this, 24), Ui.dp(this, 24)), 0, 0, Ui.dp(this, 10), 0));
            int tab = session.lobbyTablet(i);
            r.addView(Ui.text(this, names.get(i) + (session.lobbyComputer(i) ? " 🤖" : "")
                    + "  ·  Tablet " + tab + (tab == 1 ? " (Gastgeber)" : ""), 18, Ui.TEXT, false));
            panel.addView(r, Ui.margins(Ui.lp(-1, -2), 0, Ui.dp(this, 8), 0, 0));
        }
        panel.addView(Ui.text(this, session.lobbyRules(), 15, Ui.MUTED, false), Ui.margins(Ui.lp(-1, -2), 0, Ui.dp(this, 12), 0, 0));
        box.addView(panel, Ui.lp(Ui.dp(this, 560), -2));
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
        box.addView(Ui.text(this, "Wie viele spielen an DIESEM Tablet?", 18, Ui.TEXT, true));
        final LinearLayout countRow = Ui.hbox(this);
        box.addView(countRow);
        final LinearLayout nameBox = Ui.vbox(this);
        box.addView(nameBox, Ui.margins(Ui.lp(Ui.dp(this, 400), -2), 0, Ui.dp(this, 6), 0, Ui.dp(this, 16)));
        final List<EditText> nameEdits = new ArrayList<>();
        final int[] count = {Math.max(1, Math.min(3, prefs.getInt("joinCount", 1)))};
        final Runnable[] build = new Runnable[1];
        build[0] = new Runnable() {
            @Override
            public void run() {
                MainActivity a = MainActivity.this;
                List<String> keep = new ArrayList<>();
                for (EditText e : nameEdits) keep.add(e.getText().toString());
                countRow.removeAllViews();
                nameBox.removeAllViews();
                nameEdits.clear();
                for (int n = 1; n <= 3; n++) {
                    final int nn = n;
                    Button b = Ui.smallButton(a, String.valueOf(n), n == count[0] ? Ui.GOLD : Ui.PANEL_LIGHT);
                    b.setOnClickListener(new View.OnClickListener() {
                        @Override
                        public void onClick(View v) {
                            count[0] = nn;
                            build[0].run();
                        }
                    });
                    countRow.addView(b, Ui.margins(Ui.lp(Ui.dp(a, 56), -2), 0, Ui.dp(a, 6), Ui.dp(a, 8), 0));
                }
                for (int i = 0; i < count[0]; i++) {
                    String def = i < keep.size() ? keep.get(i) : prefs.getString(i == 0 ? "netname" : "netname" + i, "");
                    EditText e = Ui.edit(a, def, "Name " + (i + 1));
                    nameEdits.add(e);
                    nameBox.addView(e, Ui.margins(Ui.lp(-1, -2), 0, Ui.dp(a, 6), 0, 0));
                }
            }
        };
        build[0].run();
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
                joinGame(a, nameEdits);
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
                            joinGame(g.getValue(), nameEdits);
                        }
                    });
                    found.addView(b, Ui.margins(Ui.lp(-1, -2), 0, Ui.dp(MainActivity.this, 6), 0, 0));
                }
            }
        });
    }

    private void joinGame(String address, List<EditText> edits) {
        String[] names = new String[edits.size()];
        SharedPreferences.Editor ed = prefs.edit().putInt("joinCount", names.length);
        for (int i = 0; i < names.length; i++) {
            String n = edits.get(i).getText().toString().trim();
            if (n.isEmpty()) n = "Spieler " + (i + 1);
            names[i] = n;
            ed.putString(i == 0 ? "netname" : "netname" + i, n);
        }
        ed.apply();
        nsd.stopDiscovery();
        session = Session.join(address, names, device, poster);
        session.setListener(this);
        game = null;
        showLobby();
    }
}
