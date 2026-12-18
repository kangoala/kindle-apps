package de.bb6.boersenspiel.ui;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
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

import de.bb6.boersenspiel.net.GameSession;

/** Der Spielbildschirm: Spielbrett, Mitspieler, eigene Handkarten und Aktionen. */
public class GameScreen {

    public interface Host {
        void showRules();

        void leaveGame();

        void endGameForAll();
    }

    private final Activity a;
    private final GameSession session;
    private final Host host;
    private final Handler handler = new Handler(Looper.getMainLooper());

    public final FrameLayout root;
    private final BoardView board;
    private final TextView turnLabel, progressLabel, hintLabel, handTitle;
    private final LinearLayout playersBox, logBox, handRow, actionBox, connBar;
    private final TextView connText;
    private final FrameLayout overlay;

    private JSONObject view;
    private int selectedCard = -1;
    private int lastEventSeq = -1;
    private int revealedFor = -1;
    private int lastCurrent = -1;
    private AlertDialog tradeDialog;
    private TradePanel tradePanel;
    private boolean gameOverShown = false;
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
        int d4 = dp(4), d8 = dp(8);

        root = new FrameLayout(a);
        root.setBackgroundColor(Ui.BG);
        LinearLayout main = Ui.vbox(a);
        main.setPadding(d8, d4, d8, d8);
        root.addView(main, new FrameLayout.LayoutParams(-1, -1));

