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

import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import de.bb6.wunderwald.game.Board;
import de.bb6.wunderwald.game.Game;
import de.bb6.wunderwald.ui.BoardView;
import de.bb6.wunderwald.ui.DiceView;
import de.bb6.wunderwald.ui.Ui;

public class MainActivity extends Activity implements BoardView.Listener {

    /** Die laufende Partie überlebt das Drehen des Bildschirms. */
    private static Game game;

    private SharedPreferences prefs;
    private FrameLayout root;
    private String screen = "";
    private boolean demo;

    // Spielbildschirm
    private BoardView board;
    private DiceView dice;
    private TextView turnLabel, wantedSymbol, wantedName, deckInfo, messageView;
    private Button rollBtn, paschBtn, cancelBtn, okBtn, endBtn;
    private LinearLayout playersBox;
    private FrameLayout overlay;
    private boolean peekOpen;
    private boolean overDismissed;

    // Vorauswahl
    private int setupPlayers = 3;
    private int setupGoal = 3;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        prefs = getSharedPreferences("wunderwald", MODE_PRIVATE);
        root = new FrameLayout(this);
        root.setBackgroundColor(Ui.BG);
        setContentView(root);
        String d = getIntent() != null ? getIntent().getStringExtra("demo") : null;
        if (d != null) {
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

    private void save() {
        if (demo || game == null) return;
        try {
            if (game.phase != Game.OVER) {
                prefs.edit().putString("save", game.toJson().toString()).apply();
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
                if (game != null && game.phase == Game.OVER) {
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
        box.addView(rules, Ui.lp(Ui.dp(this, 320), -2));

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
        final Runnable[] rebuild = new Runnable[1];
        rebuild[0] = new Runnable() {
            @Override
            public void run() {
                List<String> keep = new ArrayList<>();
                for (EditText e : nameEdits) keep.add(e.getText().toString());
                left.removeAllViews();
                nameEdits.clear();
                left.addView(Ui.text(MainActivity.this, "Wie viele spielen mit?", 18, Ui.TEXT, true));
                LinearLayout row = Ui.hbox(MainActivity.this);
                for (int n = 2; n <= 6; n++) {
                    final int nn = n;
                    Button b = Ui.smallButton(MainActivity.this, String.valueOf(n),
                            n == setupPlayers ? Ui.GOLD : Ui.PANEL_LIGHT);
                    b.setOnClickListener(new View.OnClickListener() {
                        @Override
                        public void onClick(View v) {
                            setupPlayers = nn;
                            rebuild[0].run();
                        }
                    });
                    row.addView(b, Ui.margins(Ui.lp(Ui.dp(MainActivity.this, 56), -2), 0, Ui.dp(MainActivity.this, 6), Ui.dp(MainActivity.this, 8), 0));
                }
                left.addView(row);
                left.addView(Ui.spacer(MainActivity.this, 10));
                left.addView(Ui.text(MainActivity.this, "Namen", 18, Ui.TEXT, true));
                for (int i = 0; i < setupPlayers; i++) {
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
        rebuild[0].run();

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
        TextView goalHint = Ui.text(this, "„alle“: Es wird gespielt, bis alle 12 Karten vergeben sind. Wer dann die meisten hat, gewinnt.", 14, Ui.MUTED, false);
        right.addView(goalHint, Ui.margins(Ui.lp(-1, -2), 0, Ui.dp(this, 6), 0, Ui.dp(this, 10)));

        final CheckBox knock = check("Hinauswerfen: Wer auf einer fremden Figur landet, schickt sie zurück zum Start",
                prefs.getBoolean("knock", true));
        right.addView(knock);
        final CheckBox pasch = check("Pasch: Bei zwei gleichen Zahlen darf man statt zu ziehen unter einen beliebigen Baum schauen",
                prefs.getBoolean("pasch", true));
        right.addView(pasch, Ui.margins(Ui.lp(-1, -2), 0, Ui.dp(this, 8), 0, 0));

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
        Button go = Ui.button(this, "Los geht’s!", Ui.GREEN);
        go.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                String[] names = new String[setupPlayers];
                SharedPreferences.Editor ed = prefs.edit();
                for (int i = 0; i < setupPlayers; i++) {
                    String n = nameEdits.get(i).getText().toString().trim();
                    if (n.isEmpty()) n = defaultName(i);
                    names[i] = n;
                    ed.putString("name" + i, n);
                }
                ed.putBoolean("knock", knock.isChecked()).putBoolean("pasch", pasch.isChecked()).apply();
                game = new Game(names, setupGoal, knock.isChecked(), pasch.isChecked(), System.nanoTime());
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
        String[][] parts = {
                {"Ziel", "Unter den 12 Bäumen im Wunderwald liegen verdeckt 12 Schätze. Eine Karte in der Mitte zeigt, welcher Schatz gerade gesucht wird. Wer im Schloss den richtigen Baum aufdeckt, bekommt die Karte. Wer zuerst die eingestellte Zahl an Karten hat, gewinnt."},
                {"Würfeln und Ziehen", "Wer dran ist, würfelt mit zwei Würfeln. Dann darf die Figur so viele Felder gehen, wie EIN Würfel zeigt – oder wie BEIDE zusammen zeigen. Die erreichbaren Felder leuchten golden; tippe einfach auf eines. In einem Zug darf man kein Feld zweimal betreten, man darf aber über andere Figuren hinweggehen."},
                {"Heimlich nachsehen", "Wer genau auf einem Baum landet, darf heimlich nachsehen, was darunter liegt. Die anderen schauen weg! Danach „Wieder verdecken“ drücken und das Tablet weitergeben. Gut merken, wo welcher Schatz liegt!"},
                {"Pasch", "Zeigen beide Würfel dieselbe Zahl, darf man statt zu ziehen unter einen beliebigen Baum schauen (kann in der Vorauswahl ausgeschaltet werden)."},
                {"Das Schloss", "Wer genau im Schloss in der Mitte ankommt, tippt auf den Baum, unter dem der gesuchte Schatz liegt. Der Baum wird für alle aufgedeckt. Richtig geraten: Die Karte gehört dir, und eine neue Karte wird gesucht. Falsch: Pech gehabt – aber jetzt wissen alle, was dort liegt. Im nächsten Zug geht es vom Schloss aus weiter."},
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
                game.roll();
                update();
            }
        });
        side.addView(rollBtn, Ui.lp(-1, -2));
        paschBtn = Ui.button(this, "Pasch: beliebigen Baum ansehen", Color.parseColor("#7B5CC8"));
        paschBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                game.usePasch();
                update();
            }
        });
        side.addView(paschBtn, Ui.margins(Ui.lp(-1, -2), 0, Ui.dp(this, 6), 0, 0));
        cancelBtn = Ui.button(this, "Doch lieber ziehen", Ui.PANEL_LIGHT);
        cancelBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                game.cancelPasch();
                update();
            }
        });
        side.addView(cancelBtn, Ui.margins(Ui.lp(-1, -2), 0, Ui.dp(this, 6), 0, 0));
        okBtn = Ui.button(this, "Weiter", Ui.GREEN);
        okBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                game.done();
                update();
            }
        });
        side.addView(okBtn, Ui.margins(Ui.lp(-1, -2), 0, Ui.dp(this, 6), 0, 0));

        messageView = Ui.text(this, "", 16, Ui.TEXT, false);
        side.addView(messageView, Ui.margins(Ui.lp(-1, -2), 0, Ui.dp(this, 8), 0, Ui.dp(this, 8)));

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
                if (game.phase == Game.OVER) {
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
        } else if (game.phase == Game.PEEK_ANY) {
            onTree(0);
        } else if (game.phase == Game.GUESS) {
            for (int k = 0; k < b.trees(); k++) if (game.treeSymbol[k] == game.wanted()) onTree(k);
        }
    }

    @Override
    public void onField(int field) {
        if (game.moveTo(field)) update();
    }

    @Override
    public void onTree(int tree) {
        if (game.chooseTree(tree)) update();
    }

    private void update() {
        int cur = game.current;
        int col = Ui.PLAYER[cur];
        turnLabel.setText(game.phase == Game.OVER ? "Spielende" : game.names[cur] + " ist dran");
        turnLabel.setBackground(Ui.round(game.phase == Game.OVER ? Ui.GOLD : col, Ui.dp(this, 10)));
        turnLabel.setTextColor(Ui.isLight(game.phase == Game.OVER ? Ui.GOLD : col) ? Color.BLACK : Color.WHITE);

        int w = game.wanted();
        wantedSymbol.setText(w >= 0 ? Game.SYMBOL[w] : "🏆");
        wantedName.setText(w >= 0 ? Game.SYMBOL_NAME[w] : "Alle gefunden");
        deckInfo.setText(game.deck.size() + " von 12 Karten noch zu finden");

        dice.set(game.phase == Game.ROLL ? 0 : game.d1, game.phase == Game.ROLL ? 0 : game.d2);
        if (game.phase == Game.ROLL && game.d1 > 0) dice.set(game.d1, game.d2);

        rollBtn.setVisibility(game.phase == Game.ROLL ? View.VISIBLE : View.GONE);
        paschBtn.setVisibility(game.phase == Game.MOVE && game.doublePeek && game.isDouble() ? View.VISIBLE : View.GONE);
        cancelBtn.setVisibility(game.phase == Game.PEEK_ANY ? View.VISIBLE : View.GONE);
        okBtn.setVisibility(game.phase == Game.REVEAL ? View.VISIBLE : View.GONE);
        endBtn.setText(game.phase == Game.OVER ? "Neues Spiel" : "Menü");
        messageView.setText(game.message);

        playersBox.removeAllViews();
        playersBox.addView(Ui.text(this, "Gefundene Karten", 15, Ui.MUTED, true));
        for (int p = 0; p < game.players(); p++) {
            LinearLayout r = Ui.hbox(this);
            View chip = new View(this);
            chip.setBackground(Ui.roundStroke(Ui.PLAYER[p], Ui.dp(this, 10), Ui.dp(this, 2), Color.BLACK));
            r.addView(chip, Ui.margins(Ui.lp(Ui.dp(this, 20), Ui.dp(this, 20)), 0, 0, Ui.dp(this, 8), 0));
            StringBuilder s = new StringBuilder();
            for (int c : game.won.get(p)) s.append(Game.SYMBOL[c]);
            TextView name = Ui.text(this, game.names[p] + " (" + game.won.get(p).size() + ")", 16,
                    p == cur && game.phase != Game.OVER ? Ui.GOLD : Ui.TEXT, p == cur);
            r.addView(name, Ui.margins(Ui.lp(-2, -2), 0, 0, Ui.dp(this, 8), 0));
            r.addView(Ui.text(this, s.toString(), 18, Ui.TEXT, false));
            playersBox.addView(r, Ui.margins(Ui.lp(-1, -2), 0, Ui.dp(this, 5), 0, 0));
        }

        board.setShowAll(game.phase == Game.OVER);
        board.invalidate();

        if (game.phase == Game.PEEK) showPeek();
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
                    game.done();
                    update();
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
                float s = Math.min(board.getWidth(), board.getHeight());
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
        Button neu = Ui.button(this, "Neues Spiel", Ui.GOLD);
        neu.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                game = null;
                clearSave();
                showSetup();
            }
        });
        box.addView(neu, Ui.margins(Ui.lp(Ui.dp(this, 300), -2), 0, Ui.dp(this, 8), 0, 0));
    }

    private void confirmLeave() {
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
}
