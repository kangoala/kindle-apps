package de.bb6.europafracht.ui;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.graphics.Color;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

import de.bb6.europafracht.game.GameConfig;
import de.bb6.europafracht.game.MapData;
import de.bb6.europafracht.net.GameSession;

/** Der Spielbildschirm: links die Karte, rechts Würfel, Aufträge, Frachtbörse und Mitspieler. */
public class GameScreen {

    public interface Host {
        void showRules();

        void leaveGame();

        void endGameForAll();
    }

    private static final String[] DIE = {"", "⚀", "⚁", "⚂", "⚃", "⚄", "⚅"};

    private final Activity a;
    private final GameSession session;
    private final Host host;
    private final MapData map = MapData.get();
    private final Handler handler = new Handler(Looper.getMainLooper());

    public final FrameLayout root;
    private final MapView mapView;
    private final LinearLayout side;
    private final FrameLayout overlay;
    private final LinearLayout connBar;
    private final TextView connText;

    private JSONObject view;
    private int revealedFor = -1;
    private int lastNoticeSeq = -1;
    private int selectedContract = -1;
    private boolean overShown = false;
    private View banner;
    private final Runnable hideBanner = new Runnable() {
        @Override
        public void run() {
            removeBanner();
        }
    };

    public GameScreen(Activity act, GameSession s, Host h) {
        a = act;
        session = s;
        host = h;
        root = new FrameLayout(a);
        root.setBackgroundColor(Ui.BG);
        LinearLayout main = Ui.hbox(a);
        main.setGravity(Gravity.TOP);
        root.addView(main, new FrameLayout.LayoutParams(-1, -1));

        FrameLayout mapFrame = new FrameLayout(a);
        mapView = new MapView(a);
        mapView.setRelief(a.getSharedPreferences("europafracht", android.content.Context.MODE_PRIVATE).getBoolean("relief", true));
        mapView.setAutoZoom(a.getSharedPreferences("europafracht", android.content.Context.MODE_PRIVATE).getBoolean("zoom", true));
        mapView.setListener(new MapView.Listener() {
            @Override
            public void onNodeTapped(int node) {
                moveTo(node);
            }
        });
        mapFrame.addView(mapView, new FrameLayout.LayoutParams(-1, -1));
        overlay = new FrameLayout(a);
        mapFrame.addView(overlay, new FrameLayout.LayoutParams(-1, -1));
        main.addView(mapFrame, new LinearLayout.LayoutParams(0, -1, 1));

        LinearLayout right = Ui.vbox(a);
        right.setBackgroundColor(Ui.BG);
        connBar = Ui.hbox(a);
        connBar.setBackgroundColor(Ui.RISK);
        connBar.setPadding(dp(8), dp(4), dp(8), dp(4));
        connText = Ui.text(a, "", 14, Color.WHITE, true);
        connBar.addView(connText, new LinearLayout.LayoutParams(0, -2, 1));
        Button re = Ui.smallButton(a, "Neu verbinden", Ui.GOLD);
        re.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                session.connect();
            }
        });
        connBar.addView(re);
        connBar.setVisibility(View.GONE);
        right.addView(connBar, new LinearLayout.LayoutParams(-1, -2));
        ScrollView sv = new ScrollView(a);
        side = Ui.vbox(a);
        side.setPadding(dp(8), dp(6), dp(8), dp(10));
        sv.addView(side);
        right.addView(sv, new LinearLayout.LayoutParams(-1, 0, 1));
        main.addView(right, new LinearLayout.LayoutParams(dp(390), -1));
    }

    private int dp(float v) {
        return Ui.dp(a, v);
    }

    public void dispose() {
        handler.removeCallbacksAndMessages(null);
    }

    // ================================================================= Hilfen

    private List<Integer> mine() {
        List<Integer> l = new ArrayList<>();
        JSONArray m = view.optJSONArray("mine");
        if (m != null) for (int i = 0; i < m.length(); i++) l.add(m.optInt(i));
        return l;
    }

    private JSONObject playerById(int id) {
        JSONArray ps = view.optJSONArray("players");
        for (int i = 0; ps != null && i < ps.length(); i++) if (ps.optJSONObject(i).optInt("id") == id) return ps.optJSONObject(i);
        return null;
    }

    private boolean myTurn() {
        return mine().contains(view.optInt("current")) && !"OVER".equals(view.optString("phase"));
    }

    /** Spieler, dessen Aufträge dieses Tablet gerade zeigen darf (-1 = keiner). */
    private int focusPlayer() {
        List<Integer> m = mine();
        if (m.isEmpty()) return -1;
        int cur = view.optInt("current");
        boolean secret = GameConfig.fromJson(view.optJSONObject("config")).secret;
        if (m.contains(cur)) {
            if (m.size() > 1 && secret && revealedFor != cur) return -1;
            return cur;
        }
        if (m.size() == 1) return m.get(0);
        return secret ? -1 : m.get(0);
    }

    private JSONObject act(String what) {
        JSONObject o = new JSONObject();
        try {
            o.put("pid", view.optInt("current"));
            o.put("a", what);
        } catch (JSONException ignored) {
        }
        return o;
    }

    private void send(JSONObject o) {
        session.act(o);
    }

    private void moveTo(int node) {
        if (view == null || !myTurn() || !"MOVE".equals(view.optString("phase"))) return;
        JSONObject o = act("move");
        try {
            o.put("node", node);
        } catch (JSONException ignored) {
        }
        send(o);
    }

    // ================================================================= Aktualisieren

    public void update() {
        view = session.view();
        if (view == null) return;
        try {
            render();
        } catch (JSONException ignored) {
        }
    }

    private void render() throws JSONException {
        GameConfig cfg = GameConfig.fromJson(view.optJSONObject("config"));
        String phase = view.optString("phase");
        int current = view.optInt("current");
        JSONObject cur = playerById(current);
        String curName = cur != null ? cur.optString("name") : "?";
        boolean myTurn = myTurn();
        List<Integer> mine = mine();
        boolean over = "OVER".equals(phase);

        connBar.setVisibility(!session.isHost && !session.isConnected() ? View.VISIBLE : View.GONE);
        if (!session.isHost) connText.setText(TextUtils.isEmpty(session.status()) ? "Keine Verbindung" : session.status());

        // Tablet weitergeben
        if (myTurn && mine.size() > 1 && cfg.secret && revealedFor != current && revealedFor != -2) showPassCover(curName, current);
        if (myTurn && mine.size() > 1 && cfg.secret && revealedFor == -2) {
            // Abdeckung liegt schon
        }

        int focus = focusPlayer();
        mapView.setState(view, focus, myTurn && "MOVE".equals(phase) && (focus == current || !cfg.secret || mine.size() == 1));
        side.removeAllViews();

        // ---- Kopf
        LinearLayout head = Ui.hbox(a);
        String roundText = "Runde " + view.optInt("round") + (cfg.rounds > 0 ? " von " + cfg.rounds : "");
        head.addView(Ui.text(a, roundText, 15, Ui.MUTED, true), new LinearLayout.LayoutParams(0, -2, 1));
        Button rules = Ui.smallButton(a, "Regeln", Ui.PANEL_LIGHT);
        rules.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                host.showRules();
            }
        });
        head.addView(rules);
        Button menu = Ui.smallButton(a, "Menü", Ui.PANEL_LIGHT);
        menu.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showMenu();
            }
        });
        head.addView(menu, Ui.margins(new LinearLayout.LayoutParams(-2, -2), dp(6), 0, 0, 0));
        side.addView(head);
        if (cfg.target > 0) side.addView(Ui.text(a, "Ziel: " + GameConfig.money(cfg.target), 13, Ui.MUTED, false));

        // ---- Zug
        LinearLayout turn = Ui.panel(a);
        turn.setBackground(Ui.roundStroke(Ui.PANEL, dp(14), dp(3), over ? Ui.GOLD : Ui.playerColor(current)));
        side.addView(turn, Ui.margins(new LinearLayout.LayoutParams(-1, -2), 0, dp(6), 0, 0));
        if (over) {
            turn.addView(Ui.text(a, "🏁 Spiel vorbei", 22, Ui.GOLD, true));
            Button res = Ui.button(a, "Ergebnis zeigen", Ui.GOLD);
            res.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    showGameOver();
                }
            });
            turn.addView(res, Ui.margins(new LinearLayout.LayoutParams(-1, -2), 0, dp(8), 0, 0));
        } else {
            String who = myTurn ? (mine.size() > 1 ? curName + ", du bist dran!" : "Du bist dran!") : curName + " ist am Zug";
            turn.addView(Ui.text(a, who, 21, myTurn ? Ui.GOLD : Ui.TEXT, true));
            if (cur != null) turn.addView(Ui.text(a, "🚚 " + map.placeName(cur.optInt("pos")), 15, Ui.MUTED, false));
            if (myTurn) renderActions(turn, phase, cur, cfg, focus == current || !cfg.secret || mine.size() == 1);
            else turn.addView(Ui.text(a, cur != null && cur.optBoolean("bot") ? "Der Computer überlegt …" : "Bitte warten …", 15, Ui.MUTED, false));
        }

        // ---- eigene Aufträge
        renderContracts(focus, myTurn && !"MOVE".equals(phase) && !over && focus == current, cfg);

        // ---- Frachtbörse
        renderMarket(myTurn && !"MOVE".equals(phase) && !over && (focus == current || !cfg.secret || mine.size() == 1), focus >= 0 ? playerById(focus) : null, cfg);

        // ---- Mitspieler
        renderPlayers(current, cfg);

        // ---- Protokoll
        LinearLayout lg = Ui.panel(a);
        lg.addView(Ui.text(a, "Was zuletzt passiert ist", 15, Ui.GOLD, true));
        JSONArray log = view.optJSONArray("log");
        for (int i = Math.max(0, log.length() - 8); i < log.length(); i++) {
            lg.addView(Ui.text(a, log.optString(i), 13, Ui.TEXT, false));
        }
        side.addView(lg, Ui.margins(new LinearLayout.LayoutParams(-1, -2), 0, dp(8), 0, 0));

        // ---- Hinweise (Lieferung, Ereigniskarte)
        JSONArray nt = view.optJSONArray("notices");
        int maxSeq = lastNoticeSeq;
        for (int i = 0; nt != null && i < nt.length(); i++) {
            JSONObject n = nt.optJSONObject(i);
            int sq = n.optInt("seq");
            if (sq > lastNoticeSeq && lastNoticeSeq >= 0 && !"over".equals(n.optString("kind"))) showBanner(n);
            maxSeq = Math.max(maxSeq, sq);
        }
        lastNoticeSeq = Math.max(maxSeq, 0);

        if (over && !overShown) {
            overShown = true;
            showGameOver();
        }
    }

    /** Knopf „Anhänger kaufen“, wenn erlaubt und noch keiner da ist. */
    private void addTrailerButton(LinearLayout box, JSONObject cur, final GameConfig cfg) {
        if (cfg.trailerPrice <= 0 || cur == null || cur.optBoolean("trailer")) return;
        boolean money = cur.optInt("cash") >= cfg.trailerPrice;
        String extra = cfg.tons ? "+" + cfg.trailerTons + " t" : "+1 Ladung";
        Button b = Ui.smallButton(a, "🚛 Anhänger kaufen (" + extra + ", " + GameConfig.money(cfg.trailerPrice) + ")", money ? Ui.PANEL_LIGHT : Ui.PANEL);
        b.setEnabled(money);
        b.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                new AlertDialog.Builder(a).setTitle("Anhänger kaufen?")
                        .setMessage("Der Anhänger kostet " + GameConfig.money(cfg.trailerPrice) + ". Danach passen " + cfg.capacityText(true)
                                + " auf deinen Lkw statt " + cfg.capacityText(false) + ".")
                        .setPositiveButton("Ja, kaufen", new DialogInterface.OnClickListener() {
                            @Override
                            public void onClick(DialogInterface d, int w) {
                                send(act("trailer"));
                            }
                        }).setNegativeButton("Nein", null).show();
            }
        });
        box.addView(b, Ui.margins(new LinearLayout.LayoutParams(-1, -2), 0, dp(6), 0, 0));
    }

    private void renderActions(LinearLayout box, String phase, JSONObject cur, GameConfig cfg, boolean visible) throws JSONException {
        if (!visible) return;
        if ("START".equals(phase)) {
            box.addView(Ui.text(a, "Du kannst erst Aufträge aus der Frachtbörse annehmen und dann würfeln.", 14, Ui.MUTED, false));
            Button roll = Ui.button(a, "🎲 Würfeln", Ui.UP);
            roll.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    send(act("roll"));
                }
            });
            box.addView(roll, Ui.margins(new LinearLayout.LayoutParams(-1, -2), 0, dp(8), 0, 0));
            addTrailerButton(box, cur, cfg);
        } else if ("MOVE".equals(phase)) {
            final int die = view.optInt("die");
            LinearLayout row = Ui.hbox(a);
            TextView dieView = Ui.text(a, DIE[Math.max(0, Math.min(6, die))], 48, Ui.TEXT, false);
            row.addView(dieView);
            row.addView(Ui.text(a, "  Gewürfelt: " + die + "\n  Fahre bis zu " + die + (die == 1 ? " Feld." : " Felder."), 16, Ui.TEXT, true));
            box.addView(row);
            box.addView(Ui.text(a, "Tippe auf ein grün markiertes Feld auf der Karte – oder wähle hier:", 14, Ui.MUTED, false));
            final int pos = cur.optInt("pos");
            int[] dist = map.distances(pos);
            // Richtung eigener Ziele
            JSONArray cs = cur.optJSONArray("contracts");
            List<Integer> goals = new ArrayList<>();
            List<String> goalText = new ArrayList<>();
            int curLoad = cur.optInt("load"), curCap = cur.optInt("capacity", cfg.capacity);
            for (int i = 0; cs != null && i < cs.length(); i++) {
                JSONObject c = cs.optJSONObject(i);
                boolean loaded = c.optInt("state") == 2;
                if (!loaded && curLoad + (cfg.tons ? c.optInt("amount") : 1) > curCap) continue;
                int g = loaded ? c.optInt("to") : c.optInt("from");
                if (g == pos || goals.contains(g)) continue;
                goals.add(g);
                goalText.add(c.optString("emoji") + (loaded ? " abliefern" : " abholen"));
            }
            for (int i = 0; i < goals.size(); i++) {
                final int g = goals.get(i);
                int[] path = map.path(pos, g);
                final int target = path[Math.min(die, path.length - 1)];
                boolean arrives = target == g;
                String label = (arrives ? "Nach " : "Richtung ") + MapData.CITY[g] + " (" + goalText.get(i) + ")"
                        + (arrives ? " – " + dist[g] + " Felder" : "");
                Button b = Ui.button(a, label, arrives ? Ui.UP : Ui.PANEL_LIGHT);
                b.setTextSize(15);
                b.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        moveTo(target);
                    }
                });
                box.addView(b, Ui.margins(new LinearLayout.LayoutParams(-1, -2), 0, dp(6), 0, 0));
            }
            // erreichbare Städte
            List<Integer> cities = new ArrayList<>();
            for (int c = 0; c < MapData.CITY.length; c++) if (dist[c] <= die && c != pos && !goals.contains(c)) cities.add(c);
            if (!cities.isEmpty()) {
                box.addView(Ui.text(a, "Erreichbare Städte:", 14, Ui.MUTED, false), Ui.margins(new LinearLayout.LayoutParams(-1, -2), 0, dp(6), 0, 0));
                LinearLayout flow = Ui.vbox(a);
                LinearLayout line = null;
                for (int k = 0; k < cities.size(); k++) {
                    if (k % 2 == 0) {
                        line = Ui.hbox(a);
                        flow.addView(line, Ui.margins(new LinearLayout.LayoutParams(-1, -2), 0, dp(4), 0, 0));
                    }
                    final int c = cities.get(k);
                    Button b = Ui.smallButton(a, MapData.CITY[c] + " (" + dist[c] + ")", Ui.PANEL_LIGHT);
                    b.setOnClickListener(new View.OnClickListener() {
                        @Override
                        public void onClick(View v) {
                            moveTo(c);
                        }
                    });
                    line.addView(b, Ui.margins(new LinearLayout.LayoutParams(0, -2, 1), k % 2 == 0 ? 0 : dp(4), 0, 0, 0));
                }
                if (cities.size() % 2 == 1) line.addView(new View(a), new LinearLayout.LayoutParams(0, 1, 1));
                box.addView(flow);
            }
            Button stay = Ui.smallButton(a, "Stehen bleiben", Ui.PANEL_LIGHT);
            stay.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    moveTo(pos);
                }
            });
            box.addView(stay, Ui.margins(new LinearLayout.LayoutParams(-1, -2), 0, dp(6), 0, 0));
        } else if ("DONE".equals(phase)) {
            box.addView(Ui.text(a, "Gefahren. Du kannst noch Aufträge annehmen – dann den Zug beenden.", 14, Ui.MUTED, false));
            Button end = Ui.button(a, "Zug beenden ✓", Ui.GOLD);
            end.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    send(act("end"));
                }
            });
            box.addView(end, Ui.margins(new LinearLayout.LayoutParams(-1, -2), 0, dp(8), 0, 0));
            addTrailerButton(box, cur, cfg);
        }
    }

    private View contractCard(final JSONObject c, String status, int statusColor) {
        LinearLayout card = Ui.vbox(a);
        boolean sel = c.optInt("id") == selectedContract;
        card.setBackground(Ui.roundStroke(Ui.PANEL_LIGHT, dp(10), dp(sel ? 3 : 1), sel ? Ui.GOLD : Ui.MUTED));
        card.setPadding(dp(10), dp(6), dp(10), dp(6));
        LinearLayout top = Ui.hbox(a);
        String amt = GameConfig.fromJson(view.optJSONObject("config")).tons ? "  ·  " + c.optInt("amount") + " t" : "";
        top.addView(Ui.text(a, c.optString("emoji") + " " + c.optString("cargo") + amt, 17, Ui.TEXT, true), new LinearLayout.LayoutParams(0, -2, 1));
        top.addView(Ui.text(a, GameConfig.money(c.optInt("pay")), 17, Ui.UP, true));
        card.addView(top);
        int from = c.optInt("from"), to = c.optInt("to");
        card.addView(Ui.text(a, MapData.CITY[from] + "  ➜  " + MapData.CITY[to] + "   (" + map.cityDist[from][to] + " Felder)", 15, Ui.TEXT, false));
        if (status != null) card.addView(Ui.text(a, status, 14, statusColor, true));
        card.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (selectedContract == c.optInt("id")) {
                    selectedContract = -1;
                    mapView.highlight(-1, -1, null);
                } else {
                    selectedContract = c.optInt("id");
                    mapView.highlight(c.optInt("from"), c.optInt("to"), c.optString("emoji"));
                }
                update();
            }
        });
        return card;
    }

    private void renderContracts(int focus, boolean canDrop, GameConfig cfg) {
        LinearLayout box = Ui.panel(a);
        side.addView(box, Ui.margins(new LinearLayout.LayoutParams(-1, -2), 0, dp(8), 0, 0));
        JSONObject p = focus >= 0 ? playerById(focus) : null;
        if (p == null) {
            box.addView(Ui.text(a, "Aufträge", 17, Ui.GOLD, true));
            box.addView(Ui.text(a, mine().isEmpty() ? "Du schaust nur zu." :
                    "Die Aufträge werden gezeigt, sobald ein Spieler dieses Tablets am Zug ist.", 14, Ui.MUTED, false));
            return;
        }
        JSONArray cs = p.optJSONArray("contracts");
        int n = cs != null ? cs.length() : 0;
        String title = (mine().size() > 1 ? "Aufträge von " + p.optString("name") : "Meine Aufträge") + " (" + n + " / " + cfg.maxContracts + ")";
        box.addView(Ui.text(a, title, 17, Ui.GOLD, true));
        String truck = (p.optBoolean("trailer") ? "🚚🚛 Ladung mit Anhänger: " : "🚚 Ladung: ") + p.optInt("load") + " / " + p.optInt("capacity", cfg.capacity)
                + (cfg.tons ? " t" : "");
        if (p.optBoolean("bonus")) truck += "   ⭐ nächste Lieferung +50 %";
        if (p.optBoolean("half")) truck += "   ⚠ nächste Lieferung nur halb";
        box.addView(Ui.text(a, truck, 14, Ui.MUTED, false));
        if (n == 0) box.addView(Ui.text(a, "Keine Aufträge. Nimm einen aus der Frachtbörse!", 14, Ui.TEXT, false));
        for (int i = 0; i < n; i++) {
            final JSONObject c = cs.optJSONObject(i);
            boolean loaded = c.optInt("state") == 2;
            boolean fitsNow = p.optInt("load") + (cfg.tons ? c.optInt("amount") : 1) <= p.optInt("capacity", cfg.capacity);
            boolean fitsEver = !cfg.tons || c.optInt("amount") <= p.optInt("capacity", cfg.capacity);
            String status = loaded ? "✓ geladen – nach " + MapData.CITY[c.optInt("to")] + " bringen"
                    : "wartet in " + MapData.CITY[c.optInt("from")] + " auf Abholung"
                    + (!fitsEver ? " – zu schwer, nur mit Anhänger!" : !fitsNow ? " – passt gerade nicht drauf, erst abliefern" : "");
            View card = contractCard(c, status, loaded ? Ui.UP : fitsNow ? Ui.GOLD : Ui.DOWN);
            box.addView(card, Ui.margins(new LinearLayout.LayoutParams(-1, -2), 0, dp(6), 0, 0));
            if (canDrop && c.optInt("id") == selectedContract) {
                final int fee = Math.max(100, (c.optInt("pay") / 5 / 50) * 50);
                Button drop = Ui.smallButton(a, "Auftrag zurückgeben (Strafe " + GameConfig.money(fee) + ")", Ui.RISK);
                drop.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        new AlertDialog.Builder(a).setTitle("Auftrag zurückgeben?")
                                .setMessage(c.optString("emoji") + " " + c.optString("cargo") + " wird zurückgegeben. Das kostet " + GameConfig.money(fee) + " Vertragsstrafe.")
                                .setPositiveButton("Ja, zurückgeben", new DialogInterface.OnClickListener() {
                                    @Override
                                    public void onClick(DialogInterface d, int w) {
                                        JSONObject o = act("drop");
                                        try {
                                            o.put("contract", c.optInt("id"));
                                        } catch (JSONException ignored) {
                                        }
                                        selectedContract = -1;
                                        mapView.highlight(-1, -1, null);
                                        send(o);
                                    }
                                }).setNegativeButton("Nein", null).show();
                    }
                });
                box.addView(drop, Ui.margins(new LinearLayout.LayoutParams(-1, -2), 0, dp(4), 0, 0));
            }
        }
        if (n > 0) box.addView(Ui.text(a, "Tipp: Auftrag antippen zeigt die Strecke auf der Karte.", 12, Ui.MUTED, false));
    }

    private void renderMarket(boolean canTake, JSONObject me, GameConfig cfg) {
        LinearLayout box = Ui.panel(a);
        side.addView(box, Ui.margins(new LinearLayout.LayoutParams(-1, -2), 0, dp(8), 0, 0));
        box.addView(Ui.text(a, "Frachtbörse (für alle)", 17, Ui.GOLD, true));
        boolean room = me != null && me.optInt("count") < cfg.maxContracts;
        JSONArray mk = view.optJSONArray("market");
        int pos = me != null ? me.optInt("pos") : -1;
        int[] dist = pos >= 0 ? map.distances(pos) : null;
        for (int i = 0; mk != null && i < mk.length(); i++) {
            final JSONObject c = mk.optJSONObject(i);
            String st = dist != null ? "Abholung " + dist[c.optInt("from")] + " Felder von dir entfernt" : null;
            box.addView(contractCard(c, st, Ui.MUTED), Ui.margins(new LinearLayout.LayoutParams(-1, -2), 0, dp(6), 0, 0));
            if (canTake) {
                boolean heavy = cfg.tons && me != null && c.optInt("amount") > me.optInt("capacity", cfg.truckTons);
                String label = heavy ? "Zu schwer für deinen Lkw (" + me.optInt("capacity") + " t)" + (cfg.trailerPrice > 0 && !me.optBoolean("trailer") ? " – mit Anhänger ginge es" : "")
                        : room ? "Annehmen" : "Kein Platz – erst einen Auftrag erledigen";
                boolean ok = room && !heavy;
                Button take = Ui.smallButton(a, label, ok ? Ui.UP : Ui.PANEL_LIGHT);
                take.setEnabled(ok);
                take.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        JSONObject o = act("take");
                        try {
                            o.put("contract", c.optInt("id"));
                        } catch (JSONException ignored) {
                        }
                        send(o);
                    }
                });
                box.addView(take, Ui.margins(new LinearLayout.LayoutParams(-1, -2), 0, dp(3), 0, 0));
            }
        }
    }

    private void renderPlayers(int current, GameConfig cfg) {
        LinearLayout box = Ui.panel(a);
        side.addView(box, Ui.margins(new LinearLayout.LayoutParams(-1, -2), 0, dp(8), 0, 0));
        box.addView(Ui.text(a, "Spieler", 17, Ui.GOLD, true));
        JSONArray ps = view.optJSONArray("players");
        for (int i = 0; ps != null && i < ps.length(); i++) {
            JSONObject p = ps.optJSONObject(i);
            int id = p.optInt("id");
            LinearLayout row = Ui.hbox(a);
            View dot = new View(a);
            dot.setBackground(Ui.round(Ui.playerColor(id), dp(4)));
            row.addView(dot, new LinearLayout.LayoutParams(dp(16), dp(16)));
            String name = (id == current ? "▶ " : "") + p.optString("name") + (p.optBoolean("connected", true) ? "" : " (getrennt)");
            row.addView(Ui.text(a, "  " + name, 16, id == current ? Ui.GOLD : Ui.TEXT, true), new LinearLayout.LayoutParams(0, -2, 1));
            row.addView(Ui.text(a, GameConfig.money(p.optInt("cash")), 16, p.optInt("cash") < 0 ? Ui.DOWN : Ui.TEXT, true));
            box.addView(row, Ui.margins(new LinearLayout.LayoutParams(-1, -2), 0, dp(6), 0, 0));
            String info = "     " + map.placeName(p.optInt("pos")) + " · " + p.optInt("count") + " Aufträge, " + (cfg.tons ? p.optInt("load") + " / " + p.optInt("capacity") + " t" : p.optInt("loaded") + " geladen")
                    + (p.optBoolean("trailer") ? " (mit Anhänger)" : "") + " · "
                    + p.optInt("delivered") + " geliefert" + (p.optInt("skip") > 0 ? " · setzt aus" : "");
            box.addView(Ui.text(a, info, 13, Ui.MUTED, false));
        }
    }

    // ================================================================= Einblendungen

    private void showBanner(JSONObject n) {
        removeBanner();
        int pid = n.optInt("pid");
        JSONObject p = playerById(pid);
        boolean deliver = "deliver".equals(n.optString("kind"));
        LinearLayout box = Ui.panel(a);
        box.setBackground(Ui.roundStroke(deliver ? Color.parseColor("#1F4D33") : Color.parseColor("#4D3A12"), dp(16), dp(3), Ui.playerColor(pid)));
        String who = p != null ? p.optString("name") + ": " : "";
        box.addView(Ui.text(a, (deliver ? "💰 " : "trailer".equals(n.optString("kind")) ? "🚛 " : "🃏 Ereigniskarte – ") + who + n.optString("title"), 21, Ui.GOLD, true));
        box.addView(Ui.text(a, n.optString("text"), 17, Ui.TEXT, false));
        TextView ok = Ui.text(a, "(antippen zum Schließen)", 12, Ui.MUTED, false);
        box.addView(ok);
        box.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                removeBanner();
            }
        });
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(dp(440), -2, Gravity.CENTER_HORIZONTAL | Gravity.TOP);
        lp.topMargin = dp(40);
        overlay.addView(box, lp);
        banner = box;
        box.setAlpha(0f);
        box.animate().alpha(1f).setDuration(250).start();
        handler.removeCallbacks(hideBanner);
        handler.postDelayed(hideBanner, 6000);
    }

    private void removeBanner() {
        if (banner != null) {
            overlay.removeView(banner);
            banner = null;
        }
    }

    private void showPassCover(String name, final int playerId) {
        final LinearLayout cover = Ui.vbox(a);
        cover.setBackgroundColor(Ui.BG);
        cover.setGravity(Gravity.CENTER);
        cover.setClickable(true);
        TextView t0 = Ui.text(a, "Tablet weitergeben", 18, Ui.MUTED, false);
        t0.setGravity(Gravity.CENTER);
        cover.addView(t0);
        TextView t = Ui.text(a, "🚚 " + name + " ist am Zug", 34, Ui.playerColor(playerId), true);
        t.setGravity(Gravity.CENTER);
        cover.addView(t);
        TextView t2 = Ui.text(a, "Die anderen bitte nicht auf die Aufträge schauen 🙂", 16, Ui.TEXT, false);
        t2.setGravity(Gravity.CENTER);
        cover.addView(t2);
        Button show = Ui.button(a, "Ich bin " + name + " – los geht's", Ui.UP);
        show.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                revealedFor = playerId;
                root.removeView(cover);
                update();
            }
        });
        cover.addView(show, Ui.margins(new LinearLayout.LayoutParams(dp(380), -2), 0, dp(24), 0, 0));
        for (int i = root.getChildCount() - 1; i >= 0; i--) {
            if ("cover".equals(root.getChildAt(i).getTag())) root.removeViewAt(i);
        }
        cover.setTag("cover");
        root.addView(cover, new FrameLayout.LayoutParams(-1, -1));
        revealedFor = -2;
    }

    private void showGameOver() {
        removeBanner();
        final FrameLayout box = new FrameLayout(a);
        box.setBackgroundColor(Color.argb(235, 20, 35, 31));
        box.setClickable(true);
        ScrollView sv = new ScrollView(a);
        LinearLayout panel = Ui.panel(a);
        sv.addView(panel);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(dp(720), -2, Gravity.CENTER);
        box.addView(sv, lp);
        panel.addView(Ui.text(a, "🏆 Spielende", 30, Ui.GOLD, true));
        panel.addView(Ui.text(a, "Es gewinnt, wer am meisten Geld hat.", 15, Ui.MUTED, false));
        List<JSONObject> ps = new ArrayList<>();
        JSONArray arr = view.optJSONArray("players");
        for (int i = 0; i < arr.length(); i++) ps.add(arr.optJSONObject(i));
        Collections.sort(ps, new Comparator<JSONObject>() {
            @Override
            public int compare(JSONObject x, JSONObject y) {
                return y.optInt("cash") - x.optInt("cash");
            }
        });
        String[] medal = {"🥇", "🥈", "🥉"};
        for (int i = 0; i < ps.size(); i++) {
            JSONObject p = ps.get(i);
            LinearLayout row = Ui.hbox(a);
            row.addView(Ui.text(a, (i < 3 ? medal[i] : (i + 1) + ".") + " " + p.optString("name"), 22, Ui.playerColor(p.optInt("id")), true), new LinearLayout.LayoutParams(0, -2, 1));
            row.addView(Ui.text(a, GameConfig.money(p.optInt("cash")), 22, Ui.TEXT, true));
            panel.addView(row, Ui.margins(new LinearLayout.LayoutParams(-1, -2), 0, dp(10), 0, 0));
            String s = "      " + p.optInt("delivered") + " Lieferungen · eingenommen " + GameConfig.money(p.optInt("earned"))
                    + " · Kosten " + GameConfig.money(p.optInt("costs")) + " · " + p.optInt("steps") + " Felder gefahren";
            JSONArray cs = p.optJSONArray("contracts");
            if (cs != null && cs.length() > 0) {
                StringBuilder open = new StringBuilder();
                for (int k = 0; k < cs.length(); k++) {
                    JSONObject c = cs.optJSONObject(k);
                    open.append(k > 0 ? ", " : "").append(c.optString("emoji")).append(" ").append(MapData.CITY[c.optInt("from")])
                            .append("→").append(MapData.CITY[c.optInt("to")]);
                }
                s += "\n      offen: " + open;
            }
            panel.addView(Ui.text(a, s, 14, Ui.MUTED, false));
        }
        LinearLayout btns = Ui.hbox(a);
        Button close = Ui.button(a, "Karte ansehen", Ui.PANEL_LIGHT);
        close.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                root.removeView(box);
            }
        });
        btns.addView(close, new LinearLayout.LayoutParams(0, -2, 1));
        Button again = Ui.button(a, "Zum Startbildschirm", Ui.GOLD);
        again.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                host.leaveGame();
            }
        });
        btns.addView(again, Ui.margins(new LinearLayout.LayoutParams(0, -2, 1), dp(8), 0, 0, 0));
        panel.addView(btns, Ui.margins(new LinearLayout.LayoutParams(-1, -2), 0, dp(16), 0, 0));
        root.addView(box, new FrameLayout.LayoutParams(-1, -1));
    }

    private void showMenu() {
        List<String> items = new ArrayList<>();
        items.add("Spielregeln");
        items.add("Spiel verlassen");
        items.add(mapView.relief() ? "Kartenbild: schlicht (ohne Höhen)" : "Kartenbild: mit Höhen (Relief)");
        items.add(mapView.autoZoom() ? "Beim Fahren nicht mehr hineinzoomen" : "Beim Fahren hineinzoomen");
        if (session.isHost && !"OVER".equals(view.optString("phase"))) items.add("Spiel jetzt für alle beenden");
        final String[] arr = items.toArray(new String[0]);
        new AlertDialog.Builder(a).setTitle("Menü").setItems(arr, new DialogInterface.OnClickListener() {
            @Override
            public void onClick(DialogInterface d, int w) {
                if (w == 0) host.showRules();
                else if (w == 1) confirmLeave();
                else if (w == 2) {
                    boolean on = !mapView.relief();
                    mapView.setRelief(on);
                    a.getSharedPreferences("europafracht", android.content.Context.MODE_PRIVATE).edit().putBoolean("relief", on).apply();
                } else if (w == 3) {
                    boolean on = !mapView.autoZoom();
                    mapView.setAutoZoom(on);
                    a.getSharedPreferences("europafracht", android.content.Context.MODE_PRIVATE).edit().putBoolean("zoom", on).apply();
                }
                else {
                    new AlertDialog.Builder(a).setTitle("Spiel beenden?")
                            .setMessage("Das Spiel wird für alle sofort beendet und ausgewertet.")
                            .setPositiveButton("Ja, beenden", new DialogInterface.OnClickListener() {
                                @Override
                                public void onClick(DialogInterface d2, int w2) {
                                    host.endGameForAll();
                                }
                            }).setNegativeButton("Abbrechen", null).show();
                }
            }
        }).show();
    }

    public void confirmLeave() {
        String msg = session.isHost
                ? "Du bist der Gastgeber. Wenn du gehst, endet das Spiel auch für alle anderen Tablets."
                : "Du verlässt das Spiel. Du kannst später über „Einem Spiel beitreten“ wieder einsteigen.";
        new AlertDialog.Builder(a).setTitle("Spiel verlassen?").setMessage(msg)
                .setPositiveButton("Verlassen", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int w) {
                        host.leaveGame();
                    }
                }).setNegativeButton("Weiterspielen", null).show();
    }
}