        // ---------------- Kopfzeile
        LinearLayout top = Ui.hbox(a);
        TextView title = Ui.text(a, "Börsenspiel", 22, Ui.GOLD, true);
        top.addView(title);
        turnLabel = Ui.text(a, "", 18, Ui.TEXT, true);
        turnLabel.setGravity(Gravity.CENTER);
        turnLabel.setPadding(dp(14), dp(4), dp(14), dp(4));
        LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(0, -2, 1);
        tl.setMargins(dp(12), 0, dp(12), 0);
        top.addView(turnLabel, tl);
        progressLabel = Ui.text(a, "", 15, Ui.MUTED, false);
        top.addView(progressLabel);
        Button menu = Ui.smallButton(a, "☰ Menü", Ui.PANEL_LIGHT);
        menu.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showMenu();
            }
        });
        LinearLayout.LayoutParams ml = new LinearLayout.LayoutParams(-2, -2);
        ml.setMargins(dp(10), 0, 0, 0);
        top.addView(menu, ml);
        main.addView(top, new LinearLayout.LayoutParams(-1, -2));

        connBar = Ui.hbox(a);
        connBar.setBackground(Ui.round(Ui.RISK, dp(8)));
        connBar.setPadding(d8, d4, d8, d4);
        connText = Ui.text(a, "Verbindung zum Gastgeber verloren.", 16, Color.WHITE, true);
        connBar.addView(connText, new LinearLayout.LayoutParams(0, -2, 1));
        Button reconnect = Ui.smallButton(a, "Neu verbinden", Ui.GOLD);
        reconnect.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                session.connect();
            }
        });
        connBar.addView(reconnect);
        connBar.setVisibility(View.GONE);
        main.addView(connBar, Ui.margins(new LinearLayout.LayoutParams(-1, -2), 0, d4, 0, 0));

        // ---------------- Mitte: Brett + Spielerliste
        LinearLayout middle = Ui.hbox(a);
        middle.setGravity(Gravity.TOP);
        board = new BoardView(a);
        board.setOnCompanyClick(new BoardView.OnCompanyClick() {
            @Override
            public void onCompany(int company) {
                onBoardTapped(company);
            }
        });
        middle.addView(board, Ui.margins(Ui.lpw(3f), 0, 0, d8, 0));

        LinearLayout side = Ui.vbox(a);
        ScrollView ps = new ScrollView(a);
        playersBox = Ui.vbox(a);
        ps.addView(playersBox);
        side.addView(ps, new LinearLayout.LayoutParams(-1, 0, 1.4f));
        LinearLayout logPanel = Ui.vbox(a);
        logPanel.setBackground(Ui.round(Ui.PANEL, dp(10)));
        logPanel.setPadding(d8, d4, d8, d4);
        logPanel.addView(Ui.text(a, "Letzte Ereignisse", 13, Ui.GOLD, true));
        logBox = Ui.vbox(a);
        logPanel.addView(logBox);
        logPanel.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showFullLog();
            }
        });
        side.addView(logPanel, Ui.margins(new LinearLayout.LayoutParams(-1, 0, 1f), 0, d8, 0, 0));
        middle.addView(side, Ui.lpw(1.35f));
        main.addView(middle, Ui.margins(new LinearLayout.LayoutParams(-1, 0, 1), 0, d8, 0, 0));

        // ---------------- Unten: Handkarten + Aktionen
        LinearLayout bottom = Ui.hbox(a);
        bottom.setBackground(Ui.round(Ui.PANEL, dp(12)));
        bottom.setPadding(d8, d4, d8, d4);
        LinearLayout handCol = Ui.vbox(a);
        handTitle = Ui.text(a, "Deine Karten", 14, Ui.GOLD, true);
        handCol.addView(handTitle);
        HorizontalScrollView hs = new HorizontalScrollView(a);
        handRow = Ui.hbox(a);
        hs.addView(handRow);
        handCol.addView(hs, new LinearLayout.LayoutParams(-1, -1));
        bottom.addView(handCol, new LinearLayout.LayoutParams(0, -1, 1));
        actionBox = Ui.vbox(a);
        actionBox.setGravity(Gravity.CENTER);
        bottom.addView(actionBox, Ui.margins(new LinearLayout.LayoutParams(dp(230), -1), d8, 0, 0, 0));
        hintLabel = Ui.text(a, "", 14, Ui.TEXT, false);
        main.addView(bottom, Ui.margins(new LinearLayout.LayoutParams(-1, dp(186)), 0, d8, 0, 0));

        overlay = new FrameLayout(a);
        root.addView(overlay, new FrameLayout.LayoutParams(-1, -1));
    }

    private int dp(float v) {
        return Ui.dp(a, v);
    }

    // ================================================================= Aktualisieren

    public void update() {
        JSONObject v = session.view();
        if (v == null) return;
        view = v;
        try {
            render();
        } catch (JSONException e) {
            // ungültige Daten – nächste Aktualisierung abwarten
        }
    }

    private String[] names() {
        JSONArray n = view.optJSONArray("names");
        String[] r = new String[4];
        for (int i = 0; i < 4; i++) r[i] = n.optString(i);
        return r;
    }

    private int[] ints(String key) {
        JSONArray arr = view.optJSONArray(key);
        int[] r = new int[4];
        for (int i = 0; i < 4; i++) r[i] = arr.optInt(i);
        return r;
    }

    private JSONObject playerById(int id) {
        JSONArray ps = view.optJSONArray("players");
        for (int i = 0; i < ps.length(); i++) {
            JSONObject p = ps.optJSONObject(i);
            if (p.optInt("id") == id) return p;
        }
        return null;
    }

    private List<Integer> mine() {
        List<Integer> l = new ArrayList<>();
        JSONArray m = view.optJSONArray("mine");
        if (m != null) for (int i = 0; i < m.length(); i++) l.add(m.optInt(i));
        return l;
    }

    private boolean myTurn() {
        return mine().contains(view.optInt("current")) && !"OVER".equals(view.optString("phase"));
    }

    /** Spieler, dessen Karten gerade gezeigt werden (oder null, wenn verdeckt). */
    private JSONObject shownPlayer() {
        List<Integer> m = mine();
        if (m.isEmpty()) return null;
        int cur = view.optInt("current");
        if (m.contains(cur)) {
            if (m.size() > 1 && revealedFor != cur) return null; // Tablet wird weitergegeben
            return playerById(cur);
        }
        if (m.size() == 1) return playerById(m.get(0));
        return null; // mehrere Spieler an diesem Tablet: Karten verdeckt halten
    }

    private void render() throws JSONException {
        String[] names = names();
        int[] prices = ints("prices");
        int current = view.optInt("current");
        JSONObject cur = playerById(current);
        String phase = view.optString("phase");
        List<Integer> mine = mine();
        boolean myTurn = myTurn();

        if (current != lastCurrent) {
            selectedCard = -1;
            lastCurrent = current;
        }

        // Verbindung
        connBar.setVisibility(!session.isHost && !session.isConnected() ? View.VISIBLE : View.GONE);
        if (!session.isHost && !TextUtils.isEmpty(session.status())) connText.setText(session.status());

        // Kopfzeile
        String curName = cur != null ? cur.optString("name") : "?";
        if (myTurn) {
            turnLabel.setText(mine.size() > 1 ? curName + ", du bist am Zug!" : "Du bist am Zug!");
            turnLabel.setBackground(Ui.round(Ui.GOLD, dp(20)));
            turnLabel.setTextColor(Color.parseColor("#1A1A1A"));
        } else {
            turnLabel.setText("Am Zug: " + curName + (cur != null && cur.optBoolean("bot") ? " 🤖 (Computer überlegt …)" : ""));
            turnLabel.setBackground(Ui.round(Ui.PANEL_LIGHT, dp(20)));
            turnLabel.setTextColor(Ui.TEXT);
        }
        progressLabel.setText("Gespielt: " + view.optInt("played") + " / " + view.optInt("limit")
                + "   Stapel: " + view.optInt("deck"));

        // Brett
        JSONObject shown = shownPlayer();
        int[] myShares = new int[4];
        JSONObject sharesOf = shown != null ? shown : (mine.size() == 1 ? playerById(mine.get(0)) : null);
        if (sharesOf != null) {
            JSONArray sh = sharesOf.optJSONArray("shares");
            for (int i = 0; i < 4; i++) myShares[i] = sh.optInt(i);
        }
        board.setData(names, prices, ints("lastPrices"), myShares, ints("bank"));
        JSONObject ev = view.optJSONObject("event");
        board.setHighlight(ev != null ? ev.optInt("company", -1) : -1);

        renderPlayers(names, prices, current);
        renderLog();
        renderHand(shown, names, prices, myTurn, phase);
        renderActions(shown, myTurn, phase, names, prices);

        if (tradeDialog != null && tradeDialog.isShowing()) {
            if (myTurn && "TRADE".equals(phase) && shown != null) {
                tradePanel.refresh(shown, names, prices, ints("bank"));
                Button nb = tradeDialog.getButton(AlertDialog.BUTTON_NEUTRAL);
                if (nb != null) nb.setVisibility(view.optInt("tradesThisTurn") == 0 ? View.VISIBLE : View.GONE);
            }
            else tradeDialog.dismiss();
        }

        // Tablet weitergeben (mehrere Spieler an einem Tablet)
        if (myTurn && mine.size() > 1 && revealedFor != current) showPassCover(curName, current);

        // Notverkauf
        JSONArray debtArr = view.optJSONArray("debts");
        JSONObject myDebt = null;
        if (debtArr != null) for (int i = 0; i < debtArr.length(); i++) if (debtArr.optJSONObject(i).optBoolean("own")) { myDebt = debtArr.optJSONObject(i); break; }
        if (myDebt == null) {
            debtShownKey = "";
            if (debtDialog != null && debtDialog.isShowing()) debtDialog.dismiss();
        } else {
            String key = myDebt.optInt("pid") + "/" + myDebt.optInt("company") + "/" + myDebt.optInt("owed");
            if (!key.equals(debtShownKey) || debtDialog == null || !debtDialog.isShowing()) {
                if (!key.equals(debtShownKey)) {
                    debtShownKey = key;
                    if (debtDialog != null) debtDialog.dismiss();
                    showDebtDialog(myDebt, names, prices);
                }
            }
        }

        // Zwischenstand (teilweise geheimer Modus)
        int rs = view.optInt("revealSeq");
        if (lastRevealSeq >= 0 && rs != lastRevealSeq && !"OVER".equals(phase)) showSnapshot(names);
        lastRevealSeq = rs;

        // Ereignis-Hinweis
        if (ev != null) {
            int seq = ev.optInt("seq");
            if (lastEventSeq >= 0 && seq != lastEventSeq && !"OVER".equals(phase)) showEvent(ev);
            lastEventSeq = seq;
        }

        if ("OVER".equals(phase) && !gameOverShown) {
            gameOverShown = true;
            if (tradeDialog != null) tradeDialog.dismiss();
            showGameOver(names, prices);
        }
    }

    private void renderPlayers(String[] names, int[] prices, int current) {
        playersBox.removeAllViews();
        JSONArray ps = view.optJSONArray("players");
        for (int i = 0; i < ps.length(); i++) {
            JSONObject p = ps.optJSONObject(i);
            boolean isCur = p.optInt("id") == current;
            LinearLayout box = Ui.vbox(a);
            box.setBackground(isCur ? Ui.roundStroke(Ui.PANEL_LIGHT, dp(10), dp(2), Ui.GOLD) : Ui.round(Ui.PANEL, dp(10)));
            box.setPadding(dp(8), dp(5), dp(8), dp(5));
            LinearLayout line1 = Ui.hbox(a);
            String dot = p.optBoolean("connected", true) ? "● " : "○ ";
            TextView name = Ui.text(a, dot + p.optString("name") + (p.optBoolean("local") ? " (du)" : "")
                    + (p.optBoolean("bot") ? " 🤖" : ""), 15,
                    isCur ? Ui.GOLD : Ui.TEXT, true);
            name.setSingleLine(true);
            name.setEllipsize(TextUtils.TruncateAt.END);
            line1.addView(name, new LinearLayout.LayoutParams(0, -2, 1));
            int wealth = p.optInt("wealth", -1);
            if (p.optBoolean("bankrupt")) line1.addView(Ui.text(a, "💥 bankrott", 15, Ui.DOWN, true));
            else line1.addView(Ui.text(a, wealth >= 0 ? Ui.money(wealth) : "geheim", 15, wealth >= 0 ? Ui.TEXT : Ui.MUTED, true));
            box.addView(line1);
            LinearLayout line2 = Ui.hbox(a);
            int cashV = p.optInt("cash", -1);
            line2.addView(Ui.text(a, "Geld " + (cashV >= 0 ? Ui.money(cashV) : "?") + "  ", 13, Ui.MUTED, false));
            JSONArray sh = p.optJSONArray("shares");
            for (int c = 0; c < 4; c++) {
                int nSh = sh.optInt(c);
                TextView chip = Ui.text(a, nSh >= 0 ? String.valueOf(nSh) : "?", 12, Ui.isLight(Ui.COMPANY[c]) ? Color.BLACK : Color.WHITE, true);
                chip.setBackground(Ui.round(Ui.COMPANY[c], dp(6)));
                chip.setGravity(Gravity.CENTER);
                chip.setMinWidth(dp(26));
                chip.setPadding(dp(3), 0, dp(3), 0);
                line2.addView(chip, Ui.margins(new LinearLayout.LayoutParams(-2, -2), 0, 0, dp(3), 0));
            }
            line2.addView(Ui.text(a, "  Karten: " + p.optInt("handCount"), 13, Ui.MUTED, false));
            box.addView(line2);
            if (p.has("snapPct")) {
                box.addView(Ui.text(a, "Stand beim Zwischenstand " + p.optInt("snapPct") + " %", 11, Ui.MUTED, false));
            }
            playersBox.addView(box, Ui.margins(new LinearLayout.LayoutParams(-1, -2), 0, 0, 0, dp(5)));
        }
    }

    private void renderLog() {
        logBox.removeAllViews();
        JSONArray lg = view.optJSONArray("log");
        if (lg == null) return;
        int from = Math.max(0, lg.length() - 5);
        for (int i = lg.length() - 1; i >= from; i--) {
            TextView t = Ui.text(a, lg.optString(i).trim(), 12, i == lg.length() - 1 ? Ui.TEXT : Ui.MUTED, false);
            t.setSingleLine(true);
            t.setEllipsize(TextUtils.TruncateAt.END);
            logBox.addView(t);
        }
    }

    private void renderHand(JSONObject shown, String[] names, int[] prices, boolean myTurn, String phase) {
        handRow.removeAllViews();
        if (shown == null) {
            List<Integer> m = mine();
            handTitle.setText(m.isEmpty() ? "Zuschauer" : "Karten verdeckt – warte, bis einer deiner Spieler dran ist");
            for (int i = 0; i < 3; i++) handRow.addView(cardBack(), cardParams());
            return;
        }
        JSONArray hand = shown.optJSONArray("hand");
        int lastDrawn = shown.optInt("lastDrawn", -1);
        handTitle.setText((mine().size() > 1 ? "Karten von " + shown.optString("name") : "Deine Karten")
                + " (" + (hand == null ? 0 : hand.length()) + ")"
                + (myTurn && "CHOOSE".equals(phase) ? " – tippe eine Karte an" : ""));
        if (hand == null || hand.length() == 0) {
            handRow.addView(Ui.text(a, "Keine Karten auf der Hand.", 16, Ui.MUTED, false));
            return;
        }
        // die neu gezogene Karte zuerst zeigen
        List<JSONObject> cards = new ArrayList<>();
        for (int i = 0; i < hand.length(); i++) {
            JSONObject c = hand.optJSONObject(i);
            if (c.optInt("id") == lastDrawn) cards.add(0, c);
            else cards.add(c);
        }
        for (final JSONObject card : cards) {
            final int id = card.optInt("id");
            View cv = cardView(card, id == selectedCard, id == lastDrawn);
            cv.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    onCardTapped(card);
                }
            });
            handRow.addView(cv, cardParams());
        }
    }

    private LinearLayout.LayoutParams cardParams() {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(dp(112), dp(146));
        p.setMargins(0, dp(4), dp(6), 0);
        return p;
    }

    private View cardBack() {
        TextView t = Ui.text(a, "Börsen-\nspiel", 16, Ui.GOLD, true);
        t.setGravity(Gravity.CENTER);
        t.setBackground(Ui.roundStroke(Ui.PANEL_LIGHT, dp(10), dp(2), Ui.GOLD));
        return t;
    }

    private int cardColor(JSONObject card) {
        int c = card.optInt("c", -1);
        if (card.optBoolean("risk")) return Ui.RISK;
        if (c >= 0 && c < 4) return Ui.COMPANY[c];
        if (card.optBoolean("target")) return Color.WHITE; // Wahlkarte: nur schwarzer Rahmen
        return c >= 0 && c < 4 ? Ui.COMPANY[c] : Ui.PANEL_LIGHT;
    }

    private View cardView(JSONObject card, boolean selected, boolean isNew) {
        int col = cardColor(card);
        LinearLayout box = Ui.vbox(a);
        box.setContentDescription("Spielkarte " + card.optString("title"));
        box.setBackground(Ui.roundStroke(Color.parseColor("#F7F3E8"), dp(10), dp(selected ? 4 : 1),
                selected ? Ui.GOLD : Color.parseColor("#B0B0B0")));
        box.setPadding(dp(3), dp(3), dp(3), dp(6));
        TextView head = Ui.text(a, (isNew ? "★ " : "") + card.optString("title"), 12,
                Ui.isLight(col) ? Color.parseColor("#1A1A1A") : Color.WHITE, true);
        if ("WAHL".equals(card.optString("type"))) head.setBackground(Ui.roundStroke(Color.WHITE, dp(8), dp(2), Color.BLACK));
        else head.setBackground(Ui.round(col, dp(8)));
        head.setGravity(Gravity.CENTER);
        head.setPadding(dp(4), dp(6), dp(4), dp(6));
        head.setSingleLine(true);
        head.setEllipsize(TextUtils.TruncateAt.END);
        box.addView(head, new LinearLayout.LayoutParams(-1, -2));
        TextView big = Ui.text(a, bigText(card), 24, Color.parseColor("#1A1A1A"), true);
        big.setGravity(Gravity.CENTER);
        box.addView(big, new LinearLayout.LayoutParams(-1, -2));
        TextView body = Ui.text(a, card.optString("text"), 13, Color.parseColor("#333333"), false);
        body.setGravity(Gravity.CENTER);
        body.setPadding(dp(4), 0, dp(4), 0);
        box.addView(body, new LinearLayout.LayoutParams(-1, 0, 1));
        if (isNew) {
            TextView badge = Ui.text(a, "NEU", 11, Color.parseColor("#1A1A1A"), true);
            badge.setGravity(Gravity.CENTER);
            badge.setBackground(Ui.round(Ui.GOLD, dp(6)));
            box.addView(badge, new LinearLayout.LayoutParams(-1, -2));
        }
        return box;
    }

    private String bigText(JSONObject card) {
        String t = card.optString("type");
        int a1 = card.optInt("a");
        switch (t) {
            case "KURS":
            case "WAHL":
                return (a1 >= 0 ? "▲ +" : "▼ −") + Math.abs(a1);
            case "DOPPEL":
                return "× 2";
            case "HALB":
                return "÷ 2";
            case "TREND":
                return (a1 >= 0 ? "▲ +" : "▼ −") + Math.abs(a1);
            default:
                return "!";
        }
    }

    private void renderActions(JSONObject shown, boolean myTurn, String phase, String[] names, int[] prices) {
        actionBox.removeAllViews();
        hintLabel.setGravity(Gravity.CENTER);
        actionBox.addView(hintLabel, new LinearLayout.LayoutParams(-1, -2));
        JSONArray debts = view.optJSONArray("debts");
        if (debts != null && debts.length() > 0) {
            JSONObject d = debts.optJSONObject(0);
            hintLabel.setText(d.optBoolean("own") ? "Du musst erst die offene Zahlung begleichen."
                    : "Bitte warten: " + d.optString("name") + " muss eine Zahlung durch Aktienverkauf begleichen.");
            if (d.optBoolean("own")) {
                Button open = Ui.button(a, "Notverkauf öffnen", Ui.RISK);
                open.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        debtShownKey = "";
                        update();
                    }
                });
                actionBox.addView(open, Ui.margins(new LinearLayout.LayoutParams(-1, -2), 0, dp(6), 0, 0));
            }
            return;
        }
        if ("RISK".equals(phase)) {
            JSONObject cur = playerById(view.optInt("current"));
            if (myTurn && shown != null) {
                hintLabel.setText("⚠ Du hast eine Risikokarte gezogen! Schaut euch in Ruhe den letzten Zug an – dann aufdecken.");
                Button rv = Ui.button(a, "Risikokarte aufdecken", Ui.RISK);
                rv.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        act("reveal", null);
                    }
                });
                actionBox.addView(rv, Ui.margins(new LinearLayout.LayoutParams(-1, -2), 0, dp(6), 0, 0));
            } else {
                hintLabel.setText("⚠ " + (cur != null ? cur.optString("name") : "") + " hat eine Risikokarte gezogen.\nSie wird gleich aufgedeckt.");
            }
            return;
        }
        if ("RISKDONE".equals(phase)) {
            JSONObject cur = playerById(view.optInt("current"));
            if (myTurn && shown != null) {
                hintLabel.setText("Lies die Risikomeldung in Ruhe. Tippe sie an (oder hier), dann bekommst du deine Ersatzkarte.");
                Button ok = Ui.button(a, "Risikomeldung gelesen – weiter", Ui.RISK);
                ok.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        removeBanner();
                        act("ack", null);
                    }
                });
                actionBox.addView(ok, Ui.margins(new LinearLayout.LayoutParams(-1, -2), 0, dp(6), 0, 0));
            } else {
                hintLabel.setText("⚠ Risikokarte für " + (cur != null ? cur.optString("name") : "") + ".\nEs geht weiter, sobald die Meldung gelesen ist.");
            }
            return;
        }
        if (shown != null && shown.optBoolean("bankrupt")) {
            hintLabel.setText("💥 " + shown.optString("name") + " ist bankrott – für dich ist das Spiel beendet. Die anderen spielen weiter.");
            return;
        }
        if (!myTurn || shown == null) {
            JSONObject cur = playerById(view.optInt("current"));
            hintLabel.setText("OVER".equals(phase) ? "Das Spiel ist beendet."
                    : "Warte auf " + (cur != null ? cur.optString("name") : "…") + ".\nDu kannst dir in Ruhe deine Karten ansehen.");
            return;
        }
        if ("DECIDE".equals(phase)) {
            hintLabel.setText("Neue Karte ziehen und eine Karte ausspielen – oder verzichten und mit Aktien handeln?");
            Button draw = Ui.button(a, "Karte ziehen & ausspielen", Ui.UP);
            draw.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    act("draw", null);
                }
            });
            actionBox.addView(draw, Ui.margins(new LinearLayout.LayoutParams(-1, -2), 0, dp(6), 0, 0));
            Button skip = Ui.button(a, "Verzichten & Aktien handeln", Ui.GOLD);
            skip.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    act("skip", null);
                }
            });
            actionBox.addView(skip, Ui.margins(new LinearLayout.LayoutParams(-1, -2), 0, dp(6), 0, 0));
        } else if ("CHOOSE".equals(phase)) {
            JSONArray hand = shown.optJSONArray("hand");
            if (hand == null || hand.length() == 0) {
                hintLabel.setText("Du hast keine Karten mehr.");
                Button end = Ui.button(a, "Zug beenden", Ui.UP);
                end.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        act("end", null);
                    }
                });
                actionBox.addView(end, Ui.margins(new LinearLayout.LayoutParams(-1, -2), 0, dp(6), 0, 0));
                return;
            }
            JSONObject card = findCard(shown, selectedCard);
            if (card == null) {
                hintLabel.setText("Wähle eine Karte zum Ausspielen aus.");
            } else if (card.optBoolean("other")) {
                hintLabel.setText(preview(card, names, prices));
            } else if (card.optBoolean("target")) {
                hintLabel.setText("Diese Karte gilt für eine Firma deiner Wahl.");
            } else {
                hintLabel.setText(preview(card, names, prices));
            }
            String label = "Karte ausspielen";
            if (card != null && card.optBoolean("target")) label = "Firma wählen & spielen";
            if (card != null && card.optBoolean("split")) label = "Gegenbewegung wählen";
            Button play = Ui.button(a, label, Ui.UP);
            play.setEnabled(card != null);
            play.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    playSelected();
                }
            });
            actionBox.addView(play, Ui.margins(new LinearLayout.LayoutParams(-1, -2), 0, dp(6), 0, 0));
        } else if ("TRADE".equals(phase)) {
            boolean canUndo = view.optInt("tradesThisTurn") == 0;
            hintLabel.setText(canUndo ? "" : "Du handelst. Kaufe oder verkaufe Aktien zum aktuellen Kurs.");
            Button trade = Ui.button(a, "Aktien kaufen / verkaufen", Ui.GOLD);
            trade.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    openTrade();
                }
            });
            actionBox.addView(trade, Ui.margins(new LinearLayout.LayoutParams(-1, -2), 0, dp(6), 0, 0));
            Button end = Ui.button(a, "Zug beenden", Ui.UP);
            end.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    act("end", null);
                }
            });
            actionBox.addView(end, Ui.margins(new LinearLayout.LayoutParams(-1, -2), 0, dp(6), 0, 0));
            if (canUndo) {
                Button undo = Ui.smallButton(a, "↩ Doch eine Karte spielen", Ui.PANEL_LIGHT);
                undo.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        act("unskip", null);
                    }
                });
                actionBox.addView(undo, Ui.margins(new LinearLayout.LayoutParams(-1, -2), 0, dp(6), 0, 0));
            }
            if (tradeDialog == null || !tradeDialog.isShowing()) {
                if (autoOpenTradeFor != view.optInt("turnNo")) {
                    autoOpenTradeFor = view.optInt("turnNo");
                    openTrade();
                }
            }
        }
    }

    private int autoOpenTradeFor = -1;
    private int lastRevealSeq = -1;
    private String debtShownKey = "";
    private AlertDialog debtDialog;

    /** Notverkauf: Der Spieler wählt, welche anderen Aktien er verkauft, um die Zahlung zu begleichen. */
    private void showDebtDialog(final JSONObject debt, final String[] names, final int[] prices) {
        final int pid = debt.optInt("pid");
        final int owed = debt.optInt("owed");
        final boolean[] locked = new boolean[4];
        JSONArray lk = debt.optJSONArray("locked");
        for (int i = 0; i < 4; i++) locked[i] = lk != null ? lk.optBoolean(i) : i == debt.optInt("company");
        JSONObject p = playerById(pid);
        if (p == null) return;
        JSONArray sh = p.optJSONArray("shares");
        final int[] own = new int[4];
        for (int i = 0; i < 4; i++) own[i] = sh.optInt(i);
        final int[] sell = new int[4];
        LinearLayout box = Ui.vbox(a);
        box.setBackgroundColor(Ui.BG);
        box.setPadding(dp(16), dp(12), dp(16), dp(12));
        box.addView(Ui.text(a, p.optString("name") + ": Dir fehlen " + Ui.money(owed) + " (" + debt.optString("why") + ").", 18, Ui.GOLD, true));
        box.addView(Ui.text(a, "Wähle, welche deiner anderen Aktien du zum aktuellen Kurs verkaufst (nicht die nachschusspflichtigen). Du darfst nur so viele verkaufen, wie zum Bezahlen nötig sind – ein Überschuss bleibt dein Guthaben.", 15, Ui.TEXT, false));
        final TextView sum = Ui.text(a, "", 17, Ui.GOLD, true);
        final TextView[] vals = new TextView[4];
        final Runnable refresh = new Runnable() {
            @Override
            public void run() {
                int value = 0, minPrice = Integer.MAX_VALUE;
                for (int i = 0; i < 4; i++) {
                    if (vals[i] != null) vals[i].setText(sell[i] + " von " + own[i] + "   = " + Ui.money(sell[i] * prices[i]));
                    if (sell[i] > 0) {
                        value += sell[i] * prices[i];
                        minPrice = Math.min(minPrice, prices[i]);
                    }
                }
                boolean ok = value >= owed && value - minPrice < owed;
                if (value < owed) sum.setText("Erlös " + Ui.money(value) + " – es fehlen noch " + Ui.money(owed - value));
                else if (!ok) sum.setText("Erlös " + Ui.money(value) + " – das ist mehr als nötig, bitte weniger verkaufen");
                else sum.setText("Erlös " + Ui.money(value) + " ✓  –  " + Ui.money(value - owed) + " bleiben dir");
                if (debtDialog != null) debtDialog.getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(ok);
            }
        };
        for (int i = 0; i < 4; i++) {
            if (locked[i] || own[i] <= 0) continue;
            final int idx = i;
            LinearLayout row = Ui.hbox(a);
            row.setBackground(Ui.round(Ui.PANEL, dp(10)));
            row.setPadding(dp(8), dp(6), dp(8), dp(6));
            TextView nm = Ui.text(a, names[i] + "\nKurs " + prices[i], 15, Ui.isLight(Ui.COMPANY[i]) ? Color.BLACK : Color.WHITE, true);
            nm.setBackground(Ui.round(Ui.COMPANY[i], dp(8)));
            nm.setPadding(dp(8), dp(4), dp(8), dp(4));
            row.addView(nm, new LinearLayout.LayoutParams(dp(150), -2));
            Button minus = Ui.smallButton(a, "−", Ui.PANEL_LIGHT);
            minus.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    sell[idx] = Math.max(0, sell[idx] - 1);
                    refresh.run();
                }
            });
            row.addView(minus, Ui.margins(new LinearLayout.LayoutParams(-2, -2), dp(8), 0, 0, 0));
            Button plus = Ui.smallButton(a, "+", Ui.PANEL_LIGHT);
            plus.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    sell[idx] = Math.min(own[idx], sell[idx] + 1);
                    refresh.run();
                }
            });
            row.addView(plus, Ui.margins(new LinearLayout.LayoutParams(-2, -2), dp(6), 0, 0, 0));
            vals[i] = Ui.text(a, "", 16, Ui.TEXT, true);
            row.addView(vals[i], Ui.margins(new LinearLayout.LayoutParams(0, -2, 1), dp(12), 0, 0, 0));
            box.addView(row, Ui.margins(new LinearLayout.LayoutParams(-1, -2), 0, dp(8), 0, 0));
        }
        box.addView(sum, Ui.margins(new LinearLayout.LayoutParams(-1, -2), 0, dp(10), 0, 0));
        ScrollView sv = new ScrollView(a);
        sv.addView(box);
        debtDialog = new AlertDialog.Builder(a).setTitle("Notverkauf")
                .setView(sv)
                .setCancelable(false)
                .setPositiveButton("Verkaufen & bezahlen", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int w) {
                        JSONObject o = new JSONObject();
                        try {
                            o.put("a", "settle");
                            o.put("pid", pid);
                            JSONArray sl = new JSONArray();
                            for (int k = 0; k < 4; k++) sl.put(sell[k]);
                            o.put("sell", sl);
                        } catch (JSONException ignored) {
                        }
                        debtShownKey = "";
                        session.act(o);
                    }
                })
                .show();
        debtDialog.getButton(AlertDialog.BUTTON_POSITIVE).setAllCaps(false);
        debtDialog.getButton(AlertDialog.BUTTON_POSITIVE).setTextSize(17);
        refresh.run();
    }

    private void showSnapshot(String[] names) {
        JSONArray snap = view.optJSONArray("snapshot");
        if (snap == null) return;
        LinearLayout box = Ui.vbox(a);
        box.setBackgroundColor(Ui.BG);
        box.setPadding(dp(16), dp(12), dp(16), dp(12));
        box.addView(Ui.text(a, "Alle Aktienbestände werden jetzt kurz aufgedeckt:", 16, Ui.TEXT, false));
        LinearLayout head = Ui.hbox(a);
        head.addView(Ui.text(a, "", 15, Ui.TEXT, true), new LinearLayout.LayoutParams(dp(150), -2));
        for (int c = 0; c < 4; c++) {
            TextView t = Ui.text(a, names[c], 13, Ui.isLight(Ui.COMPANY[c]) ? Color.BLACK : Color.WHITE, true);
            t.setBackground(Ui.round(Ui.COMPANY[c], dp(6)));
            t.setGravity(Gravity.CENTER);
            t.setSingleLine(true);
            t.setEllipsize(TextUtils.TruncateAt.END);
            head.addView(t, Ui.margins(new LinearLayout.LayoutParams(dp(100), -2), dp(4), 0, 0, 0));
        }
        head.addView(Ui.text(a, "  Geld", 15, Ui.GOLD, true));
        box.addView(head, Ui.margins(new LinearLayout.LayoutParams(-1, -2), 0, dp(10), 0, 0));
        for (int i = 0; i < snap.length(); i++) {
            JSONObject p = snap.optJSONObject(i);
            LinearLayout row = Ui.hbox(a);
            row.addView(Ui.text(a, p.optString("name"), 17, Ui.TEXT, true), new LinearLayout.LayoutParams(dp(150), -2));
            JSONArray sh = p.optJSONArray("shares");
            for (int c = 0; c < 4; c++) {
                TextView t = Ui.text(a, String.valueOf(sh.optInt(c)), 17, Ui.TEXT, true);
                t.setGravity(Gravity.CENTER);
                row.addView(t, Ui.margins(new LinearLayout.LayoutParams(dp(100), -2), dp(4), 0, 0, 0));
            }
            row.addView(Ui.text(a, "  " + Ui.money(p.optInt("cash")), 16, Ui.TEXT, false));
            box.addView(row, Ui.margins(new LinearLayout.LayoutParams(-1, -2), 0, dp(6), 0, 0));
        }
        box.addView(Ui.text(a, "Bis zum nächsten Zwischenstand bleiben die Bestände wieder geheim. In der Spielerliste siehst du diesen Stand weiterhin.", 13, Ui.MUTED, false),
                Ui.margins(new LinearLayout.LayoutParams(-1, -2), 0, dp(10), 0, 0));
        HorizontalScrollView hs = new HorizontalScrollView(a);
        hs.addView(box);
        new AlertDialog.Builder(a).setTitle("📊 Zwischenstand bei " + view.optInt("revealPct") + " %")
                .setView(hs).setPositiveButton("OK", null).show();
    }

    private JSONObject findCard(JSONObject player, int id) {
        if (player == null || id < 0) return null;
        JSONArray h = player.optJSONArray("hand");
        if (h == null) return null;
        for (int i = 0; i < h.length(); i++) if (h.optJSONObject(i).optInt("id") == id) return h.optJSONObject(i);
        return null;
    }

    /** Vorschau, was eine Karte mit festen Firmen bewirkt. */
    private String preview(JSONObject card, String[] names, int[] prices) {
        String t = card.optString("type");
        int c = card.optInt("c"), a1 = card.optInt("a"), b = card.optInt("b");
        if ("KURS".equals(t)) return "Vorschau: " + names[c] + " " + prices[c] + " → " + clampText(prices[c] + a1)
                + "\nDazu bekommt eine Firma deiner Wahl " + Card_signed(counter(card)) + ".";
        if ("TREND".equals(t)) return "Vorschau: " + names[c] + " " + prices[c] + " → " + clampText(prices[c] + a1)
                + "\nalle anderen " + Card_signed(counter(card));
        if ("DOPPEL".equals(t)) return "Vorschau: " + names[c] + " " + prices[c] + " → " + clampText(prices[c] * 2)
                + "\nDazu wird eine Firma deiner Wahl halbiert.";
        if ("HALB".equals(t)) return "Vorschau: " + names[c] + " " + prices[c] + " → " + clampText((prices[c] / 2) / 10 * 10)
                + "\nDazu wird eine Firma deiner Wahl verdoppelt.";
        return card.optString("text");
    }

    static String Card_signed(int v) {
        return v >= 0 ? "+" + v : "−" + (-v);
    }

    static String clampText(int v) {
        if (v > 250) return "250 (+" + (v - 250) + " Ausschüttung)";
        if (v < 10) return "10 (Nachschuss!)";
        return String.valueOf(v);
    }

    /** Neuer Kurs der Firma auf der Karte (Hauptbewegung). */
    static int mainTarget(JSONObject card, int price) {
        switch (card.optString("type")) {
            case "DOPPEL": return price * 2;
            case "HALB": return (price / 2) / 10 * 10;
            default: return price + card.optInt("a");
        }
    }

    static int counter(JSONObject card) {
        return card.optInt("a") >= 0 ? -card.optInt("b") : card.optInt("b");
    }

    static int previewTarget(String type, int amount, int price) {
        switch (type) {
            case "WAHL": return price + amount;
            case "DOPPEL": return price * 2;
            case "HALB": return (price / 2) / 10 * 10;
            default: return price;
        }
    }

    // ================================================================= Eingaben

    private void onCardTapped(JSONObject card) {
        if (!myTurn() || !"CHOOSE".equals(view.optString("phase"))) {
            showCardInfo(card);
            return;
        }
        int id = card.optInt("id");
        if (selectedCard == id) {
            playSelected();
            return;
        }
        selectedCard = id;
        update();
    }

    private void showCardInfo(JSONObject card) {
        new AlertDialog.Builder(a)
                .setTitle(card.optString("title"))
                .setMessage(card.optString("text"))
                .setPositiveButton("OK", null)
                .show();
    }

    private void onBoardTapped(int company) {
        // Infos zur Firma
        String[] names = names();
        int[] prices = ints("prices");
        int[] bank = ints("bank");
        StringBuilder s = new StringBuilder();
        s.append("Aktueller Kurs: ").append(prices[company]).append("\n");
        if (bank[company] >= 0) s.append("Aktien bei der Bank: ").append(bank[company]).append("\n");
        s.append("\nAktionäre:\n");
        JSONArray ps = view.optJSONArray("players");
        boolean any = false;
        for (int i = 0; i < ps.length(); i++) {
            JSONObject p = ps.optJSONObject(i);
            int n = p.optJSONArray("shares").optInt(company);
            if (n < 0) {
                s.append("• ").append(p.optString("name")).append(": geheim\n");
                any = true;
            } else if (n > 0) {
                any = true;
                s.append("• ").append(p.optString("name")).append(": ").append(n).append(" Stk (")
                        .append(Ui.money(n * prices[company])).append(")\n");
            }
        }
        if (!any) s.append("noch niemand\n");
        new AlertDialog.Builder(a).setTitle(names[company]).setMessage(s.toString()).setPositiveButton("OK", null).show();
    }

    private void playSelected() {
        JSONObject shown = shownPlayer();
        final JSONObject card = findCard(shown, selectedCard);
        if (card == null) return;
        if (card.optBoolean("split")) {
            showSplitDialog(card);
            return;
        }
        if (!card.optBoolean("target")) {
            JSONObject extra = new JSONObject();
            try {
                extra.put("card", card.optInt("id"));
            } catch (JSONException ignored) {
            }
            act("play", extra);
            return;
        }
        // Firma wählen
        final String[] names = names();
        final int[] prices = ints("prices");
        LinearLayout box = Ui.vbox(a);
        box.setPadding(dp(16), dp(12), dp(16), dp(12));
        box.setBackgroundColor(Ui.BG);
        TextView info = Ui.text(a, card.optString("title") + ": " + card.optString("text"), 17, Ui.TEXT, true);
        box.addView(info);
        final AlertDialog[] dlg = new AlertDialog[1];
        final String type = card.optString("type");
        boolean kurs = card.optBoolean("other");
        if (kurs) {
            int c0 = card.optInt("c");
            String counterText = "KURS".equals(type) ? "die Gegenbewegung " + Card_signed(counter(card))
                    : "DOPPEL".equals(type) ? "die Gegenbewegung (halbieren)" : "die Gegenbewegung (verdoppeln)";
            box.addView(Ui.text(a, names[c0] + ":  " + prices[c0] + "  →  " + clampText(mainTarget(card, prices[c0]))
                    + "\nWelche andere Firma bekommt " + counterText + "?", 17, Ui.GOLD, true),
                    Ui.margins(new LinearLayout.LayoutParams(-1, -2), 0, dp(8), 0, 0));
        }
        for (int i = 0; i < 4; i++) {
            final int company = i;
            if (kurs && i == card.optInt("c")) continue;
            int np;
            if ("KURS".equals(type)) np = prices[i] + counter(card);
            else if ("DOPPEL".equals(type)) np = (prices[i] / 2) / 10 * 10;
            else if ("HALB".equals(type)) np = prices[i] * 2;
            else np = previewTarget(type, card.optInt("a"), prices[i]);
            Button b = Ui.button(a, names[i] + ":   " + prices[i] + "  →  " + clampText(np), Ui.COMPANY[i]);
            b.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
            b.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    JSONObject extra = new JSONObject();
                    try {
                        extra.put("card", card.optInt("id"));
                        extra.put("target", company);
                    } catch (JSONException ignored) {
                    }
                    if (dlg[0] != null) dlg[0].dismiss();
                    act("play", extra);
                }
            });
            box.addView(b, Ui.margins(new LinearLayout.LayoutParams(-1, -2), 0, dp(8), 0, 0));
        }
        ScrollView sv = new ScrollView(a);
        sv.addView(box);
        dlg[0] = new AlertDialog.Builder(a).setTitle("Welche Firma?").setView(sv).setNegativeButton("Abbrechen", null).show();
    }

    /** Kurskarte: Gegenbewegung in 10er-Schritten auf die anderen Firmen verteilen. */
    private void showSplitDialog(final JSONObject card) {
        final String[] names = names();
        final int[] prices = ints("prices");
        final int c = card.optInt("c");
        final int amount = card.optInt("a");
        final int total = Math.abs(amount);
        final int sign = amount >= 0 ? -1 : 1;
        final int[] split = new int[4];
        LinearLayout box = Ui.vbox(a);
        box.setPadding(dp(16), dp(12), dp(16), dp(12));
        box.setBackgroundColor(Ui.BG);
        box.addView(Ui.text(a, names[c] + ":  " + prices[c] + "  →  " + clampText(prices[c] + amount), 20, Ui.COMPANY[c], true));
        box.addView(Ui.text(a, "Verteile die Gegenbewegung von " + Card_signed(sign * total)
                + " auf eine oder mehrere andere Firmen (in 10er-Schritten):", 16, Ui.TEXT, false));
        final TextView rest = Ui.text(a, "", 17, Ui.GOLD, true);
        final TextView[] vals = new TextView[4];
        final AlertDialog[] dlg = new AlertDialog[1];
        final Runnable refresh = new Runnable() {
            @Override
            public void run() {
                int used = 0;
                for (int i = 0; i < 4; i++) used += split[i];
                for (int i = 0; i < 4; i++) {
                    if (vals[i] == null) continue;
                    vals[i].setText(Card_signed(sign * split[i]) + "   (" + prices[i] + " → " + clampText(prices[i] + sign * split[i]) + ")");
                }
                rest.setText(used == total ? "Alles verteilt ✓" : "Noch zu verteilen: " + (total - used));
                if (dlg[0] != null) dlg[0].getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(used == total);
            }
        };
        for (int i = 0; i < 4; i++) {
            if (i == c) continue;
            final int idx = i;
            LinearLayout row = Ui.hbox(a);
            row.setBackground(Ui.round(Ui.PANEL, dp(10)));
            row.setPadding(dp(8), dp(6), dp(8), dp(6));
            TextView nm = Ui.text(a, names[i], 16, Ui.isLight(Ui.COMPANY[i]) ? Color.BLACK : Color.WHITE, true);
            nm.setBackground(Ui.round(Ui.COMPANY[i], dp(8)));
            nm.setPadding(dp(8), dp(6), dp(8), dp(6));
            row.addView(nm, new LinearLayout.LayoutParams(dp(150), -2));
            Button minus = Ui.smallButton(a, "−10", Ui.PANEL_LIGHT);
            minus.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    split[idx] = Math.max(0, split[idx] - 10);
                    refresh.run();
                }
            });
            row.addView(minus, Ui.margins(new LinearLayout.LayoutParams(-2, -2), dp(8), 0, 0, 0));
            Button plus = Ui.smallButton(a, "+10", Ui.PANEL_LIGHT);
            plus.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    int used = 0;
                    for (int k = 0; k < 4; k++) used += split[k];
                    if (used < total) split[idx] += 10;
                    refresh.run();
                }
            });
            row.addView(plus, Ui.margins(new LinearLayout.LayoutParams(-2, -2), dp(6), 0, 0, 0));
            Button all = Ui.smallButton(a, "Rest", Ui.PANEL_LIGHT);
            all.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    int used = 0;
                    for (int k = 0; k < 4; k++) used += split[k];
                    split[idx] += total - used;
                    refresh.run();
                }
            });
            row.addView(all, Ui.margins(new LinearLayout.LayoutParams(-2, -2), dp(6), 0, 0, 0));
            vals[i] = Ui.text(a, "", 17, Ui.TEXT, true);
            row.addView(vals[i], Ui.margins(new LinearLayout.LayoutParams(0, -2, 1), dp(12), 0, 0, 0));
            box.addView(row, Ui.margins(new LinearLayout.LayoutParams(-1, -2), 0, dp(8), 0, 0));
        }
        box.addView(rest, Ui.margins(new LinearLayout.LayoutParams(-1, -2), 0, dp(10), 0, 0));
        ScrollView sv = new ScrollView(a);
        sv.addView(box);
        dlg[0] = new AlertDialog.Builder(a).setTitle(card.optString("title"))
                .setView(sv)
                .setPositiveButton("Karte ausspielen", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int w) {
                        JSONObject extra = new JSONObject();
                        try {
                            extra.put("card", card.optInt("id"));
                            JSONArray sp = new JSONArray();
                            for (int k = 0; k < 4; k++) sp.put(split[k]);
                            extra.put("split", sp);
                        } catch (JSONException ignored) {
                        }
                        act("play", extra);
                    }
                })
                .setNegativeButton("Abbrechen", null)
                .show();
        dlg[0].getButton(AlertDialog.BUTTON_POSITIVE).setAllCaps(false);
        dlg[0].getButton(AlertDialog.BUTTON_NEGATIVE).setAllCaps(false);
        dlg[0].getButton(AlertDialog.BUTTON_POSITIVE).setTextSize(18);
        dlg[0].getButton(AlertDialog.BUTTON_NEGATIVE).setTextSize(18);
        refresh.run();
    }

    private void act(String what, JSONObject extra) {
        JSONObject shown = shownPlayer();
        if (shown == null) return;
        JSONObject o = extra != null ? extra : new JSONObject();
        try {
            o.put("a", what);
            o.put("pid", shown.optInt("id"));
        } catch (JSONException ignored) {
        }
        if ("play".equals(what)) selectedCard = -1;
        session.act(o);
    }

    // ================================================================= Handeln

    private void openTrade() {
        JSONObject shown = shownPlayer();
        if (shown == null) return;
        tradePanel = new TradePanel();
        tradePanel.refresh(shown, names(), ints("prices"), ints("bank"));
        ScrollView sv = new ScrollView(a);
        sv.addView(tradePanel.root);
        tradeDialog = new AlertDialog.Builder(a)
                .setView(sv)
                .setPositiveButton("Zug beenden", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int w) {
                        act("end", null);
                    }
                })
                .setNegativeButton("Schließen", null)
                .setNeutralButton("↩ Doch Karte spielen", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int w) {
                        act("unskip", null);
                    }
                })
                .show();
        tradeDialog.getButton(AlertDialog.BUTTON_NEUTRAL).setAllCaps(false);
        tradeDialog.getButton(AlertDialog.BUTTON_NEUTRAL).setTextSize(16);
        tradeDialog.getButton(AlertDialog.BUTTON_NEUTRAL).setVisibility(view.optInt("tradesThisTurn") == 0 ? View.VISIBLE : View.GONE);
        tradeDialog.getButton(AlertDialog.BUTTON_POSITIVE).setAllCaps(false);
        tradeDialog.getButton(AlertDialog.BUTTON_NEGATIVE).setAllCaps(false);
        tradeDialog.getButton(AlertDialog.BUTTON_POSITIVE).setTextSize(18);
        tradeDialog.getButton(AlertDialog.BUTTON_NEGATIVE).setTextSize(18);
    }

    /** Fenster zum Kaufen und Verkaufen. */
    private final int[] tradeQty = {1, 1, 1, 1};

    private class TradePanel {
        final LinearLayout root = Ui.vbox(a);
        final TextView cashLabel;
        final int[] qty = tradeQty; // bleibt auch nach einem Kauf/Verkauf stehen
        final TextView[] qtyLabel = new TextView[4];
        final TextView[] info = new TextView[4];
        final Button[] buy = new Button[4];
        final Button[] sell = new Button[4];
        int cash;
        int buyLeft = -1;
        int[] prices = new int[4];
        int[] owned = new int[4];
        int[] bank = new int[4];

        TradePanel() {
            root.setBackgroundColor(Ui.BG);
            root.setPadding(dp(14), dp(10), dp(14), dp(10));
            cashLabel = Ui.text(a, "", 20, Ui.GOLD, true);
            root.addView(cashLabel);
            for (int i = 0; i < 4; i++) {
                final int c = i;
                LinearLayout row = Ui.hbox(a);
                row.setBackground(Ui.round(Ui.PANEL, dp(10)));
                row.setPadding(dp(8), dp(6), dp(8), dp(6));
                TextView name = Ui.text(a, "", 16, Ui.isLight(Ui.COMPANY[i]) ? Color.BLACK : Color.WHITE, true);
                name.setBackground(Ui.round(Ui.COMPANY[i], dp(8)));
                name.setPadding(dp(8), dp(6), dp(8), dp(6));
                name.setMinWidth(dp(130));
                info[i] = name;
                row.addView(name);
                Button minus = Ui.smallButton(a, "−", Ui.PANEL_LIGHT);
                minus.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        qty[c] = Math.max(1, qty[c] - 1);
                        refreshRow(c);
                    }
                });
                row.addView(minus, Ui.margins(new LinearLayout.LayoutParams(-2, -2), dp(10), 0, 0, 0));
                qtyLabel[i] = Ui.text(a, "1", 20, Ui.TEXT, true);
                qtyLabel[i].setGravity(Gravity.CENTER);
                row.addView(qtyLabel[i], new LinearLayout.LayoutParams(dp(48), -2));
                Button plus = Ui.smallButton(a, "+", Ui.PANEL_LIGHT);
                plus.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        qty[c] = qty[c] + 1;
                        refreshRow(c);
                    }
                });
                row.addView(plus);
                Button plus5 = Ui.smallButton(a, "+5", Ui.PANEL_LIGHT);
                plus5.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        qty[c] = (qty[c] / 5 + 1) * 5; // 1 → 5 → 10 → 15 …
                        refreshRow(c);
                    }
                });
                row.addView(plus5, Ui.margins(new LinearLayout.LayoutParams(-2, -2), dp(4), 0, 0, 0));
                buy[i] = Ui.smallButton(a, "Kaufen", Ui.UP);
                buy[i].setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        trade(c, qty[c]);
                    }
                });
                row.addView(buy[i], Ui.margins(new LinearLayout.LayoutParams(0, -2, 1), dp(10), 0, 0, 0));
                sell[i] = Ui.smallButton(a, "Verkaufen", Ui.DOWN);
                sell[i].setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        trade(c, -qty[c]);
                    }
                });
                row.addView(sell[i], Ui.margins(new LinearLayout.LayoutParams(0, -2, 1), dp(6), 0, 0, 0));
                root.addView(row, Ui.margins(new LinearLayout.LayoutParams(-1, -2), 0, dp(8), 0, 0));
            }
            TextView hint = Ui.text(a, "Tipp: Mit „+“ und „+5“ die Stückzahl wählen (+5 springt auf 5, 10, 15 …). Die Stückzahl bleibt stehen – du kannst also mehrmals hintereinander kaufen oder verkaufen, bis du den Zug beendest.", 13, Ui.MUTED, false);
            root.addView(hint, Ui.margins(new LinearLayout.LayoutParams(-1, -2), 0, dp(8), 0, 0));
        }

        void refresh(JSONObject player, String[] names, int[] prices, int[] bank) {
            cash = player.optInt("cash");
            this.prices = prices;
            this.bank = bank;
            JSONArray sh = player.optJSONArray("shares");
            for (int i = 0; i < 4; i++) owned[i] = sh.optInt(i);
            int maxBuy = view.optInt("maxBuy");
            buyLeft = maxBuy > 0 ? maxBuy - view.optInt("boughtThisTurn") : -1;
            cashLabel.setText("Dein Geld: " + Ui.money(cash) + (buyLeft >= 0 ? "   ·   Du darfst noch " + buyLeft + " Aktien kaufen" : ""));
            for (int i = 0; i < 4; i++) {
                info[i].setText(names[i] + "\nKurs " + prices[i] + " · du: " + owned[i]);
                refreshRow(i);
            }
        }

        void refreshRow(int i) {
            int q = qty[i];
            qtyLabel[i].setText(String.valueOf(q));
            buy[i].setText("Kaufen\n" + Ui.money(q * prices[i]));
            sell[i].setText("Verkaufen\n" + Ui.money(q * prices[i]));
            buy[i].setEnabled(q * prices[i] <= cash && (bank[i] < 0 || q <= bank[i]) && (buyLeft < 0 || q <= buyLeft));
            sell[i].setEnabled(q <= owned[i]);
        }

        void trade(int c, int q) {
            JSONObject o = new JSONObject();
            try {
                o.put("company", c);
                o.put("qty", q);
            } catch (JSONException ignored) {
            }
            act("trade", o);
        }
    }

    // ================================================================= Overlays

    private void showEvent(JSONObject ev) {
        String kind = ev.optString("kind");
        removeBanner();
        boolean risk = "risk".equals(kind) || "riskAnnounce".equals(kind);
        LinearLayout box = Ui.vbox(a);
        box.setBackground(Ui.roundStroke(risk ? Ui.RISK : Ui.PANEL_LIGHT, dp(14), dp(3), risk ? Color.WHITE : Ui.GOLD));
        box.setPadding(dp(18), dp(12), dp(18), dp(12));
        box.addView(Ui.text(a, (risk ? "⚠ " : "") + ev.optString("title"), 22, risk ? Color.WHITE : Ui.GOLD, true));
        box.addView(Ui.text(a, ev.optString("text"), 18, Color.WHITE, true));
        JSONArray lines = ev.optJSONArray("lines");
        if (lines != null) {
            int shown = 0;
            for (int i = 1; i < lines.length() && shown < 6; i++, shown++) {
                box.addView(Ui.text(a, lines.optString(i), 14, Color.WHITE, false));
            }
        }
        final String bankrupt = ev.optString("bankrupt", "");
        if (!bankrupt.isEmpty()) {
            TextView bt = Ui.text(a, "💥 Bankrott: " + bankrupt + " – das Spiel ist für "
                    + (bankrupt.contains(",") ? "sie" : bankrupt) + " beendet. Die anderen spielen weiter.", 17, Color.WHITE, true);
            bt.setBackground(Ui.round(Color.parseColor("#7A1010"), dp(8)));
            bt.setPadding(dp(8), dp(6), dp(8), dp(6));
            box.addView(bt, Ui.margins(new LinearLayout.LayoutParams(-1, -2), 0, dp(6), 0, 0));
        }
        final boolean riskDone = "risk".equals(kind);
        final boolean sticky = riskDone || !bankrupt.isEmpty();
        box.addView(Ui.text(a, riskDone ? "(antippen zum Schließen – danach geht es weiter)" : "(antippen zum Schließen)", 12,
                risk ? Color.WHITE : Ui.MUTED, false));
        box.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                removeBanner();
                // Der ziehende Spieler bestätigt damit die Risikomeldung → erst jetzt kommt die Ersatzkarte
                if (riskDone && view != null && "RISKDONE".equals(view.optString("phase")) && myTurn() && shownPlayer() != null)
                    act("ack", null);
            }
        });
        // unten links über den Handkarten, damit die Kurstafel frei bleibt
        FrameLayout.LayoutParams p = new FrameLayout.LayoutParams(dp(600), -2, Gravity.LEFT | Gravity.BOTTOM);
        p.leftMargin = dp(10);
        p.bottomMargin = dp(10);
        overlay.addView(box, p);
        banner = box;
        box.setAlpha(0f);
        box.animate().alpha(1f).setDuration(250).start();
        handler.removeCallbacks(hideBanner);
        if (!sticky) handler.postDelayed(hideBanner, risk ? 9000 : 6000);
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
        TextView t = Ui.text(a, name + " ist am Zug", 34, Ui.GOLD, true);
        t.setGravity(Gravity.CENTER);
        cover.addView(t);
        TextView t2 = Ui.text(a, "Die anderen bitte nicht auf die Karten schauen 🙂", 16, Ui.TEXT, false);
        t2.setGravity(Gravity.CENTER);
        cover.addView(t2);
        Button show = Ui.button(a, "Meine Karten zeigen", Ui.UP);
        show.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                revealedFor = playerId;
                root.removeView(cover);
                update();
            }
        });
        cover.addView(show, Ui.margins(new LinearLayout.LayoutParams(dp(320), -2), 0, dp(24), 0, 0));
        // alte Abdeckung entfernen
        for (int i = root.getChildCount() - 1; i >= 0; i--) {
            if ("cover".equals(root.getChildAt(i).getTag())) root.removeViewAt(i);
        }
        cover.setTag("cover");
        root.addView(cover, new FrameLayout.LayoutParams(-1, -1));
        revealedFor = -2; // bis zum Antippen verdeckt
    }

    private void showGameOver(String[] names, int[] prices) {
        removeBanner();
        LinearLayout box = Ui.vbox(a);
        box.setBackgroundColor(Color.argb(240, 15, 27, 51));
        box.setGravity(Gravity.CENTER);
        box.setClickable(true);
        LinearLayout panel = Ui.panel(a);
        panel.setLayoutParams(new FrameLayout.LayoutParams(-1, -2));
        panel.addView(Ui.text(a, "🏆 Spielende", 30, Ui.GOLD, true));
        panel.addView(Ui.text(a, "Alle Aktien werden zum Schlusskurs bewertet. Jetzt sind alle Bestände und das ganze Protokoll sichtbar.", 15, Ui.MUTED, false));
        List<JSONObject> ps = new ArrayList<>();
        JSONArray arr = view.optJSONArray("players");
        for (int i = 0; i < arr.length(); i++) ps.add(arr.optJSONObject(i));
        Collections.sort(ps, new Comparator<JSONObject>() {
            @Override
            public int compare(JSONObject x, JSONObject y) {
                boolean bx = x.optBoolean("bankrupt"), by = y.optBoolean("bankrupt");
                if (bx != by) return bx ? 1 : -1;
                return y.optInt("wealth") - x.optInt("wealth");
            }
        });
        int rank = 0;
        for (JSONObject p : ps) {
            rank++;
            int cash = p.optInt("cash");
            int wealth = p.optInt("wealth");
            LinearLayout row = Ui.hbox(a);
            row.setPadding(0, dp(6), 0, dp(6));
            boolean broke = p.optBoolean("bankrupt");
            TextView place = Ui.text(a, broke ? "💥" : rank == 1 ? "🥇" : rank == 2 ? "🥈" : rank == 3 ? "🥉" : rank + ".", 22, Ui.TEXT, true);
            row.addView(place, new LinearLayout.LayoutParams(dp(50), -2));
            row.addView(Ui.text(a, p.optString("name"), 20, rank == 1 ? Ui.GOLD : Ui.TEXT, true), new LinearLayout.LayoutParams(dp(200), -2));
            row.addView(Ui.text(a, broke ? "bankrott – ausgeschieden" : "Geld " + Ui.money(cash) + "  ·  Aktien " + Ui.money(wealth - cash), 15,
                    broke ? Ui.DOWN : Ui.MUTED, false), new LinearLayout.LayoutParams(0, -2, 1));
            TextView total = Ui.text(a, Ui.money(wealth), 20, Ui.TEXT, true);
            total.setGravity(Gravity.END);
            row.addView(total, new LinearLayout.LayoutParams(dp(130), -2));
            panel.addView(row);
            LinearLayout chips = Ui.hbox(a);
            JSONArray sh = p.optJSONArray("shares");
            for (int c = 0; c < 4; c++) {
                TextView chip = Ui.text(a, names[c] + ": " + sh.optInt(c), 13, Ui.isLight(Ui.COMPANY[c]) ? Color.BLACK : Color.WHITE, true);
                chip.setBackground(Ui.round(Ui.COMPANY[c], dp(6)));
                chip.setPadding(dp(6), dp(2), dp(6), dp(2));
                chips.addView(chip, Ui.margins(new LinearLayout.LayoutParams(-2, -2), 0, 0, dp(6), 0));
            }
            panel.addView(chips, Ui.margins(new LinearLayout.LayoutParams(-1, -2), dp(50), 0, 0, dp(4)));
        }
        LinearLayout btns = Ui.hbox(a);
        Button back = Ui.button(a, "Zum Start", Ui.GOLD);
        back.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                host.leaveGame();
            }
        });
        btns.addView(back);
        Button look = Ui.button(a, "Brett", Ui.PANEL_LIGHT);
        final LinearLayout fbox = box;
        look.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                root.removeView(fbox);
            }
        });
        btns.addView(look, Ui.margins(new LinearLayout.LayoutParams(-2, -2), dp(12), 0, 0, 0));
        Button chartBtn = Ui.button(a, "📈 Auswertung", Ui.UP);
        chartBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showCharts();
            }
        });
        btns.addView(chartBtn, Ui.margins(new LinearLayout.LayoutParams(-2, -2), dp(12), 0, 0, 0));
        Button logBtn = Ui.button(a, "Protokoll", Ui.PANEL_LIGHT);
        logBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showFullLog();
            }
        });
        btns.addView(logBtn, Ui.margins(new LinearLayout.LayoutParams(-2, -2), dp(12), 0, 0, 0));
        panel.addView(btns, Ui.margins(new LinearLayout.LayoutParams(-2, -2), 0, dp(16), 0, 0));
        ScrollView sv = new ScrollView(a);
        sv.addView(panel);
        box.addView(sv, new LinearLayout.LayoutParams(dp(760), -2));
        root.addView(box, new FrameLayout.LayoutParams(-1, -1));
    }

    private static final int[] PLAYER_COLORS = {
            Color.parseColor("#FFFFFF"), Color.parseColor("#FF6FB5"), Color.parseColor("#4DD9E8"),
            Color.parseColor("#FF9F40"), Color.parseColor("#B388FF"), Color.parseColor("#C6FF00")};

    /** Grafische Auswertung am Spielende. */
    private void showCharts() {
        final JSONArray hist = view.optJSONArray("history");
        if (hist == null || hist.length() == 0) return;
        final String[] names = names();
        final JSONArray ps = view.optJSONArray("players");
        final int np = ps.length();
        final int steps = hist.length();

        final LinearLayout box = Ui.vbox(a);
        box.setBackgroundColor(Ui.BG);
        box.setClickable(true);
        box.setPadding(dp(10), dp(6), dp(10), dp(10));
        LinearLayout top = Ui.hbox(a);
        top.addView(Ui.text(a, "📈 Auswertung", 22, Ui.GOLD, true), new LinearLayout.LayoutParams(0, -2, 1));
        Button close = Ui.smallButton(a, "Schließen", Ui.PANEL_LIGHT);
        close.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                root.removeView(box);
            }
        });
        top.addView(close);
        box.addView(top);

        final LineChartView chart = new LineChartView(a);
        HorizontalScrollView hs = new HorizontalScrollView(a);
        LinearLayout sel = Ui.hbox(a);
        hs.addView(sel);
        box.addView(hs, Ui.margins(new LinearLayout.LayoutParams(-1, -2), 0, dp(6), 0, dp(6)));
        box.addView(chart, new LinearLayout.LayoutParams(-1, 0, 1));

        // Werte aus dem Verlauf: hist[k].p[spieler][feld], feld 0 = Geld, 1 = Vermögen, 2..5 = Aktien
        final int[][][] data = new int[np][6][steps];
        for (int k = 0; k < steps; k++) {
            JSONArray pl = hist.optJSONObject(k).optJSONArray("p");
            for (int i = 0; i < np; i++) {
                JSONArray r = pl.optJSONArray(i);
                for (int f = 0; f < 6; f++) data[i][f][k] = r.optInt(f);
            }
        }
        final List<String> labels = new ArrayList<>();
        final List<Runnable> actions = new ArrayList<>();
        labels.add("Vermögen");
        actions.add(new Runnable() {
            @Override
            public void run() {
                List<LineChartView.Series> l = new ArrayList<>();
                for (int i = 0; i < np; i++) l.add(new LineChartView.Series(ps.optJSONObject(i).optString("name"), PLAYER_COLORS[i % 6], data[i][1]));
                chart.setData("Vermögen (Geld + Aktien zum jeweiligen Kurs)", " €", l);
            }
        });
        labels.add("Guthaben");
        actions.add(new Runnable() {
            @Override
            public void run() {
                List<LineChartView.Series> l = new ArrayList<>();
                for (int i = 0; i < np; i++) l.add(new LineChartView.Series(ps.optJSONObject(i).optString("name"), PLAYER_COLORS[i % 6], data[i][0]));
                chart.setData("Guthaben (Bargeld)", " €", l);
            }
        });
        for (int i = 0; i < np; i++) {
            final int pi = i;
            final String pn = ps.optJSONObject(i).optString("name");
            labels.add("Aktien von " + pn);
            actions.add(new Runnable() {
                @Override
                public void run() {
                    List<LineChartView.Series> l = new ArrayList<>();
                    for (int c = 0; c < 4; c++) l.add(new LineChartView.Series(names[c], Ui.COMPANY[c], data[pi][2 + c]));
                    chart.setData("Aktienanzahl von " + pn + " je Firma", "", l);
                }
            });
        }
        for (int c = 0; c < 4; c++) {
            final int ci = c;
            labels.add("Aktionäre " + names[c]);
            actions.add(new Runnable() {
                @Override
                public void run() {
                    List<LineChartView.Series> l = new ArrayList<>();
                    for (int i = 0; i < np; i++) l.add(new LineChartView.Series(ps.optJSONObject(i).optString("name"), PLAYER_COLORS[i % 6], data[i][2 + ci]));
                    chart.setData("Aktienbesitz an " + names[ci] + " je Spieler", "", l);
                }
            });
        }
        labels.add("Kurse");
        actions.add(new Runnable() {
            @Override
            public void run() {
                List<LineChartView.Series> l = new ArrayList<>();
                for (int c = 0; c < 4; c++) {
                    int[] v = new int[steps];
                    for (int k = 0; k < steps; k++) v[k] = hist.optJSONObject(k).optJSONArray("prices").optInt(c);
                    l.add(new LineChartView.Series(names[c], Ui.COMPANY[c], v));
                }
                chart.setData("Kursverlauf", "", l);
            }
        });
        final List<Button> buttons = new ArrayList<>();
        for (int k = 0; k < labels.size(); k++) {
            final int idx = k;
            final Button b = Ui.smallButton(a, labels.get(k), Ui.PANEL_LIGHT);
            b.setPadding(dp(12), dp(6), dp(12), dp(6));
            b.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    for (Button o : buttons) o.setBackground(Ui.round(Ui.PANEL_LIGHT, dp(10)));
                    b.setBackground(Ui.round(Ui.darker(Ui.GOLD), dp(10)));
                    actions.get(idx).run();
                }
            });
            buttons.add(b);
            sel.addView(b, Ui.margins(new LinearLayout.LayoutParams(-2, -2), 0, 0, dp(6), 0));
        }
        root.addView(box, new FrameLayout.LayoutParams(-1, -1));
        buttons.get(0).performClick();
    }

    private void showMenu() {
        List<String> items = new ArrayList<>();
        items.add("Spielregeln");
        items.add("Ganzes Protokoll");
        if (view != null && "OVER".equals(view.optString("phase"))) items.add("Auswertung (Grafiken)");
        if (session.isHost && view != null && !"OVER".equals(view.optString("phase"))) items.add("Spiel jetzt beenden (für alle)");
        items.add("Spiel verlassen");
        final String[] arr = items.toArray(new String[0]);
        new AlertDialog.Builder(a).setTitle("Menü").setItems(arr, new DialogInterface.OnClickListener() {
            @Override
            public void onClick(DialogInterface d, int which) {
                String s = arr[which];
                if (s.startsWith("Spielregeln")) host.showRules();
                else if (s.startsWith("Ganzes")) showFullLog();
                else if (s.startsWith("Auswertung")) showCharts();
                else if (s.startsWith("Spiel jetzt")) {
                    new AlertDialog.Builder(a).setMessage("Spiel für alle beenden und auswerten?")
                            .setPositiveButton("Ja, beenden", new DialogInterface.OnClickListener() {
                                @Override
                                public void onClick(DialogInterface d2, int w) {
                                    host.endGameForAll();
                                }
                            }).setNegativeButton("Nein", null).show();
                } else confirmLeave();
            }
        }).show();
    }

    public void confirmLeave() {
        boolean over = view != null && "OVER".equals(view.optString("phase"));
        if (over) {
            host.leaveGame();
            return;
        }
        new AlertDialog.Builder(a)
                .setMessage(session.isHost
                        ? "Du bist der Gastgeber. Wenn du gehst, endet das Spiel für alle. Wirklich verlassen?"
                        : "Spiel verlassen? Du kannst später über „Einem Spiel beitreten“ wieder einsteigen.")
                .setPositiveButton("Verlassen", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int w) {
                        host.leaveGame();
                    }
                })
                .setNegativeButton("Weiterspielen", null).show();
    }

    private void showFullLog() {
        if (view == null) return;
        JSONArray lg = view.optJSONArray("log");
        StringBuilder s = new StringBuilder();
        for (int i = lg.length() - 1; i >= 0; i--) s.append(lg.optString(i)).append("\n");
        TextView t = Ui.text(a, s.toString(), 15, Ui.TEXT, false);
        t.setPadding(dp(16), dp(12), dp(16), dp(12));
        t.setBackgroundColor(Ui.BG);
        ScrollView sv = new ScrollView(a);
        sv.addView(t);
        new AlertDialog.Builder(a).setTitle("Protokoll (neueste oben)").setView(sv).setPositiveButton("OK", null).show();
    }

    public void dispose() {
        handler.removeCallbacksAndMessages(null);
        if (tradeDialog != null) tradeDialog.dismiss();
    }

    @SuppressWarnings("unused")
    private static void removeFromParent(View v) {
        if (v.getParent() instanceof ViewGroup) ((ViewGroup) v.getParent()).removeView(v);
    }
}
