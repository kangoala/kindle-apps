package de.bb6.europafracht;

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
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import de.bb6.europafracht.game.GameConfig;
import de.bb6.europafracht.net.Connection;
import de.bb6.europafracht.net.GameSession;
import de.bb6.europafracht.net.NsdHelper;
import de.bb6.europafracht.ui.GameScreen;
import de.bb6.europafracht.ui.Ui;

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
        prefs = getSharedPreferences("europafracht", MODE_PRIVATE);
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
        if ("hotseat".equals(mode)) names.add("Ben");
        GameConfig cfg = new GameConfig();
        if ("computer".equals(mode)) {
            cfg.bots = 2;
            cfg.botSmart = true;
        }
        GameSession.testMode = true;
        openLobby(cfg, names);
        if (session != null && ("hotseat".equals(mode) || "computer".equals(mode))) session.startGame();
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
        TextView title = Ui.text(this, "🚚 Europa-Fracht", 44, Ui.GOLD, true);
        title.setGravity(Gravity.CENTER);
        c.addView(title);
        TextView sub = Ui.text(this, "Mit dem Lkw quer durch Europa: Fracht abholen, liefern, Geld verdienen – für 2 bis 6 Spieler auf einem oder mehreren Tablets", 17, Ui.MUTED, false);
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
        final TextView val = Ui.text(this, value == 0 && zeroText != null ? zeroText : fmt(value) + unit, 19, Ui.GOLD, true);
        val.setGravity(Gravity.CENTER);
        Button minus = Ui.smallButton(this, "−", Ui.PANEL_LIGHT);
        Button plus = Ui.smallButton(this, "+", Ui.PANEL_LIGHT);
        minus.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View x) {
                v[0] = Math.max(min, v[0] - step);
                val.setText(v[0] == 0 && zeroText != null ? zeroText : fmt(v[0]) + unit);
            }
        });
        plus.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View x) {
                v[0] = Math.min(max, v[0] + step);
                val.setText(v[0] == 0 && zeroText != null ? zeroText : fmt(v[0]) + unit);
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

    private static String fmt(int v) {
        return String.format(java.util.Locale.GERMANY, "%,d", v);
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

        // ---- linke Spalte: Spieler
        LinearLayout left = Ui.panel(this);
        cols.addView(left, Ui.margins(new LinearLayout.LayoutParams(0, -2, 1), 0, 0, Ui.dp(this, 10), 0));
        left.addView(Ui.text(this, "Spieler an diesem Tablet", 19, Ui.GOLD, true));
        left.addView(Ui.text(this, "Mitspieler mit eigenem Tablet treten später selbst bei. Spielen alle an einem Tablet, hier alle eintragen.", 13, Ui.MUTED, false));
        final LinearLayout nameList = Ui.vbox(this);
        left.addView(nameList);
        final List<EditText> nameFields = new ArrayList<>();
        addNameField(nameList, nameFields, prefs.getString("name", ""), false);
        String extra = prefs.getString("extraNames", "");
        if (!extra.isEmpty()) for (String n : extra.split("\n")) addNameField(nameList, nameFields, n, true);
        Button add = Ui.smallButton(this, "+ weiteren Spieler an diesem Tablet", Ui.PANEL_LIGHT);
        add.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (nameFields.size() < 6) addNameField(nameList, nameFields, "", true);
            }
        });
        left.addView(add, Ui.margins(new LinearLayout.LayoutParams(-1, -2), 0, Ui.dp(this, 6), 0, 0));
        left.addView(Ui.spacer(this, 14));
        final CheckBox secret = check(left, "Aufträge geheim (jeder sieht nur seine eigenen; bei einem Tablet wird vor jedem Zug abgedeckt)", cfg.secret);
        final CheckBox events = check(left, "Ereignisfelder mit Ereigniskarten", cfg.events);
        left.addView(Ui.spacer(this, 14));
        left.addView(Ui.text(this, "🤖 Computer-Mitspieler", 19, Ui.GOLD, true));
        left.addView(Ui.text(this, "Fahren mit eigenem Lkw mit. Sie laufen auf diesem Tablet – auch im WLAN-Spiel.", 13, Ui.MUTED, false));
        final IntGetter bots = stepper(left, "Anzahl", cfg.bots, 0, 5, 1, "", "keine");
        LinearLayout lvRow = Ui.hbox(this);
        lvRow.addView(Ui.text(this, "Spielstärke", 17, Ui.TEXT, false), new LinearLayout.LayoutParams(0, -2, 1));
        final boolean[] smart = {cfg.botSmart};
        final Button easy = Ui.smallButton(this, "gemütlich", Ui.PANEL_LIGHT);
        final Button hard = Ui.smallButton(this, "schlau", Ui.PANEL_LIGHT);
        final Runnable paint = new Runnable() {
            @Override
            public void run() {
                easy.setBackground(Ui.round(smart[0] ? Ui.PANEL_LIGHT : Ui.GOLD, Ui.dp(MainActivity.this, 10)));
                hard.setBackground(Ui.round(smart[0] ? Ui.GOLD : Ui.PANEL_LIGHT, Ui.dp(MainActivity.this, 10)));
                easy.setTextColor(smart[0] ? android.graphics.Color.WHITE : android.graphics.Color.parseColor("#1A1A1A"));
                hard.setTextColor(smart[0] ? android.graphics.Color.parseColor("#1A1A1A") : android.graphics.Color.WHITE);
            }
        };
        paint.run();
        easy.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                smart[0] = false;
                paint.run();
            }
        });
        hard.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                smart[0] = true;
                paint.run();
            }
        });
        lvRow.addView(easy, new LinearLayout.LayoutParams(Ui.dp(this, 120), -2));
        lvRow.addView(hard, Ui.margins(new LinearLayout.LayoutParams(Ui.dp(this, 120), -2), Ui.dp(this, 6), 0, 0, 0));
        left.addView(lvRow, Ui.margins(new LinearLayout.LayoutParams(-1, -2), 0, Ui.dp(this, 6), 0, 0));

        // ---- rechte Spalte: Regeln
        LinearLayout right = Ui.panel(this);
        cols.addView(right, new LinearLayout.LayoutParams(0, -2, 1));
        right.addView(Ui.text(this, "Spielregeln für diese Runde", 19, Ui.GOLD, true));
        final IntGetter startCash = stepper(right, "Startgeld", cfg.startCash, 0, 20000, 500, " €");
        final IntGetter rounds = stepper(right, "Spielende nach … Runden", cfg.rounds, 0, 60, 5, "", "aus");
        final IntGetter target = stepper(right, "… oder wer zuerst so viel Geld hat", cfg.target, 0, 100000, 5000, " €", "aus");
        right.addView(Ui.spacer(this, 8));
        right.addView(Ui.text(this, "🚚 Lkw und Ladung", 17, Ui.GOLD, true));
        final CheckBox tons = check(right, "Ladungsmenge in Tonnen: Jeder Auftrag hat ein Gewicht, der Lkw eine Kapazität. Mehr Ladung und längere Strecke bringen mehr Geld.", cfg.tons);
        final LinearLayout tonBox = Ui.vbox(this);
        right.addView(tonBox);
        final IntGetter truckTons = stepper(tonBox, "Kapazität des Lkw", cfg.truckTons, 10, 40, 2, " t");
        final LinearLayout countBox = Ui.vbox(this);
        right.addView(countBox);
        final IntGetter capacity = stepper(countBox, "Ladungen pro Lkw (Anzahl)", cfg.capacity, 1, 4, 1, "");
        final IntGetter trailerPrice = stepper(right, "Anhänger kaufen für", cfg.trailerPrice, 0, 10000, 500, " €", "aus");
        final LinearLayout trailerBox = Ui.vbox(this);
        right.addView(trailerBox);
        final IntGetter trailerTons = stepper(trailerBox, "Anhänger fasst zusätzlich", cfg.trailerTons, 4, 30, 2, " t");
        final Runnable showBoxes = new Runnable() {
            @Override
            public void run() {
                tonBox.setVisibility(tons.isChecked() ? View.VISIBLE : View.GONE);
                trailerBox.setVisibility(tons.isChecked() ? View.VISIBLE : View.GONE);
                countBox.setVisibility(tons.isChecked() ? View.GONE : View.VISIBLE);
            }
        };
        showBoxes.run();
        tons.setOnCheckedChangeListener(new android.widget.CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(android.widget.CompoundButton b, boolean on) {
                showBoxes.run();
            }
        });
        right.addView(Ui.spacer(this, 8));
        final IntGetter maxC = stepper(right, "Aufträge gleichzeitig (höchstens)", cfg.maxContracts, 1, 6, 1, "");
        final IntGetter fuel = stepper(right, "Spritkosten pro Feld", cfg.fuel, 0, 100, 10, " €", "gratis");
        final IntGetter ferry = stepper(right, "Fähre / Tunnel pro Fahrt", cfg.ferryFee, 0, 1000, 100, " €", "gratis");

        c.addView(Ui.spacer(this, 14));
        Button go = Ui.button(this, "Weiter: Spiel eröffnen", Ui.UP);
        go.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                List<String> names = new ArrayList<>();
                for (EditText e : nameFields) {
                    String n = e.getText().toString().trim();
                    if (!n.isEmpty() && !names.contains(n)) names.add(n);
                }
                if (names.isEmpty()) {
                    onMessage("Bitte gib deinen Namen ein.");
                    return;
                }
                if (rounds.get() == 0 && target.get() == 0) {
                    onMessage("Bitte Runden oder Geldziel einstellen – sonst endet das Spiel nie.");
                    return;
                }
                cfg.startCash = startCash.get();
                cfg.rounds = rounds.get();
                cfg.target = target.get();
                cfg.capacity = capacity.get();
                cfg.tons = tons.isChecked();
                cfg.truckTons = truckTons.get();
                cfg.trailerPrice = trailerPrice.get();
                cfg.trailerTons = trailerTons.get();
                cfg.maxContracts = maxC.get();
                cfg.fuel = fuel.get();
                cfg.ferryFee = ferry.get();
                cfg.secret = secret.isChecked();
                cfg.events = events.isChecked();
                cfg.bots = Math.min(bots.get(), 6 - names.size());
                cfg.botSmart = smart[0];
                cfg.sanitize();
                saveConfig(cfg);
                prefs.edit().putString("name", names.get(0))
                        .putString("extraNames", TextUtils.join("\n", names.subList(1, names.size()))).apply();
                openLobby(cfg, names);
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

    private void addNameField(final LinearLayout list, final List<EditText> fields, String value, boolean removable) {
        final LinearLayout row = Ui.hbox(this);
        final EditText e = Ui.edit(this, value, fields.isEmpty() ? "Dein Name" : "Name Mitspieler " + (fields.size() + 1));
        row.addView(e, new LinearLayout.LayoutParams(0, -2, 1));
        if (removable) {
            Button x = Ui.smallButton(this, "✕", Ui.PANEL_LIGHT);
            x.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    fields.remove(e);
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
        try {
            session = GameSession.host(cfg, names, device, poster);
        } catch (Exception e) {
            new AlertDialog.Builder(this).setTitle("Spiel konnte nicht eröffnet werden")
                    .setMessage("Der Netzwerk-Anschluss ist belegt. Bitte die App ganz schließen und neu starten.\n\n" + e.getMessage())
                    .setPositiveButton("OK", null).show();
            return;
        }
        session.setListener(this);
        nsd.register("Europa-Fracht von " + names.get(0), session.port());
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
            left.addView(Ui.text(this, "1. Alle Tablets ins selbe WLAN.\n2. Europa-Fracht-App öffnen → „Einem Spiel beitreten“.\n"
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
            left.addView(Ui.text(this, "Startgeld " + Ui.money(cfg.startCash) + "\nSpielende " + cfg.endText()
                    + "\nLkw: " + cfg.capacityText(false) + (cfg.trailerPrice > 0 ? " · Anhänger (" + (cfg.tons ? "+" + cfg.trailerTons + " t" : "+1 Ladung") + ") für " + Ui.money(cfg.trailerPrice) : " · keine Anhänger")
                    + "\nHöchstens " + cfg.maxContracts + " Aufträge gleichzeitig"
                    + "\nSprit " + Ui.money(cfg.fuel) + " pro Feld · Fähre/Tunnel " + Ui.money(cfg.ferryFee)
                    + "\nAufträge " + (cfg.secret ? "geheim" : "offen") + " · Ereignisfelder " + (cfg.events ? "ja" : "nein")
                    + (cfg.bots > 0 ? "\nComputer: " + cfg.bots + " (" + (cfg.botSmart ? "schlau" : "gemütlich") + ")" : ""), 15, Ui.TEXT, false));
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
                right.addView(Ui.text(this, "● " + p.optString("name") + (p.optBoolean("bot") ? "  (Computer)" : p.optBoolean("host") ? "  (Gastgeber-Tablet)" : ""), 18, Ui.TEXT, false));
            }
        }
        if (count < 2) right.addView(Ui.text(this, "Mindestens 2 Spieler nötig (Computer-Mitspieler zählen mit).", 14, Ui.MUTED, false));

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
        left.addView(Ui.text(this, "Dein Name", 19, Ui.GOLD, true));
        final EditText name = Ui.edit(this, prefs.getString("name", ""), "Dein Name");
        left.addView(name, Ui.margins(new LinearLayout.LayoutParams(-1, -2), 0, Ui.dp(this, 6), 0, 0));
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
                connectTo(ip.getText().toString().trim(), name.getText().toString().trim());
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
                            connectTo(g.getValue(), name.getText().toString().trim());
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

    private void connectTo(String address, String name) {
        if (name.isEmpty()) {
            onMessage("Bitte gib zuerst deinen Namen ein.");
            return;
        }
        if (address.isEmpty()) {
            onMessage("Bitte ein Spiel antippen oder die Adresse eingeben.");
            return;
        }
        if (!address.contains(":")) address = address + ":" + Connection.PORT;
        prefs.edit().putString("name", name).putString("lastHost", address.replace(":" + Connection.PORT, "")).apply();
        if (session != null) session.close();
        session = GameSession.join(address, name, device, poster);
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
