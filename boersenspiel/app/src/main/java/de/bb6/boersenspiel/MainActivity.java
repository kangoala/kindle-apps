package de.bb6.boersenspiel;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import de.bb6.boersenspiel.game.GameConfig;
import de.bb6.boersenspiel.net.Connection;
import de.bb6.boersenspiel.net.GameSession;
import de.bb6.boersenspiel.net.NsdHelper;
import de.bb6.boersenspiel.ui.GameScreen;
import de.bb6.boersenspiel.ui.Ui;

public class MainActivity extends Activity implements GameSession.Listener, GameScreen.Host {

    /** Die laufende Partie überlebt das Drehen des Bildschirms. */
    private static GameSession session;

    private SharedPreferences prefs;
    private String device;
    private NsdHelper nsd;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final GameSession.Poster poster = new GameSession.Poster() {
        @Override
        public void post(Runnable r) {
            main.post(r);
        }
    };

    private String screen = "";
    private GameScreen game;
    private Runnable lobbyRefresh;
    private Runnable rulesBack;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        prefs = getSharedPreferences("boersenspiel", MODE_PRIVATE);
        device = prefs.getString("device", null);
        if (device == null) {
            device = UUID.randomUUID().toString();
            prefs.edit().putString("device", device).apply();
        }
        nsd = new NsdHelper(this);
        if (session != null) {
            session.setListener(this);
            if (session.gameRunning()) showGame();
            else showLobby();
        } else if (getIntent() != null && getIntent().getStringExtra("demo") != null) {
            startDemo(getIntent().getStringExtra("demo"));
        } else {
            showStart();
        }
    }

    /** Nur für automatische Tests: öffnet direkt ein Spiel. */
    private void startDemo(String mode) {
        List<String> names = new ArrayList<>();
        names.add("Anna");
        List<Integer> kinds = new ArrayList<>();
        kinds.add(0);
        if ("hotseat".equals(mode)) {
            names.add("Ben");
            kinds.add(0);
        }
        if ("bots".equals(mode)) {
            names.add("Robo");
            kinds.add(2);
            names.add("Bitty");
            kinds.add(1);
        }
        GameConfig cfg = new GameConfig();
        if ("lobby".equals(mode)) {
            cfg.secrecy = 2;
            cfg.cardLimit = 12;
            cfg.maxBuy = 10;
            cfg.forcedSale = true;
        }
        if ("bots".equals(mode)) cfg.cardLimit = 14;
        openLobby(cfg, names, kinds);
        if (session != null && ("hotseat".equals(mode) || "bots".equals(mode))) session.startGame();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        nsd.stopDiscovery();
        if (isFinishing() && session != null) {
            nsd.unregister();
            session.close();
            session = null;
        }
        if (game != null) game.dispose();
    }

    @Override
    public void onBackPressed() {
        switch (screen) {
            case "game":
                game.confirmLeave();
                break;
            case "lobby":
                confirmLeaveLobby();
                break;
            case "rules":
                if (rulesBack != null) rulesBack.run();
                else showStart();
                break;
            case "setup":
            case "join":
                nsd.stopDiscovery();
                showStart();
                break;
            default:
                super.onBackPressed();
        }
    }

    // ================================================================= Listener

    @Override
    public void onChanged() {
        if (session == null) return;
        if (session.gameRunning()) {
            if (!"game".equals(screen) && !"rules".equals(screen)) showGame();
            else if (game != null) game.update();
            return;
        }
        if ("join".equals(screen) || "lobby".equals(screen)) {
            if (!session.isHost && session.lobbyView() != null && session.isConnected() && "join".equals(screen)) {
                showLobby();
                return;
            }
            if (lobbyRefresh != null) lobbyRefresh.run();
        }
    }

    @Override
    public void onMessage(String text) {
        Toast.makeText(this, text, Toast.LENGTH_LONG).show();
    }

    // ================================================================= Start

    private ScrollView page(LinearLayout content) {
        ScrollView sv = new ScrollView(this);
        sv.setBackgroundColor(Ui.BG);
        sv.setFillViewport(true);
        int p = Ui.dp(this, 20);
        content.setPadding(p, p, p, p);
        sv.addView(content);
        return sv;
    }

    private void showStart() {
        screen = "start";
        lobbyRefresh = null;
        LinearLayout c = Ui.vbox(this);
        c.setGravity(Gravity.CENTER);
        TextView title = Ui.text(this, "📈 Börsenspiel", 44, Ui.GOLD, true);
        title.setGravity(Gravity.CENTER);
        c.addView(title);
        TextView sub = Ui.text(this, "Aktien, Kurse und Risiko – für 2 bis 6 Spieler auf einem oder mehreren Tablets", 17, Ui.MUTED, false);
        sub.setGravity(Gravity.CENTER);
        c.addView(sub);
        c.addView(Ui.spacer(this, 28));

        Button host = Ui.button(this, "Neues Spiel eröffnen", Ui.UP);
        host.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showSetup();
            }
        });
        c.addView(host, new LinearLayout.LayoutParams(Ui.dp(this, 380), -2));
        c.addView(Ui.spacer(this, 12));
        Button join = Ui.button(this, "Einem Spiel beitreten", Ui.GOLD);
        join.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showJoin();
            }
        });
        c.addView(join, new LinearLayout.LayoutParams(Ui.dp(this, 380), -2));
        c.addView(Ui.spacer(this, 12));
        Button rules = Ui.button(this, "Spielregeln", Ui.PANEL_LIGHT);
        rules.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                rulesBack = null;
                showRules();
            }
        });
        c.addView(rules, new LinearLayout.LayoutParams(Ui.dp(this, 380), -2));
        c.addView(Ui.spacer(this, 24));
        TextView hint = Ui.text(this, "Mehrere Tablets: Alle müssen im selben WLAN sein. Ein Tablet eröffnet das Spiel, die anderen treten bei.\n"
                + "Nur ein Tablet? Beim Eröffnen einfach alle Mitspieler an diesem Tablet eintragen.", 14, Ui.MUTED, false);
        hint.setGravity(Gravity.CENTER);
        c.addView(hint, new LinearLayout.LayoutParams(Ui.dp(this, 620), -2));
        setContentView(page(c));
    }

    // ================================================================= Vorauswahl (Gastgeber)

    private interface IntGetter {
        int get();
    }

    private IntGetter stepper(LinearLayout parent, String label, int value, final int min, final int max, final int step, final String unit) {
        return stepper(parent, label, value, min, max, step, unit, null);
    }

    private IntGetter stepper(LinearLayout parent, String label, int value, final int min, final int max, final int step, final String unit, final String zeroText) {
        LinearLayout row = Ui.hbox(this);
        row.addView(Ui.text(this, label, 17, Ui.TEXT, false), new LinearLayout.LayoutParams(0, -2, 1));
        final int[] v = {value};
        final TextView val = Ui.text(this, value == 0 && zeroText != null ? zeroText : value + unit, 19, Ui.GOLD, true);
        val.setGravity(Gravity.CENTER);
        Button minus = Ui.smallButton(this, "−", Ui.PANEL_LIGHT);
        Button plus = Ui.smallButton(this, "+", Ui.PANEL_LIGHT);
        minus.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View x) {
                v[0] = Math.max(min, v[0] - step);
                val.setText(v[0] == 0 && zeroText != null ? zeroText : v[0] + unit);
            }
        });
        plus.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View x) {
                v[0] = Math.min(max, v[0] + step);
                val.setText(v[0] == 0 && zeroText != null ? zeroText : v[0] + unit);
            }
        });
        row.addView(minus);
        row.addView(val, new LinearLayout.LayoutParams(Ui.dp(this, 110), -2));
        row.addView(plus);
        parent.addView(row, Ui.margins(new LinearLayout.LayoutParams(-1, -2), 0, Ui.dp(this, 6), 0, 0));
        return new IntGetter() {
            @Override
            public int get() {
                return v[0];
            }
        };
    }

    /** Nächster Wert: unbegrenzt(0) → 10 … 100 (10er), … 1000 (50er), … 10.000 (500er) → unbegrenzt. */
    public static int limitNext(int v, boolean up) {
        if (up) {
            if (v <= 0) return 10;
            if (v >= 10000) return 0;
            int step = v < 100 ? 10 : v < 1000 ? 50 : 500;
            return (v / step + 1) * step;
        }
        if (v <= 0) return 10000;
        if (v <= 10) return 0;
        int step = v <= 100 ? 10 : v <= 1000 ? 50 : 500;
        return ((v - 1) / step) * step;
    }

    private IntGetter limitStepper(LinearLayout parent, String label, int value) {
        LinearLayout row = Ui.hbox(this);
        row.addView(Ui.text(this, label, 17, Ui.TEXT, false), new LinearLayout.LayoutParams(0, -2, 1));
        final int[] v = {Math.max(0, Math.min(10000, value))};
        final TextView val = Ui.text(this, "", 19, Ui.GOLD, true);
        val.setGravity(Gravity.CENTER);
        final Runnable show = new Runnable() {
            @Override
            public void run() {
                val.setText(v[0] == 0 ? "unbegrenzt" : String.format(java.util.Locale.GERMANY, "%,d", v[0]));
            }
        };
        show.run();
        Button minus = Ui.smallButton(this, "−", Ui.PANEL_LIGHT);
        Button plus = Ui.smallButton(this, "+", Ui.PANEL_LIGHT);
        minus.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View x) {
                v[0] = limitNext(v[0], false);
                show.run();
            }
        });
        plus.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View x) {
                v[0] = limitNext(v[0], true);
                show.run();
            }
        });
        row.addView(minus);
        row.addView(val, new LinearLayout.LayoutParams(Ui.dp(this, 110), -2));
        row.addView(plus);
        parent.addView(row, Ui.margins(new LinearLayout.LayoutParams(-1, -2), 0, Ui.dp(this, 6), 0, 0));
        return new IntGetter() {
            @Override
            public int get() {
                return v[0];
            }
        };
    }

    private CheckBox check(LinearLayout parent, String label, boolean on) {
        CheckBox cb = new CheckBox(this);
        cb.setText(label);
        cb.setTextColor(Ui.TEXT);
        cb.setTextSize(16);
        cb.setChecked(on);
        cb.setButtonTintList(ColorStateList.valueOf(Ui.GOLD));
        cb.setPadding(Ui.dp(this, 6), Ui.dp(this, 6), 0, Ui.dp(this, 6));
        parent.addView(cb);
        return cb;
    }

    private void showSetup() {
        screen = "setup";
        final GameConfig cfg = loadConfig();
        LinearLayout c = Ui.vbox(this);
        c.addView(Ui.text(this, "Neues Spiel – Vorauswahl", 28, Ui.GOLD, true));
        c.addView(Ui.spacer(this, 10));
        LinearLayout cols = Ui.hbox(this);
        cols.setGravity(Gravity.TOP);
        c.addView(cols, new LinearLayout.LayoutParams(-1, -2));

        // ---- linke Spalte: Spieler & Firmen
        LinearLayout left = Ui.panel(this);
        cols.addView(left, Ui.margins(new LinearLayout.LayoutParams(0, -2, 1), 0, 0, Ui.dp(this, 10), 0));
        left.addView(Ui.text(this, "Spieler an diesem Tablet", 19, Ui.GOLD, true));
        left.addView(Ui.text(this, "Mehrere Spieler können sich dieses Tablet teilen. Plätze mit 🤖 spielt der Computer. "
                + "Mitspieler mit eigenem Tablet treten später selbst bei – alles lässt sich mischen.", 13, Ui.MUTED, false));
        final LinearLayout nameList = Ui.vbox(this);
        left.addView(nameList);
        final List<EditText> nameFields = new ArrayList<>();
        final Map<EditText, int[]> kinds = new HashMap<>();
        addNameField(nameList, nameFields, kinds, prefs.getString("name", ""), false, 0, false);
        String extra = prefs.getString("extraNames", "");
        String[] extraKinds = prefs.getString("extraKinds", "").split(",");
        if (!extra.isEmpty()) {
            String[] en = extra.split("\n");
            for (int i = 0; i < en.length; i++) {
                int k = 0;
                try {
                    k = i < extraKinds.length ? Integer.parseInt(extraKinds[i].trim()) : 0;
                } catch (NumberFormatException ignored) {
                }
                addNameField(nameList, nameFields, kinds, en[i], true, k, true);
            }
        }
        LinearLayout addRow = Ui.hbox(this);
        Button add = Ui.smallButton(this, "+ Spieler", Ui.PANEL_LIGHT);
        add.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (nameFields.size() < 6) addNameField(nameList, nameFields, kinds, "", true, 0, true);
            }
        });
        addRow.addView(add, new LinearLayout.LayoutParams(0, -2, 1));
        Button addBot = Ui.smallButton(this, "+ 🤖 Computer", Ui.PANEL_LIGHT);
        addBot.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (nameFields.size() >= 6) return;
                List<String> taken = new ArrayList<>();
                for (EditText e : nameFields) taken.add(e.getText().toString().trim());
                String n = null;
                for (String cand : BOT_NAMES) if (!taken.contains(cand)) { n = cand; break; }
                addNameField(nameList, nameFields, kinds, n != null ? n : "Computer " + nameFields.size(), true, 2, true);
            }
        });
        addRow.addView(addBot, Ui.margins(new LinearLayout.LayoutParams(0, -2, 1), Ui.dp(this, 6), 0, 0, 0));
        left.addView(addRow, Ui.margins(new LinearLayout.LayoutParams(-1, -2), 0, Ui.dp(this, 6), 0, 0));

        left.addView(Ui.spacer(this, 14));
        left.addView(Ui.text(this, "Firmen (Namen frei wählbar)", 19, Ui.GOLD, true));
        final EditText[] firms = new EditText[4];
        for (int i = 0; i < 4; i++) {
            LinearLayout row = Ui.hbox(this);
            View dot = new View(this);
            dot.setBackground(Ui.round(Ui.COMPANY[i], Ui.dp(this, 6)));
            row.addView(dot, new LinearLayout.LayoutParams(Ui.dp(this, 22), Ui.dp(this, 22)));
            firms[i] = Ui.edit(this, cfg.names[i], "Firma " + (i + 1));
            row.addView(firms[i], Ui.margins(new LinearLayout.LayoutParams(0, -2, 1), Ui.dp(this, 8), 0, 0, 0));
            left.addView(row, Ui.margins(new LinearLayout.LayoutParams(-1, -2), 0, Ui.dp(this, 6), 0, 0));
        }

        // ---- rechte Spalte: Regeln
        LinearLayout right = Ui.panel(this);
        cols.addView(right, new LinearLayout.LayoutParams(0, -2, 1));
        right.addView(Ui.text(this, "Spielregeln für diese Runde", 19, Ui.GOLD, true));
        final IntGetter startCash = stepper(right, "Startkapital", cfg.startCash, 200, 10000, 100, " €");
        final IntGetter hand = stepper(right, "Handkarten pro Spieler", cfg.handSize, 1, 10, 1, "");
        final IntGetter limit = stepper(right, "Spielende nach … ausgespielten Karten", cfg.cardLimit, 5, 200, 5, "");
        right.addView(Ui.spacer(this, 10));
        right.addView(Ui.text(this, "Welche Karten kommen ins Spiel?", 17, Ui.TEXT, true));
        final CheckBox kurs = check(right, "Kurskarten (feste Firma steigt/fällt, eine Firma deiner Wahl bewegt sich entgegen)", cfg.useKurs);
        final CheckBox wahl = check(right, "Wahlkarten (Firma frei wählbar, ±50 bis ±100)", cfg.useWahl);
        final CheckBox dop = check(right, "Verdoppeln / Halbieren (Gegenbewegung: eine Firma deiner Wahl umgekehrt)", cfg.useDoppel);
        final CheckBox trend = check(right, "Trendkarten (eine Firma steigt/fällt, alle anderen entgegengesetzt)", cfg.useTrend);
        final CheckBox risk = check(right, "Risikokarten (werden sofort ausgespielt)", cfg.useRisiko);
        final RadioGroup riskLevel = new RadioGroup(this);
        riskLevel.setOrientation(RadioGroup.HORIZONTAL);
        final int[] pcts = {15, 25, 40, 60, 75};
        int checkedId = 1001;
        for (int i = 0; i < pcts.length; i++) {
            RadioButton rb = new RadioButton(this);
            rb.setId(1000 + i);
            if (pcts[i] == cfg.riskPct) checkedId = 1000 + i;
            rb.setText(pcts[i] + " %");
            rb.setTextColor(Ui.TEXT);
            rb.setTextSize(16);
            rb.setButtonTintList(ColorStateList.valueOf(Ui.GOLD));
            riskLevel.addView(rb);
        }
        riskLevel.check(checkedId);
        right.addView(Ui.text(this, "      Anteil der Risikokarten an den ausgespielten Karten:", 15, Ui.MUTED, false));
        riskLevel.setPadding(Ui.dp(this, 30), 0, 0, 0);
        right.addView(riskLevel, new LinearLayout.LayoutParams(-1, -2));

        right.addView(Ui.spacer(this, 10));
        right.addView(Ui.text(this, "Kaufen & Bezahlen", 17, Ui.TEXT, true));
        final IntGetter bankStock = limitStepper(right, "Aktienvorrat der Bank je Firma", cfg.bankShares);
        final IntGetter maxBuy = limitStepper(right, "Höchstens … Aktien kaufen pro Zug", cfg.maxBuy);
        final CheckBox forced = check(right, "Notverkauf: Fällt ein Kurs unter 10 und reicht das Geld nicht, wählt der Spieler, welche anderen Aktien er verkauft", cfg.forcedSale);

        right.addView(Ui.spacer(this, 10));
        right.addView(Ui.text(this, "Aktienbestände der Mitspieler", 17, Ui.TEXT, true));
        final RadioGroup secrecy = new RadioGroup(this);
        String[] sv = {"Offen – alle sehen alles",
                "Geheim – niemand sieht die Bestände der anderen (erst am Spielende)",
                "Teilweise geheim – Zwischenstand bei 25 %, 50 % und 75 % der Karten"};
        for (int i = 0; i < 3; i++) {
            RadioButton rb = new RadioButton(this);
            rb.setId(2000 + i);
            rb.setText(sv[i]);
            rb.setTextColor(Ui.TEXT);
            rb.setTextSize(16);
            rb.setButtonTintList(ColorStateList.valueOf(Ui.GOLD));
            secrecy.addView(rb);
        }
        secrecy.check(2000 + cfg.secrecy);
        right.addView(secrecy);

        c.addView(Ui.spacer(this, 14));
        Button go = Ui.button(this, "Weiter: Spiel eröffnen", Ui.UP);
        go.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                List<String> names = new ArrayList<>();
                List<Integer> kindList = new ArrayList<>();
                for (EditText e : nameFields) {
                    String n = e.getText().toString().trim();
                    if (!n.isEmpty() && !names.contains(n)) {
                        names.add(n);
                        kindList.add(kinds.get(e)[0]);
                    }
                }
                if (names.isEmpty() || kindList.get(0) != 0) {
                    onMessage("Bitte gib deinen Namen ein.");
                    return;
                }
                if (!kurs.isChecked() && !wahl.isChecked() && !dop.isChecked() && !trend.isChecked()) {
                    onMessage("Bitte mindestens eine normale Kartenart auswählen.");
                    return;
                }
                cfg.startCash = startCash.get();
                cfg.handSize = hand.get();
                cfg.cardLimit = limit.get();
                cfg.useKurs = kurs.isChecked();
                cfg.useWahl = wahl.isChecked();
                cfg.useDoppel = dop.isChecked();
                cfg.useTrend = trend.isChecked();
                cfg.useRisiko = risk.isChecked();
                int ri = riskLevel.getCheckedRadioButtonId() - 1000;
                cfg.riskPct = pcts[ri >= 0 && ri < pcts.length ? ri : 1];
                cfg.secrecy = Math.max(0, secrecy.getCheckedRadioButtonId() - 2000);
                cfg.maxBuy = maxBuy.get();
                cfg.bankShares = bankStock.get();
                cfg.forcedSale = forced.isChecked();
                for (int i = 0; i < 4; i++) cfg.names[i] = firms[i].getText().toString();
                cfg.sanitize();
                saveConfig(cfg);
                prefs.edit().putString("name", names.get(0))
                        .putString("extraNames", TextUtils.join("\n", names.subList(1, names.size())))
                        .putString("extraKinds", TextUtils.join(",", kindList.subList(1, kindList.size()))).apply();
                openLobby(cfg, names, kindList);
            }
        });
        c.addView(go, new LinearLayout.LayoutParams(-1, -2));
        Button back = Ui.button(this, "Zurück", Ui.PANEL_LIGHT);
        back.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showStart();
            }
        });
        c.addView(back, Ui.margins(new LinearLayout.LayoutParams(-1, -2), 0, Ui.dp(this, 8), 0, 0));
        setContentView(page(c));
    }

    static final String[] BOT_NAMES = {"Robo", "Bitty", "Chip", "Pixel", "Byte", "Max Rechner"};
    static final int BOT_COLOR = android.graphics.Color.parseColor("#7B5CC8");
    static final String[] KIND_TEXT = {"Mensch", "🤖 gemütlich", "🤖 schlau"};

    /** kind: 0 = Mensch, 1 = Computer gemütlich, 2 = Computer schlau. */
    private void addNameField(final LinearLayout list, final List<EditText> fields, final Map<EditText, int[]> kinds,
                              String value, boolean removable, int kind, boolean allowBot) {
        final LinearLayout row = Ui.hbox(this);
        final EditText e = Ui.edit(this, value, fields.isEmpty() ? "Dein Name" : "Name Mitspieler " + (fields.size() + 1));
        row.addView(e, new LinearLayout.LayoutParams(0, -2, 1));
        final int[] k = {kind < 0 || kind > 2 || !allowBot ? 0 : kind};
        if (kinds != null) kinds.put(e, k);
        if (allowBot) {
            final Button kb = Ui.smallButton(this, KIND_TEXT[k[0]], k[0] == 0 ? Ui.PANEL_LIGHT : BOT_COLOR);
            kb.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    k[0] = (k[0] + 1) % 3;
                    kb.setText(KIND_TEXT[k[0]]);
                    kb.setBackground(Ui.smallButton(MainActivity.this, "", k[0] == 0 ? Ui.PANEL_LIGHT : BOT_COLOR).getBackground());
                }
            });
            kb.setMinWidth(Ui.dp(this, 130));
            row.addView(kb, Ui.margins(new LinearLayout.LayoutParams(-2, -2), Ui.dp(this, 6), 0, 0, 0));
        }
        if (removable) {
            Button x = Ui.smallButton(this, "✕", Ui.PANEL_LIGHT);
            x.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    fields.remove(e);
                    if (kinds != null) kinds.remove(e);
                    list.removeView(row);
                }
            });
            row.addView(x, Ui.margins(new LinearLayout.LayoutParams(-2, -2), Ui.dp(this, 6), 0, 0, 0));
        }
        fields.add(e);
        list.addView(row, Ui.margins(new LinearLayout.LayoutParams(-1, -2), 0, Ui.dp(this, 6), 0, 0));
    }

    private GameConfig loadConfig() {
        try {
            String s = prefs.getString("config", null);
            if (s != null) return GameConfig.fromJson(new JSONObject(s));
        } catch (Exception ignored) {
        }
        return new GameConfig();
    }

    private void saveConfig(GameConfig cfg) {
        try {
            prefs.edit().putString("config", cfg.toJson().toString()).apply();
        } catch (Exception ignored) {
        }
    }

    private void openLobby(GameConfig cfg, List<String> names) {
        openLobby(cfg, names, null);
    }

    private void openLobby(GameConfig cfg, List<String> names, List<Integer> kinds) {
        try {
            session = GameSession.host(cfg, names, kinds, device, poster);
        } catch (Exception e) {
            new AlertDialog.Builder(this).setTitle("Spiel konnte nicht eröffnet werden")
                    .setMessage("Der Netzwerk-Anschluss ist belegt. Bitte die App ganz schließen und neu starten.\n\n" + e.getMessage())
                    .setPositiveButton("OK", null).show();
            return;
        }
        session.setListener(this);
        nsd.register("Börsenspiel von " + names.get(0), session.port());
        showLobby();
    }

    // ================================================================= Lobby

    private void showLobby() {
        screen = "lobby";
        final LinearLayout c = Ui.vbox(this);
        setContentView(page(c));
        lobbyRefresh = new Runnable() {
            @Override
            public void run() {
                fillLobby(c);
            }
        };
        fillLobby(c);
    }

    private void fillLobby(LinearLayout c) {
        c.removeAllViews();
        if (session == null) return;
        c.addView(Ui.text(this, session.isHost ? "Spiel eröffnet – warte auf Mitspieler" : "Beigetreten – warte auf den Start", 26, Ui.GOLD, true));
        c.addView(Ui.spacer(this, 10));
        LinearLayout cols = Ui.hbox(this);
        cols.setGravity(Gravity.TOP);
        c.addView(cols, new LinearLayout.LayoutParams(-1, -2));

        LinearLayout left = Ui.panel(this);
        cols.addView(left, Ui.margins(new LinearLayout.LayoutParams(0, -2, 1), 0, 0, Ui.dp(this, 10), 0));
        if (session.isHost) {
            String ip = NsdHelper.localIp();
            left.addView(Ui.text(this, "So treten die anderen bei", 19, Ui.GOLD, true));
            left.addView(Ui.text(this, "1. Alle Tablets ins selbe WLAN.\n2. Börsenspiel-App öffnen → „Einem Spiel beitreten“.\n"
                    + "3. Dieses Spiel in der Liste antippen – oder diese Adresse eintippen:", 16, Ui.TEXT, false));
            TextView ipView = Ui.text(this, ip != null ? ip : "(kein WLAN gefunden!)", 34, Ui.GOLD, true);
            ipView.setGravity(Gravity.CENTER);
            left.addView(ipView, Ui.margins(new LinearLayout.LayoutParams(-1, -2), 0, Ui.dp(this, 10), 0, 0));
        } else {
            left.addView(Ui.text(this, "Verbunden mit " + session.hostAddress(), 17, Ui.TEXT, true));
            left.addView(Ui.text(this, "Der Gastgeber startet das Spiel, sobald alle da sind. Deine Karten erscheinen dann hier auf deinem Tablet.", 16, Ui.MUTED, false));
            if (!session.isConnected() && !TextUtils.isEmpty(session.status())) {
                left.addView(Ui.text(this, session.status(), 16, Ui.DOWN, true));
                Button re = Ui.button(this, "Neu verbinden", Ui.GOLD);
                re.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        session.connect();
                    }
                });
                left.addView(re, Ui.margins(new LinearLayout.LayoutParams(-1, -2), 0, Ui.dp(this, 8), 0, 0));
            }
        }
        JSONObject lv = session.lobbyView();
        if (lv != null) {
            GameConfig cfg = GameConfig.fromJson(lv.optJSONObject("config"));
            left.addView(Ui.spacer(this, 12));
            left.addView(Ui.text(this, "Einstellungen", 17, Ui.GOLD, true));
            StringBuilder kinds = new StringBuilder();
            if (cfg.useKurs) kinds.append("Kurs, ");
            if (cfg.useWahl) kinds.append("Wahl, ");
            if (cfg.useDoppel) kinds.append("Verdoppeln/Halbieren, ");
            if (cfg.useTrend) kinds.append("Trend, ");
            if (cfg.useRisiko) kinds.append("Risiko (").append(cfg.riskPct).append(" %), ");
            String k = kinds.length() > 2 ? kinds.substring(0, kinds.length() - 2) : "";
            left.addView(Ui.text(this, "Startkapital " + Ui.money(cfg.startCash) + " · " + cfg.handSize + " Handkarten\n"
                    + "Spielende nach " + cfg.cardLimit + " ausgespielten Karten\nKarten: " + k
                    + "\nAktienbestände: " + GameConfig.secrecyText(cfg.secrecy)
                    + "\nAktienvorrat der Bank: " + (cfg.bankShares > 0 ? cfg.bankShares + " je Firma" : "unbegrenzt")
                    + "\nKauf pro Zug: " + (cfg.maxBuy > 0 ? "höchstens " + cfg.maxBuy + " Aktien" : "unbegrenzt")
                    + " · Notverkauf: " + (cfg.forcedSale ? "ja" : "nein") + "\nFirmen: "
                    + TextUtils.join(", ", cfg.names), 15, Ui.TEXT, false));
        }

        LinearLayout right = Ui.panel(this);
        cols.addView(right, new LinearLayout.LayoutParams(0, -2, 1));
        right.addView(Ui.text(this, "Mitspieler", 19, Ui.GOLD, true));
        int count = 0;
        if (lv != null) {
            JSONArray ps = lv.optJSONArray("players");
            for (int i = 0; ps != null && i < ps.length(); i++) {
                JSONObject p = ps.optJSONObject(i);
                count++;
                right.addView(Ui.text(this, "● " + p.optString("name") + (p.optBoolean("bot")
                        ? "  🤖 (Computer, " + (p.optBoolean("smart") ? "schlau" : "gemütlich") + ")"
                        : p.optBoolean("host") ? "  (Gastgeber-Tablet)" : ""), 18, Ui.TEXT, false));
            }
        }
        if (count < 2) right.addView(Ui.text(this, "Mindestens 2 Spieler nötig.", 14, Ui.MUTED, false));

        c.addView(Ui.spacer(this, 14));
        if (session.isHost) {
            Button start = Ui.button(this, "Spiel starten (" + count + " Spieler)", Ui.UP);
            start.setEnabled(session.canStart());
            start.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    nsd.unregister();
                    session.startGame();
                }
            });
            c.addView(start, new LinearLayout.LayoutParams(-1, -2));
        }
        Button leave = Ui.button(this, session.isHost ? "Abbrechen" : "Verlassen", Ui.PANEL_LIGHT);
        leave.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                confirmLeaveLobby();
            }
        });
        c.addView(leave, Ui.margins(new LinearLayout.LayoutParams(-1, -2), 0, Ui.dp(this, 8), 0, 0));
    }

    private void confirmLeaveLobby() {
        leaveGame();
    }

    // ================================================================= Beitreten

    private void showJoin() {
        screen = "join";
        final LinearLayout c = Ui.vbox(this);
        c.addView(Ui.text(this, "Einem Spiel beitreten", 28, Ui.GOLD, true));
        c.addView(Ui.spacer(this, 10));
        LinearLayout cols = Ui.hbox(this);
        cols.setGravity(Gravity.TOP);
        c.addView(cols, new LinearLayout.LayoutParams(-1, -2));

        LinearLayout left = Ui.panel(this);
        cols.addView(left, Ui.margins(new LinearLayout.LayoutParams(0, -2, 1), 0, 0, Ui.dp(this, 10), 0));
        left.addView(Ui.text(this, "Spieler an diesem Tablet", 19, Ui.GOLD, true));
        final LinearLayout joinList = Ui.vbox(this);
        left.addView(joinList);
        final List<EditText> joinFields = new ArrayList<>();
        addNameField(joinList, joinFields, null, prefs.getString("name", ""), false, 0, false);
        String jx = prefs.getString("joinExtraNames", "");
        if (!jx.isEmpty()) for (String n : jx.split("\n")) addNameField(joinList, joinFields, null, n, true, 0, false);
        Button jadd = Ui.smallButton(this, "+ weiteren Spieler an diesem Tablet", Ui.PANEL_LIGHT);
        jadd.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (joinFields.size() < 5) addNameField(joinList, joinFields, null, "", true, 0, false);
            }
        });
        left.addView(jadd, Ui.margins(new LinearLayout.LayoutParams(-1, -2), 0, Ui.dp(this, 6), 0, 0));
        final NamesGetter name = new NamesGetter() {
            @Override
            public List<String> get() {
                List<String> l = new ArrayList<>();
                for (EditText e : joinFields) {
                    String n = e.getText().toString().trim();
                    if (!n.isEmpty() && !l.contains(n)) l.add(n);
                }
                return l;
            }
        };
        left.addView(Ui.spacer(this, 14));
        left.addView(Ui.text(this, "Adresse von Hand eingeben", 19, Ui.GOLD, true));
        left.addView(Ui.text(this, "Steht auf dem Gastgeber-Tablet, z. B. 192.168.178.23", 14, Ui.MUTED, false));
        final EditText ip = Ui.edit(this, prefs.getString("lastHost", ""), "z. B. 192.168.178.23");
        ip.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        left.addView(ip, Ui.margins(new LinearLayout.LayoutParams(-1, -2), 0, Ui.dp(this, 6), 0, 0));
        Button go = Ui.button(this, "Verbinden", Ui.UP);
        go.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                connectTo(ip.getText().toString().trim(), name.get());
            }
        });
        left.addView(go, Ui.margins(new LinearLayout.LayoutParams(-1, -2), 0, Ui.dp(this, 8), 0, 0));
        final TextView status = Ui.text(this, "", 16, Ui.DOWN, true);
        left.addView(status, Ui.margins(new LinearLayout.LayoutParams(-1, -2), 0, Ui.dp(this, 8), 0, 0));

        LinearLayout right = Ui.panel(this);
        cols.addView(right, new LinearLayout.LayoutParams(0, -2, 1));
        right.addView(Ui.text(this, "Gefundene Spiele im WLAN", 19, Ui.GOLD, true));
        final LinearLayout list = Ui.vbox(this);
        right.addView(list);
        final TextView searching = Ui.text(this, "Suche läuft … (das kann ein paar Sekunden dauern)", 15, Ui.MUTED, false);
        list.addView(searching);

        nsd.discover(new NsdHelper.FoundListener() {
            @Override
            public void onGamesChanged(Map<String, String> games) {
                if (!"join".equals(screen)) return;
                list.removeAllViews();
                if (games.isEmpty()) list.addView(searching);
                for (final Map.Entry<String, String> g : games.entrySet()) {
                    Button b = Ui.button(MainActivity.this, g.getKey() + "\n" + g.getValue(), Ui.PANEL_LIGHT);
                    b.setOnClickListener(new View.OnClickListener() {
                        @Override
                        public void onClick(View v) {
                            connectTo(g.getValue(), name.get());
                        }
                    });
                    list.addView(b, Ui.margins(new LinearLayout.LayoutParams(-1, -2), 0, Ui.dp(MainActivity.this, 6), 0, 0));
                }
            }
        });

        lobbyRefresh = new Runnable() {
            @Override
            public void run() {
                if (session != null && !session.isHost) {
                    status.setText(session.status());
                    status.setTextColor(session.isConnected() ? Ui.MUTED : Ui.DOWN);
                }
            }
        };

        c.addView(Ui.spacer(this, 14));
        Button back = Ui.button(this, "Zurück", Ui.PANEL_LIGHT);
        back.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                nsd.stopDiscovery();
                if (session != null) {
                    session.close();
                    session = null;
                }
                showStart();
            }
        });
        c.addView(back, new LinearLayout.LayoutParams(-1, -2));
        setContentView(page(c));
    }

    interface NamesGetter {
        List<String> get();
    }

    private void connectTo(String address, List<String> names) {
        if (names.isEmpty()) {
            onMessage("Bitte gib zuerst deinen Namen ein.");
            return;
        }
        if (address.isEmpty()) {
            onMessage("Bitte ein Spiel antippen oder die Adresse eingeben.");
            return;
        }
        if (!address.contains(":")) address = address + ":" + Connection.PORT;
        prefs.edit().putString("name", names.get(0))
                .putString("joinExtraNames", TextUtils.join("\n", names.subList(1, names.size())))
                .putString("lastHost", address.replace(":" + Connection.PORT, "")).apply();
        if (session != null) session.close();
        session = GameSession.join(address, names, device, poster);
        session.setListener(this);
    }

    // ================================================================= Spiel

    private void showGame() {
        nsd.stopDiscovery();
        screen = "game";
        lobbyRefresh = null;
        if (game == null) game = new GameScreen(this, session, this);
        setContentView(game.root);
        game.update();
    }

    @Override
    public void showRules() {
        final boolean fromGame = "game".equals(screen);
        rulesBack = fromGame ? new Runnable() {
            @Override
            public void run() {
                rulesBack = null;
                showGame();
            }
        } : null;
        screen = "rules";
        LinearLayout c = Ui.vbox(this);
        c.addView(Ui.text(this, "Spielregeln", 28, Ui.GOLD, true));
        c.addView(AppUpdate.button(this));
        c.addView(Ui.spacer(this, 8));
        LinearLayout p = Ui.panel(this);
        p.addView(Ui.text(this, Rules.TEXT, 17, Ui.TEXT, false));
        c.addView(p);
        c.addView(Ui.spacer(this, 12));
        Button back = Ui.button(this, fromGame ? "Zurück zum Spiel" : "Zurück", Ui.GOLD);
        back.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                onBackPressed();
            }
        });
        c.addView(back, new LinearLayout.LayoutParams(-1, -2));
        setContentView(page(c));
    }

    @Override
    public void leaveGame() {
        nsd.stopDiscovery();
        nsd.unregister();
        if (session != null) {
            session.setListener(null);
            session.close();
            session = null;
        }
        if (game != null) {
            game.dispose();
            game = null;
        }
        showStart();
    }

    @Override
    public void endGameForAll() {
        if (session != null && session.isHost) session.endGameNow();
    }
}
