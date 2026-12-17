package de.bb6.staedtereise.ui;

import android.app.AlertDialog;
import android.content.Context;
import android.content.DialogInterface;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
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

import java.util.HashSet;
import java.util.Set;

import de.bb6.staedtereise.game.Board;
import de.bb6.staedtereise.game.Config;
import de.bb6.staedtereise.net.GameSession;

/** Der Spielbildschirm: links die Karte, rechts Würfel, Ziele und Mitspieler. */
public class GameScreen implements BoardView.Listener {

    public interface Host {
        void showRules();

        void leaveGame();

        void endGameForAll();
    }

    public final View root;
    private final Context ctx;
    private final GameSession session;
    private final Host host;
    private final Board b = Board.INSTANCE;

    private final BoardView board;
    private final DiceView dice;
    private final TextView turnLabel, messageView, infoView, tripTitle;
    private final Button rollBtn, flyBtn, cancelFlyBtn, revealBtn;
    private final LinearLayout targetBox, playersBox, side, overBox, actionBox, quizBox;
    private final View turnDot;

    private JSONObject view;
    private boolean flyMode = false;
    private boolean reveal = false;
    private int lastCurrent = -1;
    /** Das Quiz-Ergebnis bleibt sichtbar, bis sich wieder eine Figur bewegt. */
    private int resSeen = -1, resAnim = -1;

