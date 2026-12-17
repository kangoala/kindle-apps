package de.bb6.grips;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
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
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import de.bb6.grips.game.Board;
import de.bb6.grips.game.BotBrain;
import de.bb6.grips.game.Game;
import de.bb6.grips.game.Questions;
import de.bb6.grips.net.Connection;
import de.bb6.grips.net.NsdHelper;
import de.bb6.grips.net.Session;
import de.bb6.grips.ui.BoardView;
import de.bb6.grips.ui.DieView;
import de.bb6.grips.ui.Ui;

public class MainActivity extends Activity implements BoardView.Listener, Session.Listener {

    /** Die laufende Partie überlebt das Drehen des Bildschirms. */
    private static Game game;
    /** Laufendes WLAN-Spiel (null = Spiel an einem Tablet). */
    private static Session session;
    private static Questions bank;
    /** Schon gestellte Fragen (damit nicht so schnell Wiederholungen kommen). */
    private static Set<String> seen;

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
    private DieView die;
    private TextView turnLabel, messageView, netStatus;
    private Button rollBtn, reconnectBtn, endBtn;
    private LinearLayout playersBox;
    private FrameLayout overlay;
    private boolean overDismissed;
    private String overlayKey = "";

    // Vorauswahl
    private boolean setupNetwork;
    private int setupPlayers = 3;
    private int setupGoal = 6;
    private final int[] setupBots = new int[6];
    private final Runnable botRunner = new Runnable() {
        @Override
        public void run() {
            botStep();
        }
    };
    private String botKey = "";
    private final java.util.Random botRnd = new java.util.Random();

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        prefs = getSharedPreferences("grips", MODE_PRIVATE);
        device = prefs.getString("device", null);
        if (device == null) {
            device = UUID.randomUUID().toString();
            prefs.edit().putString("device", device).apply();
        }
        if (bank == null) {
            try {
                bank = Questions.load(getAssets().open("fragen.txt"));
            } catch (IOException e) {
                bank = new Questions();
            }
        }
        if (seen == null) seen = new HashSet<>(prefs.getStringSet("seen", new HashSet<String>()));
        setupGoal = prefs.getInt("goal", 6);
        for (int i = 0; i < 6; i++) setupBots[i] = prefs.getInt("bot" + i, 0);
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
            hostGame(java.util.Arrays.asList("Anna", "Robo Blau"), java.util.Arrays.asList(0, 2), 3, true, true, true, 7);
            return;
        }
        if ("bots".equals(mode)) {
            game = new Game(new String[]{"Anna", "Robo Blau", "Robo Gelb"}, new int[]{0, 2, 3}, 3, true, true, true, 11, bank, new HashSet<String>());
            showGame();
            return;
        }
        game = new Game(new String[]{"Anna", "Ben", "Clara"}, 6, true, !"open".equals(mode), true, 7, bank, new HashSet<String>());
        if ("final".equals(mode)) {
            game.stones[0] = 63;
            game.stones[1] = 1 + 4 + 16;
            game.stones[2] = 2 + 8;
            game.pos[0] = Board.RING + 3;
            game.pos[1] = 5;
            game.pos[2] = 20;
            game.phase = Game.MOVE;
            game.die = 1;
        } else if ("stone".equals(mode) || "open".equals(mode)) {
            game.stones[0] = 1 + 2;
            game.pos[1] = 9;
            game.pos[2] = 30;
            game.phase = Game.MOVE;
            game.die = 5;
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
        if (demo) return;
        prefs.edit().putStringSet("seen", new HashSet<>(seen)).apply();
        if (game == null || session != null) return;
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
            Game g = Game.fromJson(new JSONObject(s));
            g.attach(bank, seen);
            return g;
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
            case "rules":
                if (game != null) showGame();
                else showStart();
                break;
            default:
                showStart();
        }
    }

    // ------------------------------------------------------------------ Start

    private Button menuButton(LinearLayout box, String text, int color, View.OnClickListener l) {
        Button b = Ui.button(this, text, color);
        b.setOnClickListener(l);
        box.addView(b, Ui.margins(Ui.lp(Ui.dp(this, 340), -2), 0, 0, 0, Ui.dp(this, 12)));
        return b;
    }

    private void showStart() {
        screen = "start";
        root.removeAllViews();
        LinearLayout box = Ui.vbox(this);
        box.setGravity(Gravity.CENTER_HORIZONTAL);
        int pad = Ui.dp(this, 24);
        box.setPadding(pad, pad, pad, pad);

        TextView icon = Ui.text(this, "🌍 🏛 🔬 🎨 ⚽ 📰", 34, Ui.TEXT, false);
        icon.setGravity(Gravity.CENTER);
        box.addView(icon);
        TextView title = Ui.text(this, "Grips & Glück", 46, Ui.GOLD, true);
        title.setGravity(Gravity.CENTER);
        box.addView(title);
        TextView sub = Ui.text(this, "Das Wissens-Würfelspiel mit " + bank.total()
                + " aktuellen Fragen (Stand Dezember 2026)", 18, Ui.MUTED, false);
        sub.setGravity(Gravity.CENTER);
        box.addView(sub);
        box.addView(Ui.spacer(this, 22));

        final Game saved = game != null ? game : loadSaved();
        if (saved != null && saved.phase != Game.OVER) {
            menuButton(box, "Weiterspielen", Ui.GREEN, new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    game = saved;
                    overDismissed = false;
                    showGame();
                }
            });
        }
        menuButton(box, "Neues Spiel", Ui.GOLD, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showSetup();
            }
        });
        menuButton(box, "Spielregeln", Ui.PANEL_LIGHT, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showRules();
            }
        });
        menuButton(box, "WLAN-Spiel beitreten", Ui.BLUE, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showJoin();
            }
        });

        ScrollView sv = new ScrollView(this);
        sv.setFillViewport(true);
        FrameLayout center = new FrameLayout(this);
        center.addView(box, new FrameLayout.LayoutParams(Ui.dp(this, 600), -2, Gravity.CENTER));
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
                    left.addView(Ui.text(MainActivity.this, "Die anderen tippen auf ihrem Tablet auf „WLAN-Spiel beitreten“. Alle Tablets müssen im selben WLAN sein. An jedem Tablet können auch mehrere Spieler sitzen (zusammen höchstens 6).", 14, Ui.MUTED, false),
                            Ui.margins(Ui.lp(-1, -2), 0, 0, 0, Ui.dp(MainActivity.this, 8)));
                }
                left.addView(Ui.text(MainActivity.this, setupNetwork ? "Wie viele spielen an DIESEM Tablet?" : "Wie viele spielen mit?", 18, Ui.TEXT, true));
                LinearLayout row = Ui.hbox(MainActivity.this);
                for (int n = 1; n <= 6; n++) {
                    final int nn = n;
                    Button b = Ui.smallButton(MainActivity.this, String.valueOf(n), n == setupPlayers ? Ui.GOLD : Ui.PANEL_LIGHT);
                    b.setOnClickListener(new View.OnClickListener() {
                        @Override
                        public void onClick(View v) {
                            setupPlayers = nn;
                            rebuild[0].run();
                        }
                    });
                    row.addView(b, Ui.margins(Ui.lp(Ui.dp(MainActivity.this, 50), -2), 0, Ui.dp(MainActivity.this, 6), Ui.dp(MainActivity.this, 6), 0));
                }
                left.addView(row);
                left.addView(Ui.spacer(MainActivity.this, 10));
                left.addView(Ui.text(MainActivity.this, "Namen", 18, Ui.TEXT, true));
                for (int i = 0; i < setupPlayers; i++) {
                    LinearLayout r = Ui.hbox(MainActivity.this);
                    View chip = new View(MainActivity.this);
                    chip.setBackground(Ui.roundStroke(Ui.PLAYER[i], Ui.dp(MainActivity.this, 14), Ui.dp(MainActivity.this, 2), Color.BLACK));
                    r.addView(chip, Ui.margins(Ui.lp(Ui.dp(MainActivity.this, 28), Ui.dp(MainActivity.this, 28)), 0, 0, Ui.dp(MainActivity.this, 10), 0));
                    String def = i < keep.size() ? keep.get(i) : prefs.getString("name" + i, Ui.PLAYER_COLOR_NAME[i]);
                    EditText e = Ui.edit(MainActivity.this, def, "Name " + (i + 1));
                    nameEdits.add(e);
                    r.addView(e, new LinearLayout.LayoutParams(0, -2, 1));
                    final int idx = i;
                    final EditText ed = e;
                    Button kind = Ui.smallButton(MainActivity.this, botLabel(setupBots[i]),
                            setupBots[i] == 0 ? Ui.PANEL_LIGHT : Ui.BLUE);
                    kind.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
                    kind.setOnClickListener(new View.OnClickListener() {
                        @Override
                        public void onClick(View v) {
                            int old = setupBots[idx];
                            setupBots[idx] = (old + 1) % 4;
                            String n = ed.getText().toString().trim();
                            if (setupBots[idx] > 0 && (n.isEmpty() || n.equals(Ui.PLAYER_COLOR_NAME[idx]))) {
                                ed.setText(BOT_NAMES[idx]);
                            } else if (setupBots[idx] == 0 && n.equals(BOT_NAMES[idx])) {
                                ed.setText(Ui.PLAYER_COLOR_NAME[idx]);
                            }
                            rebuild[0].run();
                        }
                    });
                    r.addView(kind, Ui.margins(Ui.lp(Ui.dp(MainActivity.this, 128), -2), Ui.dp(MainActivity.this, 8), 0, 0, 0));
                    left.addView(r, Ui.margins(Ui.lp(-1, -2), 0, Ui.dp(MainActivity.this, 8), 0, 0));
                }
            }
        };

        right.addView(Ui.text(this, "So viele Wissenssteine braucht man:", 18, Ui.TEXT, true));
        final LinearLayout goalRow = Ui.hbox(this);
        right.addView(goalRow);
        final Runnable[] goalBuild = new Runnable[1];
        goalBuild[0] = new Runnable() {
            @Override
            public void run() {
                goalRow.removeAllViews();
                for (int g = 3; g <= 6; g++) {
                    final int gg = g;
                    Button b = Ui.smallButton(MainActivity.this, g == 6 ? "alle 6" : String.valueOf(g), g == setupGoal ? Ui.GOLD : Ui.PANEL_LIGHT);
                    b.setOnClickListener(new View.OnClickListener() {
                        @Override
                        public void onClick(View v) {
                            setupGoal = gg;
                            goalBuild[0].run();
                        }
                    });
                    goalRow.addView(b, Ui.margins(Ui.lp(-2, -2), 0, Ui.dp(MainActivity.this, 6), Ui.dp(MainActivity.this, 8), 0));
                }
            }
        };
        goalBuild[0].run();
        right.addView(Ui.text(this, "Weniger Steine = kürzeres Spiel (3 Steine: etwa eine halbe Stunde).", 14, Ui.MUTED, false),
                Ui.margins(Ui.lp(-1, -2), 0, Ui.dp(this, 6), 0, Ui.dp(this, 10)));

        final CheckBox fin = check("Finalfrage: Wer genug Steine hat, muss zum Schluss in der Mitte noch eine Frage lösen (die Mitspieler wählen das Thema)",
                prefs.getBoolean("finale", true));
        right.addView(fin);
        final CheckBox choice = check("4 Antworten zur Auswahl (aus = offen antworten und selbst bewerten, wie beim Brettspiel)",
                prefs.getBoolean("choice", true));
        right.addView(choice, Ui.margins(Ui.lp(-1, -2), 0, Ui.dp(this, 8), 0, 0));
        final CheckBox again = check("Richtige Antwort = gleich noch einmal würfeln",
                prefs.getBoolean("again", true));
        right.addView(again, Ui.margins(Ui.lp(-1, -2), 0, Ui.dp(this, 8), 0, 0));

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
                prefs.edit().putInt("goal", setupGoal).putBoolean("finale", fin.isChecked())
                        .putBoolean("choice", choice.isChecked()).putBoolean("again", again.isChecked()).apply();
                String[] names = new String[setupPlayers];
                SharedPreferences.Editor ed = prefs.edit();
                for (int i = 0; i < setupPlayers; i++) {
                    String n = nameEdits.get(i).getText().toString().trim();
                    if (n.isEmpty()) n = Ui.PLAYER_COLOR_NAME[i];
                    names[i] = n;
                    ed.putString("name" + i, n);
                    ed.putInt("bot" + i, setupBots[i]);
                }
                ed.apply();
                int[] bots = java.util.Arrays.copyOf(setupBots, setupPlayers);
                List<Integer> botList = new ArrayList<>();
                for (int b : bots) botList.add(b);
                if (setupNetwork) {
                    hostGame(java.util.Arrays.asList(names), botList, setupGoal, fin.isChecked(), choice.isChecked(), again.isChecked(), System.nanoTime());
                    return;
                }
                game = new Game(names, bots, setupGoal, fin.isChecked(), choice.isChecked(), again.isChecked(), System.nanoTime(), bank, seen);
                overDismissed = false;
                showGame();
            }
        });
        buttons.addView(go, Ui.lp(Ui.dp(this, 280), -2));
        box.addView(buttons);

        ScrollView sv = new ScrollView(this);
        sv.addView(box);
        root.addView(sv);
    }

    private static final String[] BOT_NAMES = {"Robo Rot", "Robo Blau", "Robo Gelb", "Robo Weiß", "Robo Lila", "Robo Orange"};

    private static String botLabel(int level) {
        return level == 0 ? "👤 Mensch" : level == 1 ? "🤖 leicht" : level == 2 ? "🤖 mittel" : "🤖 schwer";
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
        StringBuilder cats = new StringBuilder();
        for (int c = 0; c < Questions.CATS; c++) {
            cats.append(Game.CAT_ICON[c]).append(" ").append(Game.CAT_NAME[c])
                    .append(" (").append(bank.byCat[c].size()).append(" Fragen)\n");
        }
        String[][] parts = {
                {"Ziel", "Sammle Wissenssteine aus den sechs Themenbereichen. Wer genug Steine hat (einstellbar: 3 bis 6), zieht in die Mitte und löst dort die Finalfrage. Wer das zuerst schafft, gewinnt."},
                {"Themenbereiche", cats.toString().trim()},
                {"Würfeln und Ziehen", "Alle starten in der Mitte. Wer dran ist, würfelt und zieht genau so viele Felder weit – vorwärts, rückwärts, über die Speichen oder durch die Mitte. In einem Zug darf man kein Feld zweimal betreten. Die erreichbaren Felder leuchten golden; einfach antippen."},
                {"Fragen", "Die Farbe des Feldes bestimmt den Themenbereich der Frage. Richtig beantwortet: gleich noch einmal würfeln (abschaltbar). Falsch: Der Nächste ist dran."},
                {"Wissensfelder", "Die sechs großen Felder an den Ecken sind die Wissensfelder. Wer dort eine Frage richtig beantwortet, bekommt den Wissensstein in dieser Farbe (jeden Stein nur einmal)."},
                {"Glücksfelder 🎲", "Auf den weißen Würfelfeldern gibt es keine Frage – man darf sofort noch einmal würfeln."},
                {"Die Mitte 🎓", "Wer in der Mitte landet und noch nicht genug Steine hat, darf sich den Themenbereich selbst aussuchen. Wer genug Steine hat und genau in der Mitte ankommt, bekommt die Finalfrage – das Thema suchen die Mitspieler aus. Falsch beantwortet: Beim nächsten Mal erneut versuchen."},
                {"Antworten", "Normalerweise gibt es vier Antworten zur Auswahl. Wer es schwerer mag, schaltet das in der Vorauswahl aus: Dann sagt man die Antwort laut, deckt die Lösung auf und bewertet ehrlich selbst."},
                {"Computer-Mitspieler 🤖", "In der Vorauswahl kann man jeden Platz mit dem Knopf neben dem Namen von „Mensch“ auf „Computer leicht“, „mittel“ oder „schwer“ umstellen. Der Computer würfelt, zieht und antwortet selbst – leicht trifft etwa jede zweite Frage, mittel sieben von zehn, schwer fast alle. So kann man auch allein gegen den Computer spielen. Im WLAN-Spiel sitzen die Computer-Spieler am Gastgeber-Tablet."},
                {"WLAN-Spiel", "Ein Tablet öffnet das Spiel im WLAN, die anderen treten bei. An jedem Tablet können ein oder mehrere Spieler sitzen – zusammen höchstens 6. Beispiel: zwei spielen am Gastgeber-Tablet, zwei an einem zweiten Tablet und einer an einem dritten. Alle sehen das Brett und die Frage; wer gerade antwortet, sieht die Lösung erst danach."},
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
        overlayKey = "";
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

        LinearLayout dieRow = Ui.hbox(this);
        die = new DieView(this);
        dieRow.addView(die, Ui.margins(Ui.lp(Ui.dp(this, 64), Ui.dp(this, 64)), 0, 0, Ui.dp(this, 10), 0));
        rollBtn = Ui.button(this, "Würfeln", Ui.GOLD);
        rollBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                act("roll", -1);
            }
        });
        dieRow.addView(rollBtn, new LinearLayout.LayoutParams(0, -2, 1));
        side.addView(dieRow, Ui.margins(Ui.lp(-1, -2), 0, Ui.dp(this, 10), 0, 0));

        messageView = Ui.text(this, "", 16, Ui.TEXT, false);
        side.addView(messageView, Ui.margins(Ui.lp(-1, -2), 0, Ui.dp(this, 8), 0, Ui.dp(this, 8)));

        netStatus = Ui.text(this, "", 15, Ui.GOLD, false);
        side.addView(netStatus, Ui.margins(Ui.lp(-1, -2), 0, 0, 0, Ui.dp(this, 6)));
        reconnectBtn = Ui.button(this, "Neu verbinden", Ui.BLUE);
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
            side.addView(test, Ui.margins(Ui.lp(-1, -2), 0, Ui.dp(this, 6), 0, 0));
        }

        ScrollView sv = new ScrollView(this);
        sv.addView(side);
        sv.setBackgroundColor(Ui.PANEL);
        row.addView(sv, new LinearLayout.LayoutParams(Ui.dp(this, 320), -1));
        root.addView(row, new FrameLayout.LayoutParams(-1, -1));

        overlay = new FrameLayout(this);
        overlay.setBackgroundColor(Color.argb(170, 8, 14, 30));
        overlay.setClickable(true);
        overlay.setVisibility(View.GONE);
        root.addView(overlay, new FrameLayout.LayoutParams(-1, -1));
        update();
    }

    /** Nur für automatische Tests: macht einen sinnvollen Zug. */
    private void testMove() {
        if (game.phase == Game.MOVE) {
            int pick = -1;
            for (int f : game.targets()) {
                if (pick < 0 || Board.type[f] == Board.STONE || Board.type[f] == Board.CENTER) pick = f;
            }
            if (pick >= 0) onField(pick);
        } else if (game.phase == Game.CHOOSE_CAT) {
            act("cat", 2);
        } else if (game.phase == Game.QUESTION) {
            if (game.choice) act("answer", Math.max(0, game.qRight));
            else if (!game.qRevealed) act("reveal", -1);
            else act("judge", 1);
        } else if (game.phase == Game.RESULT) {
            act("done", -1);
        }
    }

    @Override
    public void onField(int field) {
        if (myTurn() && game.phase == Game.MOVE) act("move", field);
    }

    private boolean isMine(int p) {
        return session != null && session.owns(p);
    }

    private boolean myTurn() {
        return game != null && !game.isBot(game.current) && (session == null || session.owns(game.current));
    }

    private boolean iChoose() {
        if (game == null) return false;
        int who = game.chooser >= 0 ? game.chooser : game.current;
        if (game.isBot(who)) return false;
        if (session == null) return true;
        return session.owns(who);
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
            case "cat":
                game.chooseCat(v);
                break;
            case "answer":
                game.answer(v);
                break;
            case "reveal":
                game.reveal();
                break;
            case "judge":
                game.judge(v == 1);
                break;
            case "done":
                game.done();
                break;
        }
        update();
    }

    /** Computer-Mitspieler am Tablet (im WLAN-Spiel erledigt das der Gastgeber). */
    private void scheduleBot() {
        if (session != null || game == null || BotBrain.actor(game) < 0 || !"game".equals(screen)) return;
        String key = game.turns + "/" + game.phase + "/" + game.current + "/" + game.chooser + "/" + game.die
                + "/" + game.pos[game.current] + "/" + game.qRevealed + "/" + game.qText;
        if (key.equals(botKey)) return;
        botKey = key;
        main.removeCallbacks(botRunner);
        main.postDelayed(botRunner, BotBrain.delay(game));
    }

    private void botStep() {
        botKey = "";
        if (session != null || game == null || !"game".equals(screen)) return;
        Object[] step = BotBrain.next(game, botRnd);
        if (step != null) act((String) step[0], (Integer) step[1]);
    }

    @Override
    protected void onResume() {
        super.onResume();
        botKey = "";
        if ("game".equals(screen)) scheduleBot();
    }

    private void update() {
        if (game == null) return;
        scheduleBot();
        int cur = game.current;
        int col = Ui.PLAYER[cur];
        boolean mine = myTurn();
        if (game.phase != Game.OVER) overDismissed = false;
        boolean over = game.phase == Game.OVER;
        turnLabel.setText(over ? "Spielende"
                : session != null && mine ? "Du bist dran, " + game.names[cur] + "!" : game.names[cur] + " ist dran");
        turnLabel.setBackground(Ui.round(over ? Ui.GOLD : col, Ui.dp(this, 10)));
        turnLabel.setTextColor(Ui.isLight(over ? Ui.GOLD : col) ? Color.BLACK : Color.WHITE);

        die.set(game.phase == Game.ROLL && game.turns == 0 && game.die == 0 ? 0 : game.die);
        rollBtn.setEnabled(mine && game.phase == Game.ROLL);
        rollBtn.setText(game.phase == Game.ROLL ? (mine ? "Würfeln" : "Warten …") : "Gewürfelt: " + game.die);
        board.setTargets(mine ? game.targets() : new HashSet<Integer>());

        endBtn.setText(session != null ? (session.isHost && over ? "Neue Runde" : "Spiel verlassen") : over ? "Neues Spiel" : "Menü");
        messageView.setText(game.message);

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
        playersBox.addView(Ui.text(this, "Wissenssteine (Ziel: " + game.goal + (game.finale ? " + Finalfrage)" : ")"), 15, Ui.MUTED, true));
        for (int p = 0; p < game.players(); p++) {
            LinearLayout r = Ui.hbox(this);
            View chip = new View(this);
            chip.setBackground(Ui.roundStroke(Ui.PLAYER[p], Ui.dp(this, 10), Ui.dp(this, 2), Color.BLACK));
            r.addView(chip, Ui.margins(Ui.lp(Ui.dp(this, 20), Ui.dp(this, 20)), 0, 0, Ui.dp(this, 8), 0));
            String label = (game.isBot(p) ? "🤖 " : "") + game.names[p] + (isMine(p) && !game.isBot(p) ? (session.ownCount() > 1 ? " (hier)" : " (du)") : "")
                    + (session != null && !session.isConnected(p) ? " – getrennt" : "");
            TextView name = Ui.text(this, label, 16, p == cur && !over ? Ui.GOLD : Ui.TEXT, p == cur);
            name.setSingleLine(true);
            r.addView(name, new LinearLayout.LayoutParams(0, -2, 1));
            for (int c = 0; c < Questions.CATS; c++) {
                View s = new View(this);
                boolean has = game.hasStone(p, c);
                s.setBackground(has ? Ui.roundStroke(Ui.CAT[c], Ui.dp(this, 3), Ui.dp(this, 1), Color.WHITE)
                        : Ui.roundStroke(Color.TRANSPARENT, Ui.dp(this, 3), Ui.dp(this, 1), Color.argb(110, 255, 255, 255)));
                r.addView(s, Ui.margins(Ui.lp(Ui.dp(this, 15), Ui.dp(this, 15)), Ui.dp(this, 2), 0, 0, 0));
            }
            playersBox.addView(r, Ui.margins(Ui.lp(-1, -2), 0, Ui.dp(this, 6), 0, 0));
        }
        board.invalidate();

        switch (game.phase) {
            case Game.CHOOSE_CAT:
                showChoose();
                break;
            case Game.QUESTION:
            case Game.RESULT:
                showQuestion();
                break;
            case Game.OVER:
                if (!overDismissed) showOver();
                else hideOverlay();
                break;
            default:
                hideOverlay();
        }
    }

    private void hideOverlay() {
        overlayKey = "";
        overlay.setVisibility(View.GONE);
    }

    private LinearLayout overlayPanel(int widthDp) {
        overlay.removeAllViews();
        overlay.setVisibility(View.VISIBLE);
        LinearLayout box = Ui.vbox(this);
        box.setGravity(Gravity.CENTER_HORIZONTAL);
        box.setBackground(Ui.roundStroke(Ui.CARD, Ui.dp(this, 18), Ui.dp(this, 3), Color.parseColor("#0E1830")));
        ScrollView sv = new ScrollView(this);
        sv.addView(box);
        overlay.addView(sv, new FrameLayout.LayoutParams(Ui.dp(this, widthDp), -2, Gravity.CENTER));
        return box;
    }

    private TextView centered(String s, float sp, int color, boolean bold) {
        TextView t = Ui.text(this, s, sp, color, bold);
        t.setGravity(Gravity.CENTER);
        return t;
    }

    private static final int INK = Color.parseColor("#1B2333");
    private static final int INK_MUTED = Color.parseColor("#5A6478");

    private void showChoose() {
        String key = "choose/" + game.turns + "/" + game.qFinal + "/" + game.chooser;
        if (key.equals(overlayKey)) return;
        overlayKey = key;
        LinearLayout box = overlayPanel(600);
        int pad = Ui.dp(this, 22);
        box.setPadding(pad, pad, pad, pad);
        String who = game.names[game.current];
        if (game.qFinal) {
            box.addView(centered("🎓 Finalfrage für " + who, 26, INK, true));
            String chooser = game.chooser >= 0 ? game.names[game.chooser] : "";
            box.addView(centered(session == null
                    ? "Die Mitspieler suchen gemeinsam den Themenbereich aus. " + who + " darf nicht mitreden!"
                    : iChoose() ? "Du suchst den Themenbereich für " + who + " aus." : chooser + " sucht den Themenbereich aus …",
                    17, INK_MUTED, false), Ui.margins(Ui.lp(-1, -2), 0, Ui.dp(this, 6), 0, Ui.dp(this, 14)));
        } else {
            box.addView(centered("🎓 " + who + " ist in der Mitte", 26, INK, true));
            box.addView(centered(iChoose() ? "Such dir einen Themenbereich aus:" : who + " sucht einen Themenbereich aus …",
                    17, INK_MUTED, false), Ui.margins(Ui.lp(-1, -2), 0, Ui.dp(this, 6), 0, Ui.dp(this, 14)));
        }
        boolean can = iChoose();
        for (int r = 0; r < 3; r++) {
            LinearLayout row = Ui.hbox(this);
            for (int k = 0; k < 2; k++) {
                final int c = r * 2 + k;
                Button b = Ui.button(this, Game.CAT_ICON[c] + "  " + Game.CAT_NAME[c], Ui.CAT[c]);
                b.setEnabled(can);
                b.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        act("cat", c);
                    }
                });
                row.addView(b, Ui.margins(new LinearLayout.LayoutParams(0, -2, 1), k == 0 ? 0 : Ui.dp(this, 6), 0, k == 0 ? Ui.dp(this, 6) : 0, 0));
            }
            box.addView(row, Ui.margins(Ui.lp(-1, -2), 0, 0, 0, Ui.dp(this, 10)));
        }
        addDemoButton(box);
    }

    private void addDemoButton(LinearLayout box) {
        if (!demo) return;
        Button test = Ui.smallButton(this, "Test-Antwort", Color.DKGRAY);
        test.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                testMove();
            }
        });
        box.addView(test, Ui.margins(Ui.lp(Ui.dp(this, 200), -2), 0, Ui.dp(this, 4), 0, Ui.dp(this, 8)));
    }

    private void showQuestion() {
        String key = "q/" + game.turns + "/" + game.phase + "/" + game.qText + "/" + game.qRevealed + "/" + game.qRight + "/" + game.qAnswer.length();
        if (key.equals(overlayKey)) return;
        overlayKey = key;
        boolean mine = myTurn();
        boolean result = game.phase == Game.RESULT;
        LinearLayout box = overlayPanel(660);
        int c = game.qCat;
        int ccol = c >= 0 ? Ui.CAT[c] : Ui.GOLD;

        // Kopfzeile in der Farbe des Themenbereichs
        LinearLayout head = Ui.hbox(this);
        head.setBackground(Ui.round(ccol, Ui.dp(this, 15)));
        int hp = Ui.dp(this, 12);
        head.setPadding(Ui.dp(this, 18), hp, Ui.dp(this, 18), hp);
        TextView ht = Ui.text(this, (c >= 0 ? Game.CAT_ICON[c] + "  " + Game.CAT_NAME[c] : ""), 22, Color.WHITE, true);
        head.addView(ht, new LinearLayout.LayoutParams(0, -2, 1));
        String tag = game.qFinal ? "🎓 Finalfrage" : game.qStone ? "◆ Wissensstein" : "";
        if (!tag.isEmpty()) {
            TextView tt = Ui.text(this, tag, 17, ccol, true);
            tt.setBackground(Ui.round(Color.WHITE, Ui.dp(this, 10)));
            tt.setPadding(Ui.dp(this, 10), Ui.dp(this, 4), Ui.dp(this, 10), Ui.dp(this, 4));
            head.addView(tt);
        }
        box.addView(head, Ui.lp(-1, -2));

        LinearLayout body = Ui.vbox(this);
        int bp = Ui.dp(this, 20);
        body.setPadding(bp, Ui.dp(this, 14), bp, bp);
        box.addView(body, Ui.lp(-1, -2));
        String who = game.names[game.current];
        body.addView(Ui.text(this, (session != null && mine ? "Deine Frage" : "Frage an " + who) + ":", 15, INK_MUTED, false));
        TextView q = Ui.text(this, game.qText, 23, INK, true);
        body.addView(q, Ui.margins(Ui.lp(-1, -2), 0, Ui.dp(this, 4), 0, Ui.dp(this, 14)));

        if (game.choice) {
            for (int r = 0; r < 2; r++) {
                LinearLayout row = Ui.hbox(this);
                for (int k = 0; k < 2; k++) {
                    final int i = r * 2 + k;
                    if (i >= game.qOpts.length) continue;
                    int bc = Ui.PANEL_LIGHT;
                    String label = "ABCD".charAt(i) + ")  " + game.qOpts[i];
                    if (result) {
                        if (i == game.qRight) bc = Ui.GREEN;
                        else if (i == game.qChosen) bc = Ui.RED;
                        else bc = Color.parseColor("#9AA3B5");
                        if (i == game.qRight) label = "✓ " + label;
                        else if (i == game.qChosen) label = "✗ " + label;
                    }
                    Button b = Ui.button(this, label, bc);
                    b.setGravity(Gravity.CENTER_VERTICAL | Gravity.LEFT);
                    b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
                    b.setMinHeight(Ui.dp(this, 64));
                    b.setMinimumHeight(Ui.dp(this, 64));
                    b.setEnabled(result || (mine && game.phase == Game.QUESTION));
                    b.setClickable(!result && mine);
                    b.setOnClickListener(new View.OnClickListener() {
                        @Override
                        public void onClick(View v) {
                            if (game.phase == Game.QUESTION) act("answer", i);
                        }
                    });
                    row.addView(b, Ui.margins(new LinearLayout.LayoutParams(0, -1, 1), k == 0 ? 0 : Ui.dp(this, 5), 0, k == 0 ? Ui.dp(this, 5) : 0, 0));
                }
                body.addView(row, Ui.margins(Ui.lp(-1, -2), 0, 0, 0, Ui.dp(this, 10)));
            }
            if (!result && !mine) {
                body.addView(centered(who + " wählt eine Antwort …", 16, INK_MUTED, false));
            }
        } else if (!result) {
            if (!game.qRevealed) {
                if (!game.qAnswer.isEmpty()) {
                    // Mitspieler im WLAN sehen die Lösung zum Mitraten und Kontrollieren
                    body.addView(Ui.text(this, "Lösung (nur für Mitspieler): " + game.qAnswer, 18, Ui.GREEN, true));
                    body.addView(Ui.spacer(this, 10));
                }
                if (mine) {
                    body.addView(Ui.text(this, "Sag deine Antwort laut. Dann die Lösung aufdecken.", 16, INK_MUTED, false));
                    Button rev = Ui.button(this, "Lösung zeigen", Ui.GOLD);
                    rev.setOnClickListener(new View.OnClickListener() {
                        @Override
                        public void onClick(View v) {
                            act("reveal", -1);
                        }
                    });
                    body.addView(rev, Ui.margins(Ui.lp(Ui.dp(this, 300), -2), 0, Ui.dp(this, 10), 0, 0));
                } else {
                    body.addView(centered(who + " überlegt …", 16, INK_MUTED, false));
                }
            } else {
                body.addView(Ui.text(this, "Lösung:", 15, INK_MUTED, false));
                body.addView(Ui.text(this, game.qAnswer, 24, Ui.GREEN, true));
                if (mine) {
                    body.addView(Ui.text(this, "Hattest du das richtig? Bitte ehrlich bewerten.", 16, INK_MUTED, false),
                            Ui.margins(Ui.lp(-1, -2), 0, Ui.dp(this, 10), 0, Ui.dp(this, 6)));
                    LinearLayout row = Ui.hbox(this);
                    Button yes = Ui.button(this, "✓ Richtig", Ui.GREEN);
                    yes.setOnClickListener(new View.OnClickListener() {
                        @Override
                        public void onClick(View v) {
                            act("judge", 1);
                        }
                    });
                    row.addView(yes, Ui.margins(new LinearLayout.LayoutParams(0, -2, 1), 0, 0, Ui.dp(this, 10), 0));
                    Button no = Ui.button(this, "✗ Falsch", Ui.RED);
                    no.setOnClickListener(new View.OnClickListener() {
                        @Override
                        public void onClick(View v) {
                            act("judge", 0);
                        }
                    });
                    row.addView(no, new LinearLayout.LayoutParams(0, -2, 1));
                    body.addView(row, Ui.lp(-1, -2));
                } else {
                    body.addView(centered(who + " bewertet die Antwort …", 16, INK_MUTED, false),
                            Ui.margins(Ui.lp(-1, -2), 0, Ui.dp(this, 10), 0, 0));
                }
            }
        } else {
            body.addView(Ui.text(this, "Lösung: " + game.qAnswer, 20, INK, true));
        }

        if (result) {
            boolean right = game.qResult == 1;
            TextView res = centered((right ? "🎉 " : "😕 ") + game.message, 19, right ? Ui.GREEN : Ui.RED, true);
            body.addView(res, Ui.margins(Ui.lp(-1, -2), 0, Ui.dp(this, 10), 0, Ui.dp(this, 10)));
            if (right && game.qStone) {
                TextView stone = centered("◆", 48, Ui.CAT[c], true);
                body.addView(stone);
            }
            if (mine) {
                Button next = Ui.button(this, "Weiter", Ui.GOLD);
                next.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        act("done", -1);
                    }
                });
                LinearLayout.LayoutParams lp = Ui.lp(Ui.dp(this, 280), -2);
                lp.gravity = Gravity.CENTER_HORIZONTAL;
                body.addView(next, lp);
            } else {
                body.addView(centered("Weiter geht es, wenn " + who + " auf „Weiter“ tippt.", 15, INK_MUTED, false));
            }
        }
        addDemoButton(box);
    }

    private void showOver() {
        String key = "over/" + game.turns;
        if (key.equals(overlayKey)) return;
        overlayKey = key;
        LinearLayout box = overlayPanel(540);
        int pad = Ui.dp(this, 26);
        box.setPadding(pad, pad, pad, pad);
        box.addView(centered("🏆", 64, INK, false));
        box.addView(centered(game.winnerText(), 30, Color.parseColor("#B07A00"), true));
        box.addView(Ui.spacer(this, 10));
        List<Integer> order = new ArrayList<>();
        for (int p = 0; p < game.players(); p++) order.add(p);
        Collections.sort(order, new Comparator<Integer>() {
            @Override
            public int compare(Integer a, Integer b) {
                if (a == game.winner) return -1;
                if (b == game.winner) return 1;
                return game.stoneCount(b) - game.stoneCount(a);
            }
        });
        for (int p : order) {
            box.addView(centered(game.names[p] + ": " + game.stoneCount(p) + " Wissenssteine", 19, INK, p == game.winner));
        }
        box.addView(Ui.spacer(this, 16));
        Button look = Ui.button(this, "Spielbrett ansehen", Ui.GREEN);
        look.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                overDismissed = true;
                hideOverlay();
            }
        });
        box.addView(look, Ui.lp(Ui.dp(this, 300), -2));
        if (session != null && !session.isHost) {
            box.addView(centered("Der Gastgeber kann eine neue Runde starten.", 16, INK_MUTED, false),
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

    private void hostGame(List<String> names, List<Integer> bots, int goal, boolean fin, boolean choice, boolean again, long seedValue) {
        try {
            session = Session.host(names, bots, goal, fin, choice, again, seedValue, bank, demo ? new HashSet<String>() : seen,
                    device, poster, Connection.PORT);
        } catch (IOException e) {
            Toast.makeText(this, "WLAN-Spiel konnte nicht geöffnet werden: " + e.getMessage(), Toast.LENGTH_LONG).show();
            return;
        }
        session.setListener(this);
        game = null;
        nsd.register("Grips & Glück – " + names.get(0), session.port());
        showLobby();
    }

    @Override
    public void onChanged() {
        if (session == null) return;
        Game v = session.view();
        if (v != null) {
            game = v;
            if ("game".equals(screen)) {
                board.setGame(game, this);
                update();
            } else if ("lobby".equals(screen)) {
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
        List<String> names = session.lobbyNames();
        List<Integer> tabs = session.lobbyTablets();
        panel.addView(Ui.text(this, "Dabei sind (" + names.size() + " von höchstens 6):", 18, Ui.TEXT, true));
        for (int i = 0; i < names.size(); i++) {
            LinearLayout r = Ui.hbox(this);
            View chip = new View(this);
            chip.setBackground(Ui.roundStroke(Ui.PLAYER[i], Ui.dp(this, 12), Ui.dp(this, 2), Color.BLACK));
            r.addView(chip, Ui.margins(Ui.lp(Ui.dp(this, 24), Ui.dp(this, 24)), 0, 0, Ui.dp(this, 10), 0));
            int tab = i < tabs.size() ? tabs.get(i) : (i == 0 ? 0 : 1);
            List<Integer> lb = session.lobbyBots();
            int lvl = i < lb.size() ? lb.get(i) : 0;
            r.addView(Ui.text(this, (lvl > 0 ? "🤖 " : "") + names.get(i) + (lvl > 0 ? " (" + BotBrain.LEVEL_NAME[lvl] + ")" : ""), 18, Ui.TEXT, false), new LinearLayout.LayoutParams(0, -2, 1));
            r.addView(Ui.text(this, tab == 0 ? "Gastgeber-Tablet" : "Tablet " + (tab + 1), 15, Ui.MUTED, false));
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
            Button again = Ui.button(this, "Neu verbinden", Ui.BLUE);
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
            box.addView(Ui.text(this, "Sobald mindestens ein weiteres Tablet beigetreten ist, kann es losgehen.", 15, Ui.MUTED, false),
                    Ui.margins(Ui.lp(-1, -2), 0, Ui.dp(this, 10), 0, 0));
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
        box.addView(Ui.text(this, "Wie viele spielen an diesem Tablet?", 18, Ui.TEXT, true));
        final LinearLayout countRow = Ui.hbox(this);
        box.addView(countRow);
        final LinearLayout nameBox = Ui.vbox(this);
        box.addView(nameBox, Ui.margins(Ui.lp(Ui.dp(this, 460), -2), 0, Ui.dp(this, 4), 0, Ui.dp(this, 16)));
        final List<EditText> nameEdits = new ArrayList<>();
        final Runnable[] rebuild = new Runnable[1];
        rebuild[0] = new Runnable() {
            @Override
            public void run() {
                List<String> keep = new ArrayList<>();
                for (EditText e : nameEdits) keep.add(e.getText().toString());
                countRow.removeAllViews();
                for (int n = 1; n <= 5; n++) {
                    final int nn = n;
                    Button b = Ui.smallButton(MainActivity.this, String.valueOf(n), n == joinCount ? Ui.GOLD : Ui.PANEL_LIGHT);
                    b.setOnClickListener(new View.OnClickListener() {
                        @Override
                        public void onClick(View v) {
                            joinCount = nn;
                            rebuild[0].run();
                        }
                    });
                    countRow.addView(b, Ui.margins(Ui.lp(Ui.dp(MainActivity.this, 50), -2), 0, Ui.dp(MainActivity.this, 6), Ui.dp(MainActivity.this, 6), 0));
                }
                nameBox.removeAllViews();
                nameEdits.clear();
                for (int i = 0; i < joinCount; i++) {
                    String def = i < keep.size() ? keep.get(i) : prefs.getString("jname" + i, i == 0 ? prefs.getString("netname", "") : "");
                    EditText e = Ui.edit(MainActivity.this, def, joinCount == 1 ? "Dein Name" : "Name " + (i + 1));
                    nameEdits.add(e);
                    nameBox.addView(e, Ui.margins(Ui.lp(-1, -2), 0, Ui.dp(MainActivity.this, 6), 0, 0));
                }
            }
        };
        rebuild[0].run();
        final NameSource name = new NameSource() {
            @Override
            public List<String> get() {
                List<String> r = new ArrayList<>();
                for (EditText e : nameEdits) r.add(e.getText().toString());
                return r;
            }
        };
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
                joinGame(a, name.get());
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
                    Button b = Ui.button(MainActivity.this, g.getKey(), Ui.BLUE);
                    b.setOnClickListener(new View.OnClickListener() {
                        @Override
                        public void onClick(View v) {
                            joinGame(g.getValue(), name.get());
                        }
                    });
                    found.addView(b, Ui.margins(Ui.lp(-1, -2), 0, Ui.dp(MainActivity.this, 6), 0, 0));
                }
            }
        });
    }

    private interface NameSource {
        List<String> get();
    }

    private int joinCount = 1;

    private void joinGame(String address, List<String> raw) {
        List<String> names = new ArrayList<>();
        SharedPreferences.Editor ed = prefs.edit();
        for (int i = 0; i < raw.size(); i++) {
            String n = raw.get(i).trim();
            if (n.isEmpty()) n = raw.size() == 1 ? "Spieler" : "Spieler " + (i + 1);
            names.add(n);
            ed.putString("jname" + i, n);
        }
        ed.putString("netname", names.get(0)).apply();
        nsd.stopDiscovery();
        session = Session.join(address, names, device, poster);
        session.setListener(this);
        game = null;
        showLobby();
    }

}
