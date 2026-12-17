package de.bb6.wunderwald;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.os.Bundle;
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

import android.os.Handler;
import android.os.Looper;
import android.widget.Toast;

import org.json.JSONObject;

import java.io.IOException;
import java.util.Map;
import java.util.UUID;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import de.bb6.wunderwald.game.Board;
import de.bb6.wunderwald.game.Game;
import de.bb6.wunderwald.net.Connection;
import de.bb6.wunderwald.net.NsdHelper;
import de.bb6.wunderwald.net.Session;
import de.bb6.wunderwald.ui.BoardView;
import de.bb6.wunderwald.ui.DiceView;
import de.bb6.wunderwald.ui.Ui;

public class MainActivity extends Activity implements BoardView.Listener, Session.Listener {

    /** Die laufende Partie überlebt das Drehen des Bildschirms. */
    private static Game game;
    /** Laufendes WLAN-Spiel (null = Spiel an einem Tablet). */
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
    private TextView netStatus;
    private Button reconnectBtn;
    private boolean setupNetwork;
    private int joinPlayers = 1;
    private int setupCpu = 0, setupLevel = 1, setupPasch = Game.PASCH_PEEK;
    private final Runnable computerTurn = new Runnable() {
        @Override
        public void run() {
            if (session == null && game != null && "game".equals(screen) && game.computerStep()) update();
        }
    };

    private SharedPreferences prefs;
    private FrameLayout root;
    private String screen = "";
    private boolean demo;

    // Spielbildschirm
    private BoardView board;
    private DiceView dice;
    private TextView turnLabel, wantedSymbol, wantedName, deckInfo, messageView;
    private Button rollBtn, paschBtn, swapBtn, jumpBtn, die1Btn, die2Btn, skipBtn, cancelBtn, okBtn, endBtn;
    private LinearLayout playersBox;
    private FrameLayout overlay;
    private boolean peekOpen;
    private boolean overDismissed;

    // Vorauswahl
    private int setupPlayers = 2;
    /** WLAN: Spieler an diesem Tablet. */
    private int setupNetPlayers = 1;
    private int setupGoal = 3;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        prefs = getSharedPreferences("wunderwald", MODE_PRIVATE);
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

    /** Nur für automatische Tests: öffnet direkt ein Spiel mit festen Würfeln. */
    private void startDemo(String mode) {
        demo = true;
        if (mode.startsWith("lobby")) {
            List<String> names = new ArrayList<>();
            names.add("Anna");
            if ("lobby2".equals(mode)) names.add("Ben");
            hostGame(names, "lobby2".equals(mode) ? 1 : 0, 1, 3, true, Game.PASCH_PEEK, false, 7);
            return;
        }
        if ("cpu".equals(mode)) {
            game = new Game(new String[]{"Anna", "Kobold", "Fee"}, new boolean[]{false, true, true}, 2, 3, true,
                    Game.PASCH_SWAP_JUMP, true, 7);
            showGame();
            return;
        }
        if ("split".equals(mode) || "pasch".equals(mode)) {
            game = new Game(new String[]{"Anna", "Ben"}, new boolean[2], 1, 3, true, Game.PASCH_SWAP_JUMP, true, 7);
            if ("pasch".equals(mode)) {
                game.roll();
                game.current = 0;
                game.d1 = game.d2 = 3;
                game.used1 = game.used2 = false;
                game.phase = Game.MOVE;
                game.message = "Anna würfelt 3 und 3 – ein Pasch!";
            }
            showGame();
            return;
        }
        game = new Game(new String[]{"Anna", "Ben", "Clara"}, 3, true, true, 7);
        if ("castle".equals(mode)) {
            game.pos[0] = game.board.castle;
            game.phase = Game.GUESS;
            game.message = "Anna ist im Schloss! Tippe auf den Baum, unter dem "
                    + Game.SYMBOL_NAME[game.wanted()] + " " + Game.SYMBOL[game.wanted()] + " liegt.";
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
            if (game.phase != Game.OVER) {
                prefs.edit().putString("save_karte", game.toJson().toString()).apply();
            } else {
                clearSave();
            }
        } catch (Exception ignored) {
        }
    }

    private void clearSave() {
        if (!demo) prefs.edit().remove("save_karte").apply();
    }