    public GameScreen(Context c, GameSession s, Host h, boolean demo) {
        ctx = c;
        session = s;
        host = h;
        LinearLayout r = Ui.hbox(c);
        r.setGravity(Gravity.TOP);
        r.setBackgroundColor(Ui.BG);
        root = r;

        // ---- Karte mit Zoom-Knöpfen
        FrameLayout mapFrame = new FrameLayout(c);
        board = new BoardView(c);
        board.setRelief(c.getSharedPreferences("staedtereise", Context.MODE_PRIVATE).getBoolean("relief", true));
        board.setListener(this);
        mapFrame.addView(board, new FrameLayout.LayoutParams(-1, -1));
        LinearLayout zoomBar = Ui.vbox(c);
        zoomBar.addView(zoomButton("+", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                board.zoomIn();
            }
        }));
        zoomBar.addView(zoomButton("−", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                board.zoomOut();
            }
        }));
        zoomBar.addView(zoomButton("◎", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                JSONObject p = shownPlayer();
                if (p == null && view != null) p = player(view.optInt("current"));
                if (p != null) board.centerOn(p.optInt("pos"));
            }
        }));
        zoomBar.addView(zoomButton("▣", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                board.showWhole();
            }
        }));
        FrameLayout.LayoutParams zl = new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.LEFT);
        zl.setMargins(Ui.dp(c, 6), 0, 0, Ui.dp(c, 6));
        mapFrame.addView(zoomBar, zl);
        r.addView(mapFrame, new LinearLayout.LayoutParams(0, -1, 1.25f));

        // ---- Seitenleiste
        ScrollView sv = new ScrollView(c);
        side = Ui.vbox(c);
        int p = Ui.dp(c, 10);
        side.setPadding(p, p, p, p);
        sv.addView(side);
        r.addView(sv, new LinearLayout.LayoutParams(0, -1, 1f));

        LinearLayout head = Ui.hbox(c);
        turnDot = new View(c);
        head.addView(turnDot, Ui.margins(new LinearLayout.LayoutParams(Ui.dp(c, 22), Ui.dp(c, 22)), 0, 0, Ui.dp(c, 8), 0));
        turnLabel = Ui.text(c, "", 22, Ui.GOLD, true);
        head.addView(turnLabel, new LinearLayout.LayoutParams(0, -2, 1));
        Button menu = Ui.smallButton(c, "Menü", Ui.PANEL_LIGHT);
        menu.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showMenu();
            }
        });
        head.addView(menu);
        side.addView(head);

        actionBox = Ui.hbox(c);
        dice = new DiceView(c);
        actionBox.addView(dice, new LinearLayout.LayoutParams(Ui.dp(c, 78), Ui.dp(c, 78)));
        LinearLayout btns = Ui.vbox(c);
        rollBtn = Ui.button(c, "🎲 Würfeln", Ui.GREEN);
        rollBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                flyMode = false;
                act("roll", null, 0);
            }
        });
        btns.addView(rollBtn, new LinearLayout.LayoutParams(-1, -2));
        LinearLayout flyRow = Ui.hbox(c);
        flyBtn = Ui.button(c, "✈ Fliegen", Ui.SKY);
        flyBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                flyMode = true;
                render();
            }
        });
        flyRow.addView(flyBtn, new LinearLayout.LayoutParams(0, -2, 1));
        cancelFlyBtn = Ui.button(c, "Doch nicht fliegen", Ui.PANEL_LIGHT);
        cancelFlyBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                flyMode = false;
                render();
            }
        });
        flyRow.addView(cancelFlyBtn, new LinearLayout.LayoutParams(0, -2, 1));
        btns.addView(flyRow, Ui.margins(new LinearLayout.LayoutParams(-1, -2), 0, Ui.dp(c, 6), 0, 0));
        actionBox.addView(btns, Ui.margins(new LinearLayout.LayoutParams(0, -2, 1), Ui.dp(c, 10), 0, 0, 0));
        side.addView(actionBox, Ui.margins(new LinearLayout.LayoutParams(-1, -2), 0, Ui.dp(c, 8), 0, 0));

        quizBox = Ui.vbox(c);
        side.addView(quizBox, new LinearLayout.LayoutParams(-1, -2));

        if (demo) {
            // Nur für automatische Tests: wählt das erste grüne Feld
            Button t = Ui.smallButton(c, "Test-Zug", Ui.PANEL_LIGHT);
            t.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    JSONArray re = view != null ? view.optJSONArray("reach") : null;
                    if (re != null && re.length() > 0) act("move", "node", re.optInt(re.length() - 1));
                }
            });
            side.addView(t);
        }
        messageView = Ui.text(c, "", 17, Ui.TEXT, false);
        messageView.setBackground(Ui.round(Ui.PANEL, Ui.dp(c, 10)));
        messageView.setPadding(p, p, p, p);
        side.addView(messageView, Ui.margins(new LinearLayout.LayoutParams(-1, -2), 0, Ui.dp(c, 8), 0, 0));
        infoView = Ui.text(c, "Tipp: Stadt antippen zeigt ihren Namen. Zoomen mit zwei Fingern oder den Knöpfen links unten.", 14, Ui.MUTED, false);
        side.addView(infoView, Ui.margins(new LinearLayout.LayoutParams(-1, -2), 0, Ui.dp(c, 4), 0, 0));

        overBox = Ui.vbox(c);
        side.addView(overBox, new LinearLayout.LayoutParams(-1, -2));

        LinearLayout trip = Ui.panel(c);
        tripTitle = Ui.text(c, "", 18, Ui.GOLD, true);
        trip.addView(tripTitle);
        targetBox = Ui.vbox(c);
        trip.addView(targetBox);
        revealBtn = Ui.button(c, "Meine Ziele zeigen", Ui.PANEL_LIGHT);
        revealBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                reveal = !reveal;
                render();
            }
        });
        trip.addView(revealBtn, Ui.margins(new LinearLayout.LayoutParams(-1, -2), 0, Ui.dp(c, 6), 0, 0));
        side.addView(trip, Ui.margins(new LinearLayout.LayoutParams(-1, -2), 0, Ui.dp(c, 10), 0, 0));

        LinearLayout pl = Ui.panel(c);
        pl.addView(Ui.text(c, "Mitspieler", 18, Ui.GOLD, true));
        playersBox = Ui.vbox(c);
        pl.addView(playersBox);
        side.addView(pl, Ui.margins(new LinearLayout.LayoutParams(-1, -2), 0, Ui.dp(c, 10), 0, 0));
    }

    private Button zoomButton(String s, View.OnClickListener l) {
        Button b = Ui.smallButton(ctx, s, Color.argb(200, 31, 49, 82));
        b.setTextSize(20);
        b.setOnClickListener(l);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(Ui.dp(ctx, 50), Ui.dp(ctx, 46));
        lp.setMargins(0, Ui.dp(ctx, 4), 0, 0);
        b.setLayoutParams(lp);
        return b;
    }

    public void dispose() {
    }

    public void update() {
        view = session.view();
        render();
    }

    // ------------------------------------------------------------ Hilfen

    private JSONObject player(int id) {
        JSONArray ps = view.optJSONArray("players");
        for (int i = 0; ps != null && i < ps.length(); i++) {
            JSONObject p = ps.optJSONObject(i);
            if (p.optInt("id") == id) return p;
        }
        return null;
    }

    private boolean isMine(int id) {
        JSONArray m = view.optJSONArray("mine");
        for (int i = 0; m != null && i < m.length(); i++) if (m.optInt(i) == id) return true;
        return false;
    }

    private int mineCount() {
        JSONArray m = view.optJSONArray("mine");
        return m == null ? 0 : m.length();
    }

    /** Der Spieler, dessen Reise rechts gezeigt wird. */
    private JSONObject shownPlayer() {
        if (view == null) return null;
        int cur = view.optInt("current");
        if (isMine(cur)) return player(cur);
        JSONArray m = view.optJSONArray("mine");
        return m != null && m.length() > 0 ? player(m.optInt(0)) : null;
    }

    private boolean over() {
        return "OVER".equals(view.optString("phase"));
    }

    // ------------------------------------------------------------ Anzeige

    private void render() {
        if (view == null) return;
        Config cfg = Config.fromJson(view.optJSONObject("config"));
        JSONArray ps = view.optJSONArray("players");
        int n = ps.length();
        int cur = view.optInt("current");
        String phase = view.optString("phase");
        if (cur != lastCurrent) {
            reveal = false;
            flyMode = false;
        }
        lastCurrent = cur;
        JSONObject curP = player(cur);
        boolean myTurn = isMine(cur) && !over();

        // Karte
        int[] pos = new int[n], col = new int[n], homes = new int[n];
        for (int i = 0; i < n; i++) {
            JSONObject p = ps.optJSONObject(i);
            pos[i] = p.optInt("pos");
            col[i] = Ui.PLAYER[p.optInt("id") % Ui.PLAYER.length];
            homes[i] = p.optInt("home");
        }
        board.setPlayers(pos, col, homes, over() ? -1 : cur);
        JSONObject a = view.optJSONObject("anim");
        if (a != null) {
            JSONArray ap = a.optJSONArray("path");
            int[] path = new int[ap == null ? 0 : ap.length()];
            for (int i = 0; i < path.length; i++) path[i] = ap.optInt(i);
            board.animate(a.optInt("seq"), a.optInt("pid"), path, a.optBoolean("fly"));
        }
        boolean canFly = myTurn && view.optBoolean("canFly");
        if (!canFly) flyMode = false;
        Set<Integer> sel = new HashSet<>();
        if (myTurn && "MOVE".equals(phase)) {
            JSONArray re = view.optJSONArray("reach");
            for (int i = 0; re != null && i < re.length(); i++) sel.add(re.optInt(i));
        } else if (flyMode && curP != null) {
            for (int i = 0; i < b.cityCount; i++) if (b.airport[i] && i != curP.optInt("pos")) sel.add(i);
        }
        board.setSelectable(sel, flyMode);

        // Kopfzeile
        GradientDrawable dot = new GradientDrawable();
        dot.setShape(GradientDrawable.OVAL);
        dot.setColor(curP != null ? Ui.PLAYER[cur % Ui.PLAYER.length] : Ui.MUTED);
        dot.setStroke(Ui.dp(ctx, 2), Color.WHITE);
        turnDot.setBackground(dot);
        turnDot.setVisibility(over() ? View.GONE : View.VISIBLE);
        if (over()) {
            turnLabel.setText("Spielende");
        } else if (curP != null) {
            turnLabel.setText(myTurn && mineCount() == 1 ? "Du bist dran!" : (curP.optInt("bot") > 0 ? "🤖 " : "") + curP.optString("name") + " ist dran");
        }
        dice.set(view.optInt("die"), true);
        actionBox.setVisibility(over() ? View.GONE : View.VISIBLE);
        rollBtn.setEnabled(myTurn && "ROLL".equals(phase) && !flyMode);
        flyBtn.setVisibility(cfg.flights ? View.VISIBLE : View.GONE);
        flyBtn.setEnabled(canFly && !flyMode);
        cancelFlyBtn.setVisibility(flyMode ? View.VISIBLE : View.GONE);
        if (flyMode) {
            messageView.setText("Tippe auf den Flughafen (blau blinkend), zu dem du fliegen möchtest.");
        } else if (!myTurn && !over() && curP != null) {
            messageView.setText(view.optString("msg") + "\n\n" + (curP.optInt("bot") > 0 ? "🤖 " + curP.optString("name") + " (Computer) ist am Zug …"
                    : "Warte auf " + curP.optString("name") + " …"));
        } else {
            String msg = view.optString("msg");
            if (myTurn && "QUIZ".equals(phase)) msg += "\n\n" + curP.optString("name") + ": Bitte die Quizfrage beantworten.";
            if (myTurn && "ROLL".equals(phase)) msg += "\n\n" + curP.optString("name") + ": Bitte würfeln" + (canFly ? " oder fliegen." : ".");
            messageView.setText(msg);
        }

        renderQuiz(myTurn, phase);

        // Eigene Reise
        JSONObject me = shownPlayer();
        targetBox.removeAllViews();
        boolean hideAsk = cfg.secret && mineCount() > 1 && !over();
        boolean visible = !hideAsk || reveal;
        revealBtn.setVisibility(hideAsk ? View.VISIBLE : View.GONE);
        revealBtn.setText(reveal ? "Ziele verbergen" : "Meine Ziele zeigen (" + (me != null ? me.optString("name") : "") + ")");
        if (me == null) {
            tripTitle.setText("Zuschauer");
            board.setTargets(null, null, 0);
        } else {
            tripTitle.setText("Reise von " + me.optString("name") + " · Heimat: " + b.name(me.optInt("home")));
            JSONArray ts = me.optJSONArray("targets");
            int[] t = new int[ts == null ? 0 : ts.length()];
            boolean[] ok = new boolean[t.length];
            for (int i = 0; i < t.length; i++) {
                t[i] = ts.optJSONObject(i).optInt("c");
                ok[i] = ts.optJSONObject(i).optBoolean("ok");
            }
            if (visible) {
                board.setTargets(t, ok, Color.parseColor("#FFD400"));
                addCards(targetBox, t, ok, me);
            } else {
                board.setTargets(null, null, 0);
                targetBox.addView(Ui.text(ctx, "Die Zielkarten sind verdeckt. " + me.optString("name")
                        + " hat " + me.optInt("done") + " von " + me.optInt("total") + " Zielen geschafft.", 16, Ui.MUTED, false));
            }
        }

        // Mitspieler
        playersBox.removeAllViews();
        for (int i = 0; i < n; i++) {
            JSONObject p = ps.optJSONObject(i);
            LinearLayout row = Ui.hbox(ctx);
            View d = new View(ctx);
            GradientDrawable g = new GradientDrawable();
            g.setShape(GradientDrawable.OVAL);
            g.setColor(Ui.PLAYER[p.optInt("id") % Ui.PLAYER.length]);
            g.setStroke(Ui.dp(ctx, 2), Color.WHITE);
            d.setBackground(g);
            row.addView(d, Ui.margins(new LinearLayout.LayoutParams(Ui.dp(ctx, 16), Ui.dp(ctx, 16)), 0, 0, Ui.dp(ctx, 8), 0));
            StringBuilder sb = new StringBuilder();
            sb.append(p.optString("name"));
            if (p.optInt("bot") > 0) sb.append(" 🤖");
            if (p.optBoolean("skip")) sb.append("  ⏸ setzt aus");
            if (p.optInt("rank") > 0) sb.append(p.optInt("rank") == 1 ? "  🏆 Platz 1" : "  Platz " + p.optInt("rank"));
            if (!p.optBoolean("conn", true)) sb.append("  (nicht verbunden)");
            sb.append("\n").append(p.optInt("done")).append(" von ").append(p.optInt("total")).append(" Zielen · Heimat ")
                    .append(b.name(p.optInt("home"))).append(" · ").append(b.isCity(p.optInt("pos")) ? "in " + b.name(p.optInt("pos")) : "unterwegs");
            JSONArray ts = p.optJSONArray("targets");
            if (ts != null && (!cfg.secret || over()) && p != me) {
                sb.append("\nZiele: ");
                for (int k = 0; k < ts.length(); k++) {
                    if (k > 0) sb.append(", ");
                    if (ts.optJSONObject(k).optBoolean("ok")) sb.append("✓");
                    sb.append(b.name(ts.optJSONObject(k).optInt("c")));
                }
            }
            TextView tv = Ui.text(ctx, sb.toString(), 15, p.optInt("id") == cur && !over() ? Ui.GOLD : Ui.TEXT, p.optInt("id") == cur && !over());
            row.addView(tv, new LinearLayout.LayoutParams(0, -2, 1));
            playersBox.addView(row, Ui.margins(new LinearLayout.LayoutParams(-1, -2), 0, Ui.dp(ctx, 6), 0, 0));
        }

        // Spielende
        overBox.removeAllViews();
        if (over()) showOver(ps);
    }

    /** Quizfrage (mit 4 Antwortknöpfen) oder das Ergebnis der letzten Frage. */
    private void renderQuiz(boolean myTurn, String phase) {
        quizBox.removeAllViews();
        JSONObject q = view.optJSONObject("quiz");
        JSONObject res = view.optJSONObject("quizRes");
        JSONObject a = view.optJSONObject("anim");
        int animSeq = a != null ? a.optInt("seq") : 0;
        if ("QUIZ".equals(phase) && q != null) {
            JSONObject who = player(q.optInt("pid"));
            LinearLayout p = Ui.panel(ctx);
            p.setBackground(Ui.roundStroke(Ui.PANEL, Ui.dp(ctx, 10), Ui.dp(ctx, 3), Ui.GOLD));
            p.addView(Ui.text(ctx, "❓ Quizfrage zu " + b.name(q.optInt("city"))
                    + (who != null ? " für " + who.optString("name") : ""), 18, Ui.GOLD, true));
            p.addView(Ui.text(ctx, q.optString("q"), 19, Ui.TEXT, true),
                    Ui.margins(new LinearLayout.LayoutParams(-1, -2), 0, Ui.dp(ctx, 6), 0, Ui.dp(ctx, 4)));
            JSONArray ans = q.optJSONArray("a");
            String[] letter = {"A", "B", "C", "D"};
            for (int i = 0; ans != null && i < ans.length(); i++) {
                Button bt = Ui.button(ctx, letter[i] + ")  " + ans.optString(i), Ui.PANEL_LIGHT);
                bt.setTextSize(17);
                bt.setGravity(Gravity.CENTER_VERTICAL | Gravity.LEFT);
                bt.setAllCaps(false);
                bt.setEnabled(myTurn);
                final int choice = i;
                bt.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        act("answer", "choice", choice);
                    }
                });
                p.addView(bt, Ui.margins(new LinearLayout.LayoutParams(-1, -2), 0, Ui.dp(ctx, 5), 0, 0));
            }
            p.addView(Ui.text(ctx, myTurn ? "Richtig: weiter wie gewohnt. Falsch: eine Runde aussetzen."
                    : (who != null && who.optInt("bot") > 0 ? "🤖 Der Computer überlegt …" : "Warte auf die Antwort …"), 14, Ui.MUTED, false),
                    Ui.margins(new LinearLayout.LayoutParams(-1, -2), 0, Ui.dp(ctx, 6), 0, 0));
            quizBox.addView(p, Ui.margins(new LinearLayout.LayoutParams(-1, -2), 0, Ui.dp(ctx, 8), 0, 0));
            return;
        }
        if (res == null) return;
        int seq = res.optInt("seq");
        if (seq != resSeen) {
            resSeen = seq;
            resAnim = animSeq;
        }
        if (animSeq != resAnim) return; // inzwischen ist wieder jemand gefahren
        JSONObject who = player(res.optInt("pid"));
        int right = res.optInt("right"), chosen = res.optInt("chosen");
        boolean ok = right == chosen;
        LinearLayout p = Ui.panel(ctx);
        p.setBackground(Ui.roundStroke(Ui.PANEL, Ui.dp(ctx, 10), Ui.dp(ctx, 3), ok ? Ui.GREEN : Ui.RED));
        p.addView(Ui.text(ctx, (ok ? "✅ Richtig!" : "❌ Leider falsch!") + (who != null ? "  (" + who.optString("name") + ", " + b.name(res.optInt("city")) + ")" : ""),
                18, ok ? Ui.GREEN : Ui.RED, true));
        p.addView(Ui.text(ctx, res.optString("q"), 16, Ui.TEXT, false),
                Ui.margins(new LinearLayout.LayoutParams(-1, -2), 0, Ui.dp(ctx, 4), 0, 0));
        JSONArray ans = res.optJSONArray("a");
        for (int i = 0; ans != null && i < ans.length(); i++) {
            if (i != right && i != chosen) continue;
            String mark = i == right ? "✓ " : "✗ ";
            TextView tv = Ui.text(ctx, mark + ans.optString(i), 16, Color.WHITE, true);
            int pad = Ui.dp(ctx, 6);
            tv.setPadding(pad, pad, pad, pad);
            tv.setBackground(Ui.round(i == right ? Ui.GREEN : Ui.RED, Ui.dp(ctx, 6)));
            p.addView(tv, Ui.margins(new LinearLayout.LayoutParams(-1, -2), 0, Ui.dp(ctx, 4), 0, 0));
        }
        if (!ok) p.addView(Ui.text(ctx, "⏸ " + (who != null ? who.optString("name") : "") + " setzt eine Runde aus.", 15, Ui.MUTED, false),
                Ui.margins(new LinearLayout.LayoutParams(-1, -2), 0, Ui.dp(ctx, 4), 0, 0));
        quizBox.addView(p, Ui.margins(new LinearLayout.LayoutParams(-1, -2), 0, Ui.dp(ctx, 8), 0, 0));
    }

    private void addCards(LinearLayout box, int[] t, boolean[] ok, JSONObject me) {
        LinearLayout row = null;
        for (int i = 0; i < t.length; i++) {
            if (i % 2 == 0) {
                row = Ui.hbox(ctx);
                box.addView(row, Ui.margins(new LinearLayout.LayoutParams(-1, -2), 0, Ui.dp(ctx, 6), 0, 0));
            }
            int reg = b.region(t[i]);
            TextView card = Ui.text(ctx, (ok[i] ? "✓ " : "") + b.name(t[i]) + (b.airport[t[i]] ? " ✈" : "") + "\n" + Board.regionName(reg), 16, Color.WHITE, true);
            card.setGravity(Gravity.CENTER);
            int pad = Ui.dp(ctx, 6);
            card.setPadding(pad, pad, pad, pad);
            int colr = Ui.REGION[reg];
            card.setBackground(Ui.roundStroke(ok[i] ? Ui.darker(Ui.darker(colr)) : colr, Ui.dp(ctx, 8), Ui.dp(ctx, 2), ok[i] ? Ui.GREEN : Color.WHITE));
            if (ok[i]) card.setAlpha(0.75f);
            final int city = t[i];
            card.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    board.centerOn(city);
                }
            });
            row.addView(card, Ui.margins(new LinearLayout.LayoutParams(0, -2, 1), i % 2 == 1 ? Ui.dp(ctx, 6) : 0, 0, 0, 0));
        }
        if (t.length % 2 == 1 && row != null) row.addView(new View(ctx), Ui.margins(new LinearLayout.LayoutParams(0, 1, 1), Ui.dp(ctx, 6), 0, 0, 0));
        boolean all = true;
        for (boolean o : ok) all &= o;
        TextView hint = Ui.text(ctx, all ? "Alle Ziele geschafft – jetzt zurück nach " + b.name(me.optInt("home")) + "! 🏠"
                : "Karte antippen = Stadt auf der Karte suchen.", 14, all ? Ui.GOLD : Ui.MUTED, all);
        box.addView(hint, Ui.margins(new LinearLayout.LayoutParams(-1, -2), 0, Ui.dp(ctx, 6), 0, 0));
    }

    private void showOver(JSONArray ps) {
        LinearLayout p = Ui.panel(ctx);
        p.addView(Ui.text(ctx, "🏁 Endstand", 22, Ui.GOLD, true));
        JSONObject[] sorted = new JSONObject[ps.length()];
        for (int i = 0; i < ps.length(); i++) sorted[i] = ps.optJSONObject(i);
        java.util.Arrays.sort(sorted, new java.util.Comparator<JSONObject>() {
            @Override
            public int compare(JSONObject x, JSONObject y) {
                return x.optInt("rank") - y.optInt("rank");
            }
        });
        for (JSONObject q : sorted) {
            String medal = q.optInt("rank") == 1 ? "🥇" : q.optInt("rank") == 2 ? "🥈" : q.optInt("rank") == 3 ? "🥉" : "  ";
            p.addView(Ui.text(ctx, medal + " " + q.optInt("rank") + ". " + q.optString("name") + " – " + q.optInt("done") + "/" + q.optInt("total")
                    + " Ziele, " + q.optInt("steps") + " Schritte, " + q.optInt("turns") + " Züge" + (q.optInt("flights") > 0 ? ", " + q.optInt("flights") + "× geflogen" : ""), 17, Ui.TEXT, q.optInt("rank") == 1));
        }
        Button again = Ui.button(ctx, "Zurück zum Start", Ui.GOLD);
        again.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                host.leaveGame();
            }
        });
        p.addView(again, Ui.margins(new LinearLayout.LayoutParams(-1, -2), 0, Ui.dp(ctx, 10), 0, 0));
        overBox.addView(p, Ui.margins(new LinearLayout.LayoutParams(-1, -2), 0, Ui.dp(ctx, 10), 0, 0));
    }

    // ------------------------------------------------------------ Eingaben

    private void act(String what, String key, int value) {
        if (view == null) return;
        try {
            JSONObject o = new JSONObject();
            o.put("a", what);
            o.put("pid", view.optInt("current"));
            if (key != null) o.put(key, value);
            session.act(o);
        } catch (JSONException ignored) {
        }
    }

    @Override
    public void onNodeChosen(int node) {
        if (view == null || board.animating()) return;
        if (flyMode) {
            flyMode = false;
            act("fly", "city", node);
        } else {
            act("move", "node", node);
        }
    }

    @Override
    public void onCityInfo(int city) {
        infoView.setText("📍 " + b.name(city) + " – Gebiet " + Board.regionName(b.region(city)) + (b.airport[city] ? " – mit Flughafen ✈" : ""));
        infoView.setTextColor(Ui.TEXT);
    }

    // ------------------------------------------------------------ Menü

    private void showMenu() {
        final boolean isHost = session.isHost;
        final String[] items = {"Spielregeln", "Spielverlauf", isHost ? "Spiel jetzt beenden (Wertung)" : "Spiel verlassen", "Zum Startbildschirm",
                board.relief() ? "Kartenbild: schlicht (ohne Höhen)" : "Kartenbild: mit Höhen (Relief)"};
        new AlertDialog.Builder(ctx).setTitle("Menü").setItems(items, new DialogInterface.OnClickListener() {
            @Override
            public void onClick(DialogInterface d, int which) {
                if (which == 0) host.showRules();
                else if (which == 1) showLog();
                else if (which == 2) {
                    if (isHost) confirmEnd();
                    else confirmLeave();
                } else if (which == 4) {
                    boolean on = !board.relief();
                    board.setRelief(on);
                    ctx.getSharedPreferences("staedtereise", Context.MODE_PRIVATE).edit().putBoolean("relief", on).apply();
                } else confirmLeave();
            }
        }).setNegativeButton("Schließen", null).show();
    }

    private void showLog() {
        JSONArray lg = view != null ? view.optJSONArray("log") : null;
        StringBuilder sb = new StringBuilder();
        for (int i = lg == null ? -1 : lg.length() - 1; i >= 0; i--) sb.append("• ").append(lg.optString(i)).append("\n");
        TextView tv = Ui.text(ctx, sb.toString(), 16, Color.BLACK, false);
        int p = Ui.dp(ctx, 16);
        tv.setPadding(p, p, p, p);
        ScrollView sv = new ScrollView(ctx);
        sv.addView(tv);
        new AlertDialog.Builder(ctx).setTitle("Spielverlauf (neueste oben)").setView(sv).setPositiveButton("OK", null).show();
    }

    private void confirmEnd() {
        new AlertDialog.Builder(ctx).setTitle("Spiel beenden?")
                .setMessage("Das Spiel wird jetzt gewertet: Wer mehr Ziele geschafft hat und näher an zu Hause ist, liegt vorne.")
                .setPositiveButton("Ja, beenden", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int w) {
                        host.endGameForAll();
                    }
                }).setNegativeButton("Weiterspielen", null).show();
    }

    public void confirmLeave() {
        if (view != null && over()) {
            host.leaveGame();
            return;
        }
        String msg = session.isHost && !session.allLocal()
                ? "Du bist der Gastgeber. Wenn du gehst, ist das Spiel für alle Tablets vorbei."
                : session.isHost ? "Das Spiel wird gespeichert. Du kannst es später mit „Weiterspielen“ fortsetzen."
                : "Du verlässt das Spiel. Mit „Beitreten“ kannst du später wieder einsteigen.";
        new AlertDialog.Builder(ctx).setTitle("Zum Startbildschirm?").setMessage(msg)
                .setPositiveButton("Ja", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface d, int w) {
                        host.leaveGame();
                    }
                }).setNegativeButton("Abbrechen", null).show();
    }

    public void toast(String s) {
        messageView.setText(s);
    }
}
