package de.bb6.staedtereise;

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
import java.util.List;
import java.util.Map;
import java.util.UUID;

import de.bb6.staedtereise.game.Ai;
import de.bb6.staedtereise.game.Config;
import de.bb6.staedtereise.game.Engine;
import de.bb6.staedtereise.net.Connection;
import de.bb6.staedtereise.net.GameSession;
import de.bb6.staedtereise.net.NsdHelper;
import de.bb6.staedtereise.ui.GameScreen;
import de.bb6.staedtereise.ui.Ui;

public class MainActivity extends Activity implements GameSession.Listener, GameScreen.Host {

    /** Die laufende Partie überlebt das Drehen des Bildschirms. */
    private static GameSession session;
    private static boolean demo = false;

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
        prefs = getSharedPreferences("staedtereise", MODE_PRIVATE);
        device = prefs.getString("device", null);
        if (device == null) {
            device = UUID.randomUUID().toString();
            prefs.edit().putString("device", device).apply();
        }
        nsd = new NsdHelper(this);
        try {
            de.bb6.staedtereise.game.Quiz.load(getAssets().open("fragen.txt"));
        } catch (Exception ignored) {
            // ohne Fragendatei läuft das Spiel einfach ohne Quiz
        }
        String d = getIntent() != null ? getIntent().getStringExtra("demo") : null;
        if (d != null) {
            startDemo(d);
        } else if (session != null) {
            session.setListener(this);
            if (session.gameRunning()) showGame();
            else showLobby();
        } else {
            showStart();
        }
    }

    /** Nur für automatische Tests: öffnet direkt ein Spiel. */
    private void startDemo(String mode) {
        demo = true;
        if (session != null) {
            session.close();
            session = null;
        }
        List<String> names = new ArrayList<>();
        names.add("Anna");
        Config cfg = new Config();
        if ("hotseat".equals(mode) || "quiz".equals(mode)) {
            names.add("Ben");
            names.add("Computer");
        } else {
            names.add("Ben"); // gemischt: zwei Spieler hier, zwei am Test-Tablet
            cfg.secret = true;
        }
        try {
            session = GameSession.host(cfg, names, "lobby".equals(mode) ? null : new int[]{0, 0, 2}, "lobby".equals(mode), device, poster);
            session.testSeed = 42;
        } catch (Exception e) {
            onMessage(e.getMessage());
            showStart();
            return;
        }
        session.setListener(this);
        if ("hotseat".equals(mode) || "quiz".equals(mode)) {
            session.startGame();
            if ("quiz".equals(mode)) session.testQuiz();
            showGame();
        } else {
            showLobby();
        }
    }

    @Override
    protected void onPause() {
        super.onPause();
        save();
    }

    private void save() {
        if (demo || session == null || !session.isHost || !session.allLocal() || !session.gameRunning()) return;
        JSONObject st = session.saveState();
        if (st != null) prefs.edit().putString("save", st.toString()).apply();
        else prefs.edit().remove("save").apply();
    }

    private Engine loadSaved() {
        String s = prefs.getString("save", null);
        if (s == null) return null;
        try {
            return Engine.fromJson(new JSONObject(s));
        } catch (Exception e) {
            return null;
        }
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        nsd.stopDiscovery();
        if (isFinishing() && session != null) {
            save();
            nsd.unregister();
            session.close();
            session = null;
        }
    }

    @Override
    public void onBackPressed() {
        switch (screen) {
            case "game":
                game.confirmLeave();
                break;
            case "lobby":
                leaveGame();
                break;
            case "rules":
                if (rulesBack != null) rulesBack.run();
                else showStart();
                break;
            case "setup":
            case "join":
                nsd.stopDiscovery();
                if (session != null && !session.isHost) {
                    session.close();
                    session = null;
                }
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
            save();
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

    private Button wide(LinearLayout c, String text, int color, View.OnClickListener l) {
        Button b = Ui.button(this, text, color);
        b.setOnClickListener(l);
        c.addView(b, Ui.margins(new LinearLayout.LayoutParams(Ui.dp(this, 400), -2), 0, 0, 0, Ui.dp(this, 12)));
        return b;
    }

    private void showStart() {
        screen = "start";
        lobbyRefresh = null;
        LinearLayout c = Ui.vbox(this);
        c.setGravity(Gravity.CENTER);
        TextView icon = Ui.text(this, "🧳 🚂 ✈", 44, Ui.TEXT, false);
        icon.setGravity(Gravity.CENTER);
        c.addView(icon);
        TextView title = Ui.text(this, "Städtereise", 46, Ui.GOLD, true);
        title.setGravity(Gravity.CENTER);
        c.addView(title);
        TextView sub = Ui.text(this, "Quer durch Deutschland: Ziele sammeln und als Erste(r) wieder zu Hause sein!\nFür 2 bis 6 Spieler auf einem oder mehreren Tablets.", 17, Ui.MUTED, false);
        sub.setGravity(Gravity.CENTER);
        c.addView(sub);
        c.addView(Ui.spacer(this, 24));

        final Engine saved = session == null ? loadSaved() : null;
        if (saved != null) {
            wide(c, "Weiterspielen (" + saved.players.size() + " Spieler)", Ui.GREEN, new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    demo = false;
                    session = GameSession.resume(saved, device, poster);
                    session.setListener(MainActivity.this);
                    showGame();
                }
            });
        }
        wide(c, "Neues Spiel", Ui.GOLD, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showSetup();
            }
        });
        wide(c, "Einem Spiel beitreten (WLAN)", Ui.SKY, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showJoin();
            }
        });
        wide(c, "Spielregeln", Ui.PANEL_LIGHT, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                rulesBack = null;
                showRules();
            }
        });
        setContentView(page(c));
    }

    // ================================================================= Vorauswahl

    private Config loadConfig() {
        try {
            String s = prefs.getString("config", null);
            if (s != null) return Config.fromJson(new JSONObject(s));
        } catch (Exception ignored) {
        }
        return new Config();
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

    private void addNameField(final LinearLayout list, final List<EditText> fields, String value, boolean removable) {
        addNameField(list, fields, value, removable, -1);
    }

    /** bot: -1 = ohne Computer-Schalter, 0 = Mensch, 1/2 = Computer gemütlich/schlau. */
    private void addNameField(final LinearLayout list, final List<EditText> fields, String value, boolean removable, int bot) {
        final LinearLayout row = Ui.hbox(this);
        final EditText e = Ui.edit(this, value, fields.isEmpty() ? "Dein Name" : "Name Mitspieler " + (fields.size() + 1));
        final int[] level = {Math.max(0, bot)};
        e.setTag(level);
        row.addView(e, new LinearLayout.LayoutParams(0, -2, 1));
        if (bot >= 0) {
            final Button kind = Ui.smallButton(this, "", Ui.PANEL_LIGHT);
            final Runnable show = new Runnable() {
                @Override
                public void run() {
                    kind.setText(level[0] == 0 ? "👤 Mensch" : "🤖 " + Ai.LEVEL_NAME[level[0]]);
                    kind.setBackground(Ui.round(level[0] == 0 ? Ui.PANEL_LIGHT : Ui.PURPLE, Ui.dp(MainActivity.this, 10)));
                }
            };
            show.run();
            kind.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    level[0] = (level[0] + 1) % 3;
                    String n = e.getText().toString().trim();
                    if (level[0] > 0 && n.isEmpty()) e.setText("Computer");
                    show.run();
                }
            });
            row.addView(kind, Ui.margins(new LinearLayout.LayoutParams(Ui.dp(this, 170), -2), Ui.dp(this, 6), 0, 0, 0));
        }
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

    private void showSetup() {
        screen = "setup";
        final Config cfg = loadConfig();
        LinearLayout c = Ui.vbox(this);
        c.addView(Ui.text(this, "Neues Spiel – Vorauswahl", 28, Ui.GOLD, true));
        c.addView(Ui.spacer(this, 10));
        LinearLayout cols = Ui.hbox(this);
        cols.setGravity(Gravity.TOP);
        c.addView(cols, new LinearLayout.LayoutParams(-1, -2));

        LinearLayout left = Ui.panel(this);
        cols.addView(left, Ui.margins(new LinearLayout.LayoutParams(0, -2, 1), 0, 0, Ui.dp(this, 10), 0));
        left.addView(Ui.text(this, "Spieler an diesem Tablet", 19, Ui.GOLD, true));
        left.addView(Ui.text(this, "Mitspieler mit eigenem Tablet treten später über WLAN selbst bei.", 14, Ui.MUTED, false));
        final LinearLayout nameList = Ui.vbox(this);
        left.addView(nameList);
        final List<EditText> nameFields = new ArrayList<>();
        addNameField(nameList, nameFields, prefs.getString("name", ""), false);
        String extra = prefs.getString("extraNames", "");
        String extraBots = prefs.getString("extraBots", "");
        if (!extra.isEmpty()) {
            String[] en = extra.split("\n");
            for (int i = 0; i < en.length; i++) {
                int lv = i < extraBots.length() ? extraBots.charAt(i) - '0' : 0;
                addNameField(nameList, nameFields, en[i], true, Math.max(0, Math.min(2, lv)));
            }
        }
        LinearLayout addRow = Ui.hbox(this);
        Button add = Ui.smallButton(this, "+ Mitspieler hier", Ui.PANEL_LIGHT);
        add.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (nameFields.size() < Engine.MAX_PLAYERS) addNameField(nameList, nameFields, "", true, 0);
            }
        });
        addRow.addView(add, new LinearLayout.LayoutParams(0, -2, 1));
        Button addBot = Ui.smallButton(this, "+ 🤖 Computer", Ui.PURPLE);
        addBot.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (nameFields.size() >= Engine.MAX_PLAYERS) return;
                int n = 1;
                for (EditText e : nameFields) if (((int[]) e.getTag())[0] > 0) n++;
                addNameField(nameList, nameFields, "Computer " + n, true, 2);
            }
        });
        addRow.addView(addBot, Ui.margins(new LinearLayout.LayoutParams(0, -2, 1), Ui.dp(this, 6), 0, 0, 0));
        left.addView(addRow, Ui.margins(new LinearLayout.LayoutParams(-1, -2), 0, Ui.dp(this, 6), 0, 0));
        left.addView(Ui.text(this, "Tippe auf „👤 Mensch“, um einen Platz vom Computer spielen zu lassen (gemütlich oder schlau).", 14, Ui.MUTED, false));

        LinearLayout right = Ui.panel(this);
        cols.addView(right, new LinearLayout.LayoutParams(0, -2, 1));
        right.addView(Ui.text(this, "Spielregeln für diese Runde", 19, Ui.GOLD, true));
        LinearLayout row = Ui.hbox(this);
        row.addView(Ui.text(this, "Zielstädte je Spieler", 17, Ui.TEXT, false), new LinearLayout.LayoutParams(0, -2, 1));
        final int[] targets = {cfg.targets};
        final TextView val = Ui.text(this, String.valueOf(cfg.targets), 20, Ui.GOLD, true);
        val.setGravity(Gravity.CENTER);
        Button minus = Ui.smallButton(this, "−", Ui.PANEL_LIGHT);
        Button plus = Ui.smallButton(this, "+", Ui.PANEL_LIGHT);
        minus.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View x) {
                targets[0] = Math.max(3, targets[0] - 1);
                val.setText(String.valueOf(targets[0]));
            }
        });
        plus.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View x) {
                targets[0] = Math.min(8, targets[0] + 1);
                val.setText(String.valueOf(targets[0]));
            }
        });
        row.addView(minus);
        row.addView(val, new LinearLayout.LayoutParams(Ui.dp(this, 70), -2));
        row.addView(plus);
        right.addView(row, Ui.margins(new LinearLayout.LayoutParams(-1, -2), 0, Ui.dp(this, 6), 0, 0));
        right.addView(Ui.text(this, "Weniger Ziele = kürzeres Spiel (3 Ziele ≈ 15 Min., 5 Ziele ≈ 25 Min. bei 3 Spielern).", 14, Ui.MUTED, false));
        final CheckBox flights = check(right, "Flughäfen ✈: statt zu würfeln von Flughafen zu Flughafen fliegen", cfg.flights);
        final CheckBox six = check(right, "Bei einer 6 noch einmal würfeln", cfg.sixAgain);
        final CheckBox secret = check(right, "Zielkarten verdeckt (die anderen sehen nur, wie viele Ziele geschafft sind)", cfg.secret);
        final CheckBox quiz = check(right, "❓ Quizfrage an jeder Zielstadt (falsch = eine Runde aussetzen)", cfg.quiz);
        right.addView(Ui.spacer(this, 6));
        right.addView(Ui.text(this, "Spielende", 17, Ui.TEXT, true));
        final RadioGroup end = new RadioGroup(this);
        String[] ev = {"Weiterspielen, bis alle Plätze vergeben sind", "Sofort, wenn der Erste wieder zu Hause ist"};
        for (int i = 0; i < 2; i++) {
            RadioButton rb = new RadioButton(this);
            rb.setId(3000 + i);
            rb.setText(ev[i]);
            rb.setTextColor(Ui.TEXT);
            rb.setTextSize(16);
            rb.setButtonTintList(ColorStateList.valueOf(Ui.GOLD));
            end.addView(rb);
        }
        end.check(cfg.endAtFirst ? 3001 : 3000);
        right.addView(end);

        c.addView(Ui.spacer(this, 14));
        final Runnable read = new Runnable() {
            @Override
            public void run() {
                cfg.targets = targets[0];
                cfg.flights = flights.isChecked();
                cfg.sixAgain = six.isChecked();
                cfg.secret = secret.isChecked();
                cfg.quiz = quiz.isChecked();
                cfg.endAtFirst = end.getCheckedRadioButtonId() == 3001;
                try {
                    prefs.edit().putString("config", cfg.toJson().toString()).apply();
                } catch (Exception ignored) {
                }
            }
        };
        LinearLayout go = Ui.hbox(this);
        Button local = Ui.button(this, "Nur an diesem Tablet spielen", Ui.GREEN);
        local.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                List<Integer> bots = new ArrayList<>();
                List<String> names = names(nameFields, bots);
                if (names.size() < 2) {
                    onMessage("Bitte mindestens 2 Spieler eintragen (auch Computer zählen).");
                    return;
                }
                if (!bots.contains(0)) {
                    onMessage("Mindestens ein Mensch muss mitspielen.");
                    return;
                }
                read.run();
                openGame(cfg, names, bots, false);
            }
        });
        go.addView(local, new LinearLayout.LayoutParams(0, -2, 1));
        Button net = Ui.button(this, "Über WLAN mit mehreren Tablets", Ui.SKY);
        net.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                List<Integer> bots = new ArrayList<>();
                List<String> names = names(nameFields, bots);
                if (names.isEmpty() || bots.get(0) != 0) {
                    onMessage("Bitte gib deinen Namen ein.");
                    return;
                }
                read.run();
                openGame(cfg, names, bots, true);
            }
        });
        go.addView(net, Ui.margins(new LinearLayout.LayoutParams(0, -2, 1), Ui.dp(this, 10), 0, 0, 0));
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

    private List<String> names(List<EditText> fields, List<Integer> bots) {
        List<String> names = new ArrayList<>();
        StringBuilder lv = new StringBuilder();
        for (EditText e : fields) {
            String n = e.getText().toString().trim();
            if (!n.isEmpty() && !names.contains(n)) {
                names.add(n);
                int b = ((int[]) e.getTag())[0];
                bots.add(b);
                if (names.size() > 1) lv.append(b);
            }
        }
        if (!names.isEmpty()) {
            prefs.edit().putString("name", names.get(0))
                    .putString("extraNames", TextUtils.join("\n", names.subList(1, names.size())))
                    .putString("extraBots", lv.toString()).apply();
        }
        return names;
    }

    private void openGame(Config cfg, List<String> names, List<Integer> botList, boolean network) {
        int[] bots = new int[botList.size()];
        for (int i = 0; i < bots.length; i++) bots[i] = botList.get(i);
        demo = false;
        prefs.edit().remove("save").apply();
        try {
            session = GameSession.host(cfg, names, bots, network, device, poster);
        } catch (Exception e) {
            new AlertDialog.Builder(this).setTitle("Spiel konnte nicht eröffnet werden")
                    .setMessage("Der Netzwerk-Anschluss ist belegt. Bitte die App ganz schließen und neu starten.\n\n" + e.getMessage())
                    .setPositiveButton("OK", null).show();
            return;
        }
        session.setListener(this);
        if (network) {
            nsd.register("Städtereise von " + names.get(0), session.port());
            showLobby();
        } else {
            session.startGame();
            showGame();
        }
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
            left.addView(Ui.text(this, "1. Alle Tablets ins selbe WLAN.\n2. Städtereise-App öffnen → „Einem Spiel beitreten“.\n"
                    + "3. Dieses Spiel in der Liste antippen – oder diese Adresse eintippen:", 16, Ui.TEXT, false));
            TextView ipView = Ui.text(this, ip != null ? ip : "(kein WLAN gefunden!)", 34, Ui.GOLD, true);
            ipView.setGravity(Gravity.CENTER);
            left.addView(ipView, Ui.margins(new LinearLayout.LayoutParams(-1, -2), 0, Ui.dp(this, 10), 0, 0));
        } else {
            left.addView(Ui.text(this, "Verbunden mit " + session.hostAddress(), 17, Ui.TEXT, true));
            left.addView(Ui.text(this, "Der Gastgeber startet das Spiel, sobald alle da sind. Die Zielkarten erscheinen dann nur auf diesem Tablet. Spielen hier mehrere, tippt jeder an seinem Zug auf „Meine Ziele zeigen“.", 16, Ui.MUTED, false));
            if (!session.isConnected() && !TextUtils.isEmpty(session.status())) {
                left.addView(Ui.text(this, session.status(), 16, Ui.RED, true));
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
            left.addView(Ui.spacer(this, 12));
            left.addView(Ui.text(this, "Einstellungen", 17, Ui.GOLD, true));
            left.addView(Ui.text(this, Config.fromJson(lv.optJSONObject("config")).summary(), 15, Ui.TEXT, false));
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
                int bl = p.optInt("bot");
                LinearLayout prow = Ui.hbox(this);
                prow.addView(Ui.text(this, "● " + p.optString("name") + (bl > 0 ? "  🤖 Computer (" + Ai.LEVEL_NAME[bl] + ")"
                        : p.optBoolean("host") ? "  (Gastgeber-Tablet)" : ""), 18, Ui.TEXT, false), new LinearLayout.LayoutParams(0, -2, 1));
                if (session.isHost && (bl > 0 || (p.optBoolean("host") && i > 0))) {
                    final int idx = i;
                    Button x = Ui.smallButton(this, "✕", Ui.PANEL_LIGHT);
                    x.setOnClickListener(new View.OnClickListener() {
                        @Override
                        public void onClick(View v) {
                            session.removeLobbyPlayer(idx);
                        }
                    });
                    prow.addView(x);
                }
                right.addView(prow);
            }
        }
        if (count < 2) right.addView(Ui.text(this, "Mindestens 2 Spieler nötig.", 14, Ui.MUTED, false));
        if (session.isHost && count < Engine.MAX_PLAYERS) {
            final EditText extra = Ui.edit(this, "", "Weiterer Spieler an diesem Tablet");
            right.addView(extra, Ui.margins(new LinearLayout.LayoutParams(-1, -2), 0, Ui.dp(this, 10), 0, 0));
            Button add = Ui.smallButton(this, "+ hinzufügen", Ui.PANEL_LIGHT);
            add.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    String n = extra.getText().toString().trim();
                    if (!n.isEmpty()) session.addLocalPlayer(n);
                }
            });
            right.addView(add, Ui.margins(new LinearLayout.LayoutParams(-1, -2), 0, Ui.dp(this, 6), 0, 0));
            LinearLayout bots = Ui.hbox(this);
            for (int k = 1; k <= 2; k++) {
                final int level = k;
                Button b = Ui.smallButton(this, "+ 🤖 Computer " + Ai.LEVEL_NAME[k], Ui.PURPLE);
                b.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        session.addComputer(level);
                    }
                });
                bots.addView(b, Ui.margins(new LinearLayout.LayoutParams(0, -2, 1), k == 2 ? Ui.dp(this, 6) : 0, 0, 0, 0));
            }
            right.addView(bots, Ui.margins(new LinearLayout.LayoutParams(-1, -2), 0, Ui.dp(this, 6), 0, 0));
        }

        c.addView(Ui.spacer(this, 14));
        if (session.isHost) {
            Button start = Ui.button(this, "Spiel starten (" + count + " Spieler)", Ui.GREEN);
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
                leaveGame();
            }
        });
        c.addView(leave, Ui.margins(new LinearLayout.LayoutParams(-1, -2), 0, Ui.dp(this, 8), 0, 0));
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
        final LinearLayout nameList = Ui.vbox(this);
        left.addView(nameList);
        final List<EditText> nameFields = new ArrayList<>();
        addNameField(nameList, nameFields, prefs.getString("name", ""), false);
        String extra = prefs.getString("joinExtra", "");
        if (!extra.isEmpty()) for (String n : extra.split("\n")) addNameField(nameList, nameFields, n, true);
        Button addP = Ui.smallButton(this, "+ weiteren Spieler an diesem Tablet", Ui.PANEL_LIGHT);
        addP.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (nameFields.size() < Engine.MAX_PLAYERS - 1) addNameField(nameList, nameFields, "", true);
            }
        });
        left.addView(addP, Ui.margins(new LinearLayout.LayoutParams(-1, -2), 0, Ui.dp(this, 6), 0, 0));
        final Object name = new Object() {
            @Override
            public String toString() {
                List<String> ns = new ArrayList<>();
                for (EditText e : nameFields) {
                    String n = e.getText().toString().trim().replace("\n", " ");
                    if (!n.isEmpty() && !ns.contains(n)) ns.add(n);
                }
                return TextUtils.join("\n", ns);
            }
        };
        left.addView(Ui.spacer(this, 14));
        left.addView(Ui.text(this, "Adresse von Hand eingeben", 19, Ui.GOLD, true));
        left.addView(Ui.text(this, "Steht auf dem Gastgeber-Tablet, z. B. 192.168.178.23", 14, Ui.MUTED, false));
        final EditText ip = Ui.edit(this, prefs.getString("lastHost", ""), "z. B. 192.168.178.23");
        ip.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        left.addView(ip, Ui.margins(new LinearLayout.LayoutParams(-1, -2), 0, Ui.dp(this, 6), 0, 0));
        Button go = Ui.button(this, "Verbinden", Ui.GREEN);
        go.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                connectTo(ip.getText().toString().trim(), name.toString());
            }
        });
        left.addView(go, Ui.margins(new LinearLayout.LayoutParams(-1, -2), 0, Ui.dp(this, 8), 0, 0));
        final TextView status = Ui.text(this, "", 16, Ui.RED, true);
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
                            connectTo(g.getValue(), name.toString());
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
                    status.setTextColor(session.isConnected() ? Ui.MUTED : Ui.RED);
                }
            }
        };

        c.addView(Ui.spacer(this, 14));
        Button back = Ui.button(this, "Zurück", Ui.PANEL_LIGHT);
        back.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                onBackPressed();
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
        String first = name.contains("\n") ? name.substring(0, name.indexOf('\n')) : name;
        String rest = name.contains("\n") ? name.substring(name.indexOf('\n') + 1) : "";
        prefs.edit().putString("name", first).putString("joinExtra", rest)
                .putString("lastHost", address.replace(":" + Connection.PORT, "")).apply();
        if (session != null) session.close();
        demo = false;
        session = GameSession.join(address, name, device, poster);
        session.setListener(this);
    }

    // ================================================================= Spiel

    private void showGame() {
        nsd.stopDiscovery();
        screen = "game";
        lobbyRefresh = null;
        if (game == null) game = new GameScreen(this, session, this, demo);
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
        save();
        nsd.stopDiscovery();
        nsd.unregister();
        if (session != null) {
            session.setListener(null);
            session.close();
            session = null;
        }
        game = null;
        showStart();
    }

    @Override
    public void endGameForAll() {
        if (session != null && session.isHost) session.endGameNow();
    }
}