    private Game loadSaved() {
        String s = prefs.getString("save_karte", null);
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

        TextView icon = Ui.text(this, "🌳🏰🌳", 54, Ui.TEXT, false);
        icon.setGravity(Gravity.CENTER);
        box.addView(icon);
        TextView title = Ui.text(this, "Wunderwald", 44, Ui.GOLD, true);
        title.setGravity(Gravity.CENTER);
        box.addView(title);
        TextView sub = Ui.text(this, "Das Märchen-Suchspiel: Würfeln, heimlich nachsehen, gut merken!", 18, Ui.MUTED, false);
        sub.setGravity(Gravity.CENTER);
        box.addView(sub);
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
        final LinearLayout box = Ui.vbox(this);
        int pad = Ui.dp(this, 20);
        box.setPadding(pad, pad, pad, pad);
        box.addView(Ui.text(this, "Neues Spiel", 30, Ui.GOLD, true));
        box.addView(Ui.spacer(this, 10));

        LinearLayout cols = Ui.hbox(this);
        cols.setGravity(Gravity.TOP);
        box.addView(cols);

        // linke Spalte: Spieler
        final LinearLayout left = Ui.panel(this);
        cols.addView(left, Ui.margins(new LinearLayout.LayoutParams(0, -2, 1), 0, 0, Ui.dp(this, 10), 0));
        // rechte Spalte: Einstellungen
        LinearLayout right = Ui.panel(this);
        cols.addView(right, new LinearLayout.LayoutParams(0, -2, 1));

        final List<EditText> nameEdits = new ArrayList<>();
        final Button go = Ui.button(this, "Los geht’s!", Ui.GREEN);
        final Runnable[] rebuild = new Runnable[1];
        rebuild[0] = new Runnable() {
            @Override
            public void run() {
                List<String> keep = new ArrayList<>();
                for (EditText e : nameEdits) keep.add(e.getText().toString());
                left.removeAllViews();
                nameEdits.clear();
                left.addView(Ui.text(MainActivity.this, "Wo wird gespielt?", 18, Ui.TEXT, true));
                LinearLayout mode = Ui.hbox(MainActivity.this);
                String[] modes = {"An einem Tablet", "Mehrere Tablets (WLAN)"};
                for (int i = 0; i < 2; i++) {
                    final boolean net = i == 1;
                    Button b = Ui.smallButton(MainActivity.this, modes[i], net == setupNetwork ? Ui.GOLD : Ui.PANEL_LIGHT);
                    b.setOnClickListener(new View.OnClickListener() {
                        @Override
                        public void onClick(View v) {
                            setupNetwork = net;
                            rebuild[0].run();
                        }
                    });
                    mode.addView(b, Ui.margins(new LinearLayout.LayoutParams(0, -2, 1), 0, Ui.dp(MainActivity.this, 6), i == 0 ? Ui.dp(MainActivity.this, 8) : 0, 0));
                }
                left.addView(mode);
                left.addView(Ui.spacer(MainActivity.this, 12));
                go.setText(setupNetwork ? "Spiel im WLAN öffnen" : "Los geht’s!");
                if (setupNetwork) {
                    left.addView(Ui.text(MainActivity.this, "Die anderen tippen auf ihrem Tablet auf „WLAN-Spiel beitreten“. Alle Tablets müssen im selben WLAN sein. Auf jedem Tablet können auch mehrere Personen spielen.", 14, Ui.MUTED, false),
                            Ui.margins(Ui.lp(-1, -2), 0, 0, 0, Ui.dp(MainActivity.this, 10)));
                }
                final int count = setupNetwork ? setupNetPlayers : setupPlayers;
                left.addView(Ui.text(MainActivity.this, setupNetwork ? "Wie viele spielen an DIESEM Tablet?" : "Wie viele spielen mit?", 18, Ui.TEXT, true));
                LinearLayout row = Ui.hbox(MainActivity.this);
                for (int n = 1; n <= (setupNetwork ? 5 : 6); n++) {
                    final int nn = n;
                    Button b = Ui.smallButton(MainActivity.this, String.valueOf(n),
                            n == count ? Ui.GOLD : Ui.PANEL_LIGHT);
                    b.setOnClickListener(new View.OnClickListener() {
                        @Override
                        public void onClick(View v) {
                            if (setupNetwork) setupNetPlayers = nn;
                            else setupPlayers = nn;
                            rebuild[0].run();
                        }
                    });
                    row.addView(b, Ui.margins(Ui.lp(Ui.dp(MainActivity.this, 56), -2), 0, Ui.dp(MainActivity.this, 6), Ui.dp(MainActivity.this, 8), 0));
                }
                left.addView(row);
                left.addView(Ui.spacer(MainActivity.this, 10));
                left.addView(Ui.text(MainActivity.this, "Namen", 18, Ui.TEXT, true));
                for (int i = 0; i < count; i++) {
                    LinearLayout r = Ui.hbox(MainActivity.this);
                    View chip = new View(MainActivity.this);
                    chip.setBackground(Ui.roundStroke(Ui.PLAYER[i], Ui.dp(MainActivity.this, 14), Ui.dp(MainActivity.this, 2), Color.BLACK));
                    r.addView(chip, Ui.margins(Ui.lp(Ui.dp(MainActivity.this, 28), Ui.dp(MainActivity.this, 28)), 0, 0, Ui.dp(MainActivity.this, 10), 0));
                    String def = i < keep.size() ? keep.get(i) : prefs.getString("name" + i, defaultName(i));
                    EditText e = Ui.edit(MainActivity.this, def, "Name " + (i + 1));
                    nameEdits.add(e);
                    r.addView(e, new LinearLayout.LayoutParams(0, -2, 1));
                    left.addView(r, Ui.margins(Ui.lp(-1, -2), 0, Ui.dp(MainActivity.this, 8), 0, 0));
                }
            }
        };

        right.addView(Ui.text(this, "Wer zuerst so viele Karten hat, gewinnt:", 18, Ui.TEXT, true));
        final LinearLayout goalRow = Ui.hbox(this);
        right.addView(goalRow);
        final Runnable[] goalBuild = new Runnable[1];
        goalBuild[0] = new Runnable() {
            @Override
            public void run() {
                goalRow.removeAllViews();
                int[] goals = {2, 3, 4, 5, 0};
                for (final int g : goals) {
                    Button b = Ui.smallButton(MainActivity.this, g == 0 ? "alle" : String.valueOf(g),
                            g == setupGoal ? Ui.GOLD : Ui.PANEL_LIGHT);
                    b.setOnClickListener(new View.OnClickListener() {
                        @Override
                        public void onClick(View v) {
                            setupGoal = g;
                            goalBuild[0].run();
                        }
                    });
                    goalRow.addView(b, Ui.margins(Ui.lp(-2, -2), 0, Ui.dp(MainActivity.this, 6), Ui.dp(MainActivity.this, 8), 0));
                }
            }
        };
        goalBuild[0].run();
        TextView goalHint = Ui.text(this, "„alle“: Es wird gespielt, bis alle 15 Karten vergeben sind. Wer dann die meisten hat, gewinnt.", 14, Ui.MUTED, false);
        right.addView(goalHint, Ui.margins(Ui.lp(-1, -2), 0, Ui.dp(this, 6), 0, Ui.dp(this, 10)));

        right.addView(Ui.text(this, "Computer-Mitspieler:", 18, Ui.TEXT, true));
        final LinearLayout cpuRow = Ui.hbox(this);
        right.addView(cpuRow);
        final LinearLayout levelRow = Ui.hbox(this);
        right.addView(levelRow, Ui.margins(Ui.lp(-1, -2), 0, 0, 0, Ui.dp(this, 10)));
        setupCpu = prefs.getInt("cpu", 0);
        setupLevel = prefs.getInt("level", 1);
        final Runnable[] cpuBuild = new Runnable[1];
        cpuBuild[0] = new Runnable() {
            @Override
            public void run() {
                cpuRow.removeAllViews();
                levelRow.removeAllViews();
                for (int n = 0; n <= 4; n++) {
                    final int nn = n;
                    Button b = Ui.smallButton(MainActivity.this, n == 0 ? "keine" : String.valueOf(n), n == setupCpu ? Ui.GOLD : Ui.PANEL_LIGHT);
                    b.setOnClickListener(new View.OnClickListener() {
                        @Override
                        public void onClick(View v) {
                            setupCpu = nn;
                            cpuBuild[0].run();
                        }
                    });
                    cpuRow.addView(b, Ui.margins(Ui.lp(-2, -2), 0, Ui.dp(MainActivity.this, 6), Ui.dp(MainActivity.this, 8), 0));
                }
                if (setupCpu == 0) return;
                String[] lv = {"Leicht", "Mittel", "Schlau"};
                for (int i = 0; i < 3; i++) {
                    final int ii = i;
                    Button b = Ui.smallButton(MainActivity.this, lv[i], i == setupLevel ? Ui.GOLD : Ui.PANEL_LIGHT);
                    b.setOnClickListener(new View.OnClickListener() {
                        @Override
                        public void onClick(View v) {
                            setupLevel = ii;
                            cpuBuild[0].run();
                        }
                    });
                    levelRow.addView(b, Ui.margins(Ui.lp(-2, -2), 0, Ui.dp(MainActivity.this, 6), Ui.dp(MainActivity.this, 8), 0));
                }
            }
        };
        cpuBuild[0].run();

        final CheckBox knock = check("Hinauswerfen: Wer auf einer fremden Figur landet, schickt sie zurück zum Start",
                prefs.getBoolean("knock", true));
        right.addView(knock);
        final CheckBox split = check("Würfel einzeln: Erst mit einer Zahl ziehen (Reihenfolge frei wählbar), dann mit der anderen in jede beliebige Richtung",
                prefs.getBoolean("split", false));
        right.addView(split, Ui.margins(Ui.lp(-1, -2), 0, Ui.dp(this, 8), 0, 0));

        right.addView(Ui.text(this, "Bei einem Pasch (zwei gleiche Zahlen):", 18, Ui.TEXT, true),
                Ui.margins(Ui.lp(-1, -2), 0, Ui.dp(this, 10), 0, 0));
        final LinearLayout paschRow = Ui.hbox(this);
        right.addView(paschRow);
        final TextView paschHint = Ui.text(this, "", 14, Ui.MUTED, false);
        right.addView(paschHint, Ui.margins(Ui.lp(-1, -2), 0, Ui.dp(this, 6), 0, 0));
        setupPasch = prefs.getInt("paschMode", prefs.getBoolean("pasch", true) ? Game.PASCH_PEEK : Game.PASCH_OFF);
        final Runnable[] paschBuild = new Runnable[1];
        paschBuild[0] = new Runnable() {
            @Override
            public void run() {
                paschRow.removeAllViews();
                String[] pl = {"Nichts Besonderes", "Baum ansehen", "Tauschen oder Springen"};
                for (int i = 0; i < 3; i++) {
                    final int ii = i;
                    Button b = Ui.smallButton(MainActivity.this, pl[i], i == setupPasch ? Ui.GOLD : Ui.PANEL_LIGHT);
                    b.setOnClickListener(new View.OnClickListener() {
                        @Override
                        public void onClick(View v) {
                            setupPasch = ii;
                            paschBuild[0].run();
                        }
                    });
                    paschRow.addView(b, Ui.margins(Ui.lp(-2, -2), 0, Ui.dp(MainActivity.this, 6), Ui.dp(MainActivity.this, 8), 0));
                }
                paschHint.setText(setupPasch == Game.PASCH_PEEK
                        ? "Statt zu ziehen darf man unter einen beliebigen Baum schauen."
                        : setupPasch == Game.PASCH_SWAP_JUMP
                        ? "Statt zu ziehen wählt man: die gesuchte Karte tauschen lassen ODER mit der Figur zu einem beliebigen Bäumchen springen und dort nachsehen."
                        : "Ein Pasch zählt wie ein normaler Wurf.");
            }
        };
        paschBuild[0].run();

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
                int humans = nameEdits.size();
                int max = 6;
                if ((!setupNetwork && humans + setupCpu < 2) || humans + setupCpu > max) {
                    Toast.makeText(MainActivity.this, !setupNetwork && humans + setupCpu < 2
                            ? "Mindestens 2 Spieler – oder Computer-Mitspieler dazunehmen."
                            : "Höchstens 6 Spieler insgesamt (Personen und Computer).", Toast.LENGTH_LONG).show();
                    return;
                }
                prefs.edit().putInt("cpu", setupCpu).putInt("level", setupLevel).apply();
                if (setupNetwork) {
                    List<String> mine = new ArrayList<>();
                    SharedPreferences.Editor ed = prefs.edit();
                    for (int i = 0; i < nameEdits.size(); i++) {
                        String n = nameEdits.get(i).getText().toString().trim();
                        if (n.isEmpty()) n = defaultName(i);
                        mine.add(n);
                        ed.putString("name" + i, n);
                    }
                    ed.putBoolean("knock", knock.isChecked()).putInt("paschMode", setupPasch)
                            .putBoolean("split", split.isChecked()).apply();
                    hostGame(mine, setupCpu, setupLevel, setupGoal, knock.isChecked(), setupPasch, split.isChecked(),
                            System.nanoTime());
                    return;
                }
                String[] names = new String[setupPlayers + setupCpu];
                boolean[] cpu = new boolean[names.length];
                SharedPreferences.Editor ed = prefs.edit();
                for (int i = 0; i < setupPlayers; i++) {
                    String n = nameEdits.get(i).getText().toString().trim();
                    if (n.isEmpty()) n = defaultName(i);
                    names[i] = n;
                    ed.putString("name" + i, n);
                }
                for (int i = 0; i < setupCpu; i++) {
                    String n = Session.CPU_NAMES[i];
                    for (int j = 0; j < setupPlayers; j++) if (names[j].equalsIgnoreCase(n)) n = n + " (Computer)";
                    names[setupPlayers + i] = n;
                    cpu[setupPlayers + i] = true;
                }
                ed.putBoolean("knock", knock.isChecked()).putInt("paschMode", setupPasch)
                        .putBoolean("split", split.isChecked()).apply();
                game = new Game(names, cpu, setupLevel, setupGoal, knock.isChecked(), setupPasch, split.isChecked(),
                        System.nanoTime());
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

    private static String defaultName(int i) {
        return Ui.PLAYER_COLOR_NAME[i];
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
        root.removeAllViews();
        LinearLayout box = Ui.vbox(this);
        int pad = Ui.dp(this, 24);
        box.setPadding(pad, pad, pad, pad);
        box.addView(Ui.text(this, "Spielregeln", 30, Ui.GOLD, true));
        box.addView(AppUpdate.button(this));
        String[][] parts = {
                {"Ziel", "Unter den 15 Bäumen im Wunderwald liegen verdeckt 15 Schätze. Alle starten im Dorf. Eine Karte zeigt, welcher Schatz gerade gesucht wird. Wer im Schloss den richtigen Baum aufdeckt, bekommt die Karte. Wer zuerst die eingestellte Zahl an Karten hat, gewinnt."},
                {"Würfeln und Ziehen", "Wer dran ist, würfelt mit zwei Würfeln. Dann darf die Figur so viele Felder gehen, wie EIN Würfel zeigt – oder wie BEIDE zusammen zeigen. Die erreichbaren Felder leuchten golden; tippe einfach auf eines. In einem Zug darf man kein Feld zweimal betreten, man darf aber über andere Figuren hinweggehen. Über den Bergpfad und die Brücken zur Insel geht es wie auf jedem anderen Weg."},
                {"Heimlich nachsehen", "Wer genau auf einem Baum landet, darf heimlich nachsehen, was darunter liegt. Die anderen schauen weg! Danach „Wieder verdecken“ drücken und das Tablet weitergeben. Gut merken, wo welcher Schatz liegt!"},
                {"Würfel einzeln (Spieloption)", "Ist „Würfel einzeln“ eingeschaltet, zählt die Summe nicht. Man wählt, mit welcher Zahl man zuerst zieht, und tippt ein leuchtendes Feld. Landet man auf einem Baum, darf man nachsehen. Danach zieht man mit der zweiten Zahl weiter, in jede beliebige Richtung, und darf dabei wieder einen Baum aufdecken. Wer nicht weiterziehen möchte, drückt „Zweiten Würfel verfallen lassen“."},
                {"Pasch (Spieloption)", "Zeigen beide Würfel dieselbe Zahl, gilt die Einstellung aus der Vorauswahl: „Baum ansehen“ heißt, man darf statt zu ziehen unter einen beliebigen Baum schauen. „Tauschen oder Springen“ heißt, man wählt statt zu ziehen: die gesuchte Karte wird gegen die nächste getauscht (sie kommt unter den Stapel), oder man springt mit der Figur zu einem beliebigen Bäumchen und schaut dort nach. Man kann aber auch ganz normal ziehen."},
                {"Das Schloss", "Das Ziel ist im Schloss oben (goldener Stern). Hinein kommt man nur von hinten: vom hinteren Tor über zwei kleine Wegpunkte. Das Vordertor ist kein Eingang. Wer genau auf dem Stern ankommt, tippt auf den Baum, unter dem der gesuchte Schatz liegt. Der Baum wird für alle aufgedeckt. Richtig geraten: Die Karte gehört dir, und eine neue Karte wird gesucht. Falsch: Pech gehabt – aber jetzt wissen alle, was dort liegt. Im nächsten Zug geht es vom Schloss aus weiter."},
                {"Hinauswerfen", "Wer genau auf dem Feld einer anderen Figur landet, schickt sie zurück zum Start. Auf dem Start und im Schloss darf man sich das Feld teilen. (Kann in der Vorauswahl ausgeschaltet werden.)"},
                {"Spielende", "Das Spiel endet, sobald jemand genug Karten hat oder alle Karten vergeben sind. Bei „alle“ gewinnt, wer die meisten Karten hat. Am Ende werden alle Bäume aufgedeckt."},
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
        peekOpen = false;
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

        turnLabel = Ui.text(this, "", 22, Ui.TEXT, true);
        turnLabel.setGravity(Gravity.CENTER);
        int tp = Ui.dp(this, 8);
        turnLabel.setPadding(tp, tp, tp, tp);
        side.addView(turnLabel, Ui.lp(-1, -2));

        LinearLayout card = Ui.hbox(this);
        card.setBackground(Ui.roundStroke(Ui.PARCHMENT, Ui.dp(this, 12), Ui.dp(this, 3), Color.parseColor("#8A6A3A")));
        card.setPadding(tp, tp / 2, tp, tp / 2);
        wantedSymbol = Ui.text(this, "", 46, Color.BLACK, false);
        card.addView(wantedSymbol, Ui.margins(Ui.lp(-2, -2), 0, 0, Ui.dp(this, 10), 0));
        LinearLayout ct = Ui.vbox(this);
        ct.addView(Ui.text(this, "Gesucht wird:", 14, Color.parseColor("#5A3D1A"), false));
        wantedName = Ui.text(this, "", 22, Color.parseColor("#2A1A08"), true);
        ct.addView(wantedName);
        deckInfo = Ui.text(this, "", 13, Color.parseColor("#5A3D1A"), false);
        ct.addView(deckInfo);
        card.addView(ct);
        side.addView(card, Ui.margins(Ui.lp(-1, -2), 0, Ui.dp(this, 8), 0, 0));

        dice = new DiceView(this);
        side.addView(dice, Ui.margins(Ui.lp(-1, Ui.dp(this, 64)), 0, Ui.dp(this, 10), 0, Ui.dp(this, 6)));

        rollBtn = Ui.button(this, "Würfeln", Ui.GOLD);
        rollBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                act("roll", -1);
            }
        });
        side.addView(rollBtn, Ui.lp(-1, -2));
        LinearLayout dieRow = Ui.hbox(this);
        die1Btn = Ui.button(this, "", Ui.PANEL_LIGHT);
        die1Btn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                act("die", 1);
            }
        });
        die2Btn = Ui.button(this, "", Ui.PANEL_LIGHT);
        die2Btn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                act("die", 2);
            }
        });
        dieRow.addView(die1Btn, Ui.margins(new LinearLayout.LayoutParams(0, -2, 1), 0, 0, Ui.dp(this, 3), 0));
        dieRow.addView(die2Btn, Ui.margins(new LinearLayout.LayoutParams(0, -2, 1), Ui.dp(this, 3), 0, 0, 0));
        side.addView(dieRow, Ui.margins(Ui.lp(-1, -2), 0, Ui.dp(this, 6), 0, 0));
        skipBtn = Ui.button(this, "Zweiten Würfel verfallen lassen", Ui.PANEL_LIGHT);
        skipBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                act("skip", -1);
            }
        });
        side.addView(skipBtn, Ui.margins(Ui.lp(-1, -2), 0, Ui.dp(this, 6), 0, 0));
        swapBtn = Ui.button(this, "Pasch: Suchkarte tauschen", Color.parseColor("#7B5CC8"));
        swapBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                act("swap", -1);
            }
        });
        side.addView(swapBtn, Ui.margins(Ui.lp(-1, -2), 0, Ui.dp(this, 6), 0, 0));
        jumpBtn = Ui.button(this, "Pasch: zu einem Bäumchen springen", Color.parseColor("#7B5CC8"));
        jumpBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                act("jump", -1);
            }
        });
        side.addView(jumpBtn, Ui.margins(Ui.lp(-1, -2), 0, Ui.dp(this, 6), 0, 0));
        paschBtn = Ui.button(this, "Pasch: beliebigen Baum ansehen", Color.parseColor("#7B5CC8"));
        paschBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                act("pasch", -1);
            }
        });
        side.addView(paschBtn, Ui.margins(Ui.lp(-1, -2), 0, Ui.dp(this, 6), 0, 0));
        cancelBtn = Ui.button(this, "Doch lieber ziehen", Ui.PANEL_LIGHT);
        cancelBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                act("cancel", -1);
            }
        });
        side.addView(cancelBtn, Ui.margins(Ui.lp(-1, -2), 0, Ui.dp(this, 6), 0, 0));
        okBtn = Ui.button(this, "Weiter", Ui.GREEN);
        okBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                act("done", -1);
            }
        });
        side.addView(okBtn, Ui.margins(Ui.lp(-1, -2), 0, Ui.dp(this, 6), 0, 0));

        messageView = Ui.text(this, "", 16, Ui.TEXT, false);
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
        row.addView(sv, new LinearLayout.LayoutParams(Ui.dp(this, 330), -1));
        root.addView(row, new FrameLayout.LayoutParams(-1, -1));

        overlay = new FrameLayout(this);
        overlay.setBackgroundColor(Color.argb(235, 10, 20, 14));
        overlay.setClickable(true);
        overlay.setVisibility(View.GONE);
        root.addView(overlay, new FrameLayout.LayoutParams(-1, -1));
        update();
    }

    /** Nur für automatische Tests: macht einen sinnvollen Zug. */
    private void testMove() {
        Board b = game.board;
        if (game.phase == Game.MOVE) {
            Set<Integer> t = game.targets();
            int pick = -1;
            for (int f : t) if (b.type.get(f) == Board.TREE) pick = f;
            if (t.contains(b.castle)) pick = b.castle;
            if (pick < 0 && !t.isEmpty()) pick = t.iterator().next();
            if (pick >= 0) onField(pick);
        } else if (game.phase == Game.PEEK_ANY || game.phase == Game.JUMP) {
            onTree(0);
        } else if (game.phase == Game.GUESS) {
            int pick = 0;
            for (int k = 0; k < b.trees(); k++) if (game.treeSymbol[k] == game.wanted()) pick = k;
            onTree(pick);
        }
    }

    @Override
    public void onField(int field) {
        if (myTurn()) act("move", field);
    }

    @Override
    public void onTree(int tree) {
        if (myTurn()) act("tree", tree);
    }

    private boolean myTurn() {
        return game != null && !game.isComputer(game.current)
                && (session == null || session.isMine(game.current));
    }

    /** Führt eine Spielaktion aus – direkt oder über den WLAN-Gastgeber. */
    private void act(String a, int v) {
        if (session != null) {
            session.act(a, v);
            return;
        }
        switch (a) {
            case "roll":
                game.roll();
                break;
            case "move":
                game.moveTo(v);
                break;
            case "pasch":
                game.usePasch();
                break;
            case "cancel":
                game.cancelPasch();
                break;
            case "swap":
                game.swapCard();
                break;
            case "jump":
                game.useJump();
                break;
            case "die":
                game.selectDie(v);
                break;
            case "skip":
                game.skipRest();
                break;
            case "tree":
                game.chooseTree(v);
                break;
            case "done":
                game.done();
                break;
        }
        update();
    }

    private void update() {
        if (game == null) return;
        int cur = game.current;
        int col = Ui.PLAYER[cur];
        boolean mine = myTurn();
        if (game.phase != Game.PEEK) peekOpen = false;
        if (game.phase != Game.OVER) overDismissed = false;
        turnLabel.setText(game.phase == Game.OVER ? "Spielende"
                : session != null && mine ? "Du bist dran, " + game.names[cur] + "!" : game.names[cur] + " ist dran");
        turnLabel.setBackground(Ui.round(game.phase == Game.OVER ? Ui.GOLD : col, Ui.dp(this, 10)));
        turnLabel.setTextColor(Ui.isLight(game.phase == Game.OVER ? Ui.GOLD : col) ? Color.BLACK : Color.WHITE);

        int w = game.wanted();
        wantedSymbol.setText(w >= 0 ? Game.SYMBOL[w] : "🏆");
        wantedName.setText(w >= 0 ? Game.SYMBOL_NAME[w] : "Alle gefunden");
        deckInfo.setText(game.deck.size() + " von " + game.board.trees() + " Karten noch zu finden");

        dice.set(game.phase == Game.ROLL ? 0 : game.d1, game.phase == Game.ROLL ? 0 : game.d2);
        if (game.phase == Game.ROLL && game.d1 > 0) dice.set(game.d1, game.d2);
        if (game.split && game.phase != Game.ROLL) dice.setUsed(game.used1, game.used2);

        rollBtn.setVisibility(mine && game.phase == Game.ROLL ? View.VISIBLE : View.GONE);
        boolean canP = mine && game.canPasch();
        paschBtn.setVisibility(canP && game.paschMode == Game.PASCH_PEEK ? View.VISIBLE : View.GONE);
        swapBtn.setVisibility(canP && game.paschMode == Game.PASCH_SWAP_JUMP && game.deck.size() > 1 ? View.VISIBLE : View.GONE);
        jumpBtn.setVisibility(canP && game.paschMode == Game.PASCH_SWAP_JUMP ? View.VISIBLE : View.GONE);
        boolean splitMove = mine && game.split && game.phase == Game.MOVE;
        boolean bothFree = splitMove && !game.used1 && !game.used2;
        ((View) die1Btn.getParent()).setVisibility(bothFree ? View.VISIBLE : View.GONE);
        if (bothFree) {
            die1Btn.setText("Erst mit " + game.d1);
            die2Btn.setText("Erst mit " + game.d2);
            die1Btn.setBackground(Ui.round(game.sel == 1 ? Ui.GOLD : Ui.PANEL_LIGHT, Ui.dp(this, 10)));
            die2Btn.setBackground(Ui.round(game.sel == 2 ? Ui.GOLD : Ui.PANEL_LIGHT, Ui.dp(this, 10)));
            die1Btn.setTextColor(game.sel == 1 ? Color.BLACK : Ui.TEXT);
            die2Btn.setTextColor(game.sel == 2 ? Color.BLACK : Ui.TEXT);
        }
        skipBtn.setVisibility(splitMove && (game.used1 || game.used2) ? View.VISIBLE : View.GONE);
        cancelBtn.setVisibility(mine && (game.phase == Game.PEEK_ANY || game.phase == Game.JUMP) ? View.VISIBLE : View.GONE);
        okBtn.setVisibility(mine && game.phase == Game.REVEAL ? View.VISIBLE : View.GONE);
        endBtn.setText(session != null ? (session.isHost && game.phase == Game.OVER ? "Neue Runde" : "Spiel verlassen") : game.phase == Game.OVER ? "Neues Spiel" : "Menü");
        String msg = game.message;
        if (game.isComputer(cur) && game.phase != Game.OVER) {
            msg = msg + "\n\uD83E\uDD16 " + game.names[cur] + " (Computer) überlegt …";
            if (game.phase == Game.PEEK) msg = game.names[cur] + " schaut heimlich unter einen Baum …";
        } else if (session != null && !mine && game.phase == Game.PEEK) {
            msg = game.names[cur] + " schaut gerade heimlich unter einen Baum …";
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
        playersBox.addView(Ui.text(this, "Gefundene Karten", 15, Ui.MUTED, true));
        for (int p = 0; p < game.players(); p++) {
            LinearLayout r = Ui.hbox(this);
            View chip = new View(this);
            chip.setBackground(Ui.roundStroke(Ui.PLAYER[p], Ui.dp(this, 10), Ui.dp(this, 2), Color.BLACK));
            r.addView(chip, Ui.margins(Ui.lp(Ui.dp(this, 20), Ui.dp(this, 20)), 0, 0, Ui.dp(this, 8), 0));
            StringBuilder s = new StringBuilder();
            for (int c : game.won.get(p)) s.append(Game.SYMBOL[c]);
            String label = (game.isComputer(p) ? "\uD83E\uDD16 " : "") + game.names[p]
                    + (session != null && session.isMine(p) ? (session.mineCount() > 1 ? " (hier)" : " (du)") : "")
                    + (session != null && !session.isConnected(p) ? " – getrennt" : "")
                    + " (" + game.won.get(p).size() + ")";
            TextView name = Ui.text(this, label, 16,
                    p == cur && game.phase != Game.OVER ? Ui.GOLD : Ui.TEXT, p == cur);
            r.addView(name, Ui.margins(Ui.lp(-2, -2), 0, 0, Ui.dp(this, 8), 0));
            r.addView(Ui.text(this, s.toString(), 18, Ui.TEXT, false));
            playersBox.addView(r, Ui.margins(Ui.lp(-1, -2), 0, Ui.dp(this, 5), 0, 0));
        }

        // Im WLAN-Spiel kommt mit jeder Nachricht ein neuer Spielstand: Brett immer auf den aktuellen setzen
        board.setGame(game, this);
        board.setShowAll(game.phase == Game.OVER);
        board.invalidate();

        main.removeCallbacks(computerTurn);
        if (session == null && game.isComputer(cur) && game.phase != Game.OVER) {
            main.postDelayed(computerTurn, game.phase == Game.REVEAL ? 2600 : game.phase == Game.ROLL ? 900 : 1300);
        }
        if (game.phase == Game.PEEK && game.isComputer(cur)) overlay.setVisibility(View.GONE);
        else if (game.phase == Game.PEEK && session == null) showPeek();
        else if (game.phase == Game.PEEK && mine) {
            // Sitzen mehrere an diesem Tablet, müssen die anderen erst wegsehen
            if (session.mineCount() == 1) peekOpen = true;
            showPeek();
        }
        else if (game.phase == Game.OVER && !overDismissed) showOver();
        else overlay.setVisibility(View.GONE);
    }

    private LinearLayout overlayPanel() {
        overlay.removeAllViews();
        overlay.setVisibility(View.VISIBLE);
        LinearLayout box = Ui.panel(this);
        box.setGravity(Gravity.CENTER_HORIZONTAL);
        int pad = Ui.dp(this, 28);
        box.setPadding(pad, pad, pad, pad);
        overlay.addView(box, new FrameLayout.LayoutParams(Ui.dp(this, 520), ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));
        return box;
    }

    private TextView centered(String s, float sp, int color, boolean bold) {
        TextView t = Ui.text(this, s, sp, color, bold);
        t.setGravity(Gravity.CENTER);
        return t;
    }

    private void showPeek() {
        LinearLayout box = overlayPanel();
        String who = game.names[game.current];
        if (!peekOpen) {
            box.addView(centered("🤫", 64, Ui.TEXT, false));
            box.addView(centered("Nur " + who + " schaut!", 28, Ui.GOLD, true));
            box.addView(centered("Alle anderen bitte wegsehen.", 20, Ui.TEXT, false));
            box.addView(Ui.spacer(this, 18));
            Button look = Ui.button(this, "Ansehen", Ui.GOLD);
            look.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    peekOpen = true;
                    showPeek();
                }
            });
            box.addView(look, Ui.lp(Ui.dp(this, 260), -2));
        } else {
            int sym = game.treeSymbol[game.peekTree];
            box.addView(centered("Unter diesem Baum liegt:", 20, Ui.TEXT, false));
            TextView big = centered(Game.SYMBOL[sym], 110, Color.BLACK, false);
            big.setBackground(Ui.round(Ui.PARCHMENT, Ui.dp(this, 20)));
            box.addView(big, Ui.margins(Ui.lp(Ui.dp(this, 220), -2), 0, Ui.dp(this, 10), 0, Ui.dp(this, 6)));
            box.addView(centered(Game.SYMBOL_NAME[sym], 30, Ui.GOLD, true));
            box.addView(centered("Gut merken! Der Baum ist auf dem Brett markiert.", 16, Ui.MUTED, false));
            box.addView(Ui.spacer(this, 16));
            Button hide = Ui.button(this, "Wieder verdecken", Ui.GREEN);
            hide.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    peekOpen = false;
                    act("done", -1);
                }
            });
            box.addView(hide, Ui.lp(Ui.dp(this, 260), -2));
            // Brett halb sichtbar lassen, damit man den Baum sieht
            overlay.setBackgroundColor(Color.argb(150, 10, 20, 14));
            FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) box.getLayoutParams();
            lp.gravity = Gravity.CENTER_VERTICAL | Gravity.RIGHT;
            lp.width = Ui.dp(this, 320);
            lp.rightMargin = Ui.dp(this, 6);
            markTree(game.peekTree);
            return;
        }
        overlay.setBackgroundColor(Color.argb(250, 10, 20, 14));
    }

    /** Hebt einen Baum hervor, indem ein Ring über das Brett gelegt wird. */
    private void markTree(int tree) {
        final int field = game.board.treeField[tree];
        View ring = new View(this) {
            private final android.graphics.Paint p = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);

            @Override
            protected void onDraw(android.graphics.Canvas c) {
                float[] xy = board.fieldCenter(field);
                int[] bl = new int[2], ol = new int[2];
                board.getLocationInWindow(bl);
                getLocationInWindow(ol);
                float x = xy[0] + bl[0] - ol[0], y = xy[1] + bl[1] - ol[1];
                float s = board.unit() * 1024 * 0.9f;
                p.setStyle(android.graphics.Paint.Style.STROKE);
                p.setStrokeWidth(s * 0.01f);
                p.setColor(Ui.GOLD);
                c.drawCircle(x, y, s * 0.05f, p);
                c.drawCircle(x, y, s * 0.065f, p);
            }
        };
        overlay.addView(ring, 0, new FrameLayout.LayoutParams(-1, -1));
    }

    private void showOver() {
        LinearLayout box = overlayPanel();
        overlay.setBackgroundColor(Color.argb(200, 10, 20, 14));
        box.addView(centered("🏆", 64, Ui.TEXT, false));
        box.addView(centered(game.winnerText(), 30, Ui.GOLD, true));
        box.addView(Ui.spacer(this, 10));
        List<Integer> order = new ArrayList<>();
        for (int p = 0; p < game.players(); p++) order.add(p);
        java.util.Collections.sort(order, new java.util.Comparator<Integer>() {
            @Override
            public int compare(Integer a, Integer b) {
                return game.won.get(b).size() - game.won.get(a).size();
            }
        });
        for (int p : order) {
            StringBuilder s = new StringBuilder(game.names[p] + ": " + game.won.get(p).size() + " Karten  ");
            for (int c : game.won.get(p)) s.append(Game.SYMBOL[c]);
            box.addView(centered(s.toString(), 19, Ui.TEXT, false));
        }
        box.addView(Ui.spacer(this, 16));
        Button look = Ui.button(this, "Alle Bäume ansehen", Ui.GREEN);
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

    private void hostGame(List<String> names, int cpu, int level, int goal, boolean knock, int pasch, boolean split,
                          long seed) {
        try {
            session = Session.host(names, cpu, level, goal, knock, pasch, split, seed, device, poster, Connection.PORT);
        } catch (IOException e) {
            Toast.makeText(this, "WLAN-Spiel konnte nicht geöffnet werden: " + e.getMessage(), Toast.LENGTH_LONG).show();
            return;
        }
        session.setListener(this);
        game = null;
        nsd.register("Wunderwald – " + names.get(0), session.port());
        showLobby();
    }

    @Override
    public void onChanged() {
        if (session == null) return;
        Game v = session.view();
        if (v != null) {
            game = v;
            if ("game".equals(screen)) update();
            else if ("lobby".equals(screen)) showGame();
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
        List<Integer> tablets = session.lobbyTablets();
        panel.addView(Ui.text(this, "Dabei sind (" + names.size() + " von höchstens 6):", 18, Ui.TEXT, true));
        for (int i = 0; i < names.size(); i++) {
            LinearLayout r = Ui.hbox(this);
            View chip = new View(this);
            chip.setBackground(Ui.roundStroke(Ui.PLAYER[i], Ui.dp(this, 12), Ui.dp(this, 2), Color.BLACK));
            r.addView(chip, Ui.margins(Ui.lp(Ui.dp(this, 24), Ui.dp(this, 24)), 0, 0, Ui.dp(this, 10), 0));
            int tab = i < tablets.size() ? tablets.get(i) : -1;
            r.addView(Ui.text(this, names.get(i) + (tab == 0 ? "  · Gastgeber-Tablet" : tab > 0 ? "  · Tablet " + (tab + 1)
                    : tab == -2 ? "  · \uD83E\uDD16 Computer" : ""), 18, Ui.TEXT, false));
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
        final List<EditText> nameEdits = new ArrayList<>();
        final LinearLayout namesBox = Ui.vbox(this);
        box.addView(namesBox, Ui.margins(Ui.lp(Ui.dp(this, 560), -2), 0, 0, 0, Ui.dp(this, 16)));
        final Runnable[] rebuild = new Runnable[1];
        rebuild[0] = new Runnable() {
            @Override
            public void run() {
                List<String> keep = new ArrayList<>();
                for (EditText e : nameEdits) keep.add(e.getText().toString());
                nameEdits.clear();
                namesBox.removeAllViews();
                namesBox.addView(Ui.text(MainActivity.this, "Wie viele spielen an DIESEM Tablet?", 18, Ui.TEXT, true));
                LinearLayout row = Ui.hbox(MainActivity.this);
                for (int n = 1; n <= 5; n++) {
                    final int nn = n;
                    Button b = Ui.smallButton(MainActivity.this, String.valueOf(n), n == joinPlayers ? Ui.GOLD : Ui.PANEL_LIGHT);
                    b.setOnClickListener(new View.OnClickListener() {
                        @Override
                        public void onClick(View v) {
                            joinPlayers = nn;
                            rebuild[0].run();
                        }
                    });
                    row.addView(b, Ui.margins(Ui.lp(Ui.dp(MainActivity.this, 56), -2), 0, Ui.dp(MainActivity.this, 6), Ui.dp(MainActivity.this, 8), 0));
                }
                namesBox.addView(row);
                namesBox.addView(Ui.text(MainActivity.this, joinPlayers == 1 ? "Dein Name" : "Namen", 18, Ui.TEXT, true),
                        Ui.margins(Ui.lp(-1, -2), 0, Ui.dp(MainActivity.this, 10), 0, 0));
                for (int i = 0; i < joinPlayers; i++) {
                    String def = i < keep.size() ? keep.get(i) : prefs.getString("netname" + i, "");
                    EditText e = Ui.edit(MainActivity.this, def, "Name " + (i + 1));
                    nameEdits.add(e);
                    namesBox.addView(e, Ui.margins(Ui.lp(-1, -2), 0, Ui.dp(MainActivity.this, 6), 0, 0));
                }
            }
        };
        rebuild[0].run();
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
        List<String> names = new ArrayList<>();
        SharedPreferences.Editor ed = prefs.edit();
        for (int i = 0; i < edits.size(); i++) {
            String n = edits.get(i).getText().toString().trim();
            ed.putString("netname" + i, n);
            names.add(n.isEmpty() ? "Spieler" : n);
        }
        ed.apply();
        nsd.stopDiscovery();
        session = Session.join(address, names, device, poster);
        session.setListener(this);
        game = null;
        showLobby();
    }
}
