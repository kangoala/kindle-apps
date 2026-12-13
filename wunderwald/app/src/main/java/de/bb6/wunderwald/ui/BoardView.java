package de.bb6.wunderwald.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.view.MotionEvent;
import android.view.View;

import java.util.Collections;
import java.util.Set;

import de.bb6.wunderwald.game.Board;
import de.bb6.wunderwald.game.Game;

/** Zeichnet den Wald, die Wege, Bäume, das Schloss und die Figuren. */
public class BoardView extends View {

    public interface Listener {
        void onField(int field);

        void onTree(int tree);
    }

    private Game game;
    private Listener listener;
    /** Am Spielende: alle Schätze zeigen. */
    private boolean showAll;

    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private float S, ox, oy;

    public BoardView(Context c) {
        super(c);
        text.setTextAlign(Paint.Align.CENTER);
    }

    public void setGame(Game g, Listener l) {
        game = g;
        listener = l;
        invalidate();
    }

    public void setShowAll(boolean b) {
        showAll = b;
        invalidate();
    }

    private float x(int field) {
        return ox + game.board.pos.get(field)[0] * S;
    }

    private float y(int field) {
        return oy + game.board.pos.get(field)[1] * S;
    }

    @Override
    protected void onDraw(Canvas c) {
        if (game == null) return;
        Board b = game.board;
        S = Math.min(getWidth(), getHeight());
        ox = (getWidth() - S) / 2f;
        oy = (getHeight() - S) / 2f;
        float cx = ox + S / 2, cy = oy + S / 2;

        // Waldboden
        p.setStyle(Paint.Style.FILL);
        p.setShader(new RadialGradient(cx, cy, S * 0.5f,
                new int[]{Color.parseColor("#6FAE5A"), Color.parseColor("#3F7A3A"), Color.parseColor("#22472A")},
                new float[]{0f, 0.7f, 1f}, Shader.TileMode.CLAMP));
        c.drawCircle(cx, cy, S * 0.5f, p);
        p.setShader(null);
        // kleine Büsche am Rand als Schmuck
        for (int i = 0; i < 36; i++) {
            double a = Math.toRadians(i * 10 + 5);
            float r = S * (i % 2 == 0 ? 0.475f : 0.33f);
            if (i % 2 == 1 && i % 4 != 1) continue;
            p.setColor(Color.parseColor(i % 3 == 0 ? "#2E6B34" : "#3A7F3F"));
            c.drawCircle(cx + (float) Math.cos(a) * r, cy + (float) Math.sin(a) * r, S * 0.012f, p);
        }

        // Wege
        p.setColor(Color.parseColor("#C9A66B"));
        p.setStrokeWidth(S * 0.018f);
        p.setStrokeCap(Paint.Cap.ROUND);
        for (int i = 0; i < b.size(); i++) {
            for (int n : b.adj.get(i)) {
                if (n > i) c.drawLine(x(i), y(i), x(n), y(n), p);
            }
        }

        float fr = S * 0.017f;
        Set<Integer> targets = game.phase == Game.MOVE ? game.targets() : Collections.<Integer>emptySet();
        boolean treeMode = game.phase == Game.PEEK_ANY || game.phase == Game.GUESS;

        // Felder
        for (int i = 0; i < b.size(); i++) {
            int t = b.type.get(i);
            if (t == Board.NORMAL) {
                p.setStyle(Paint.Style.FILL);
                p.setColor(Color.parseColor("#E8D3A0"));
                c.drawCircle(x(i), y(i), fr, p);
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(S * 0.003f);
                p.setColor(Color.parseColor("#8A6A3A"));
                c.drawCircle(x(i), y(i), fr, p);
            } else if (t == Board.START) {
                p.setStyle(Paint.Style.FILL);
                p.setColor(Color.parseColor("#F7F0DC"));
                c.drawCircle(x(i), y(i), fr * 1.9f, p);
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(S * 0.004f);
                p.setColor(Color.parseColor("#8A6A3A"));
                c.drawCircle(x(i), y(i), fr * 1.9f, p);
                text.setColor(Color.parseColor("#5A3D1A"));
                text.setTextSize(S * 0.022f);
                text.setFakeBoldText(true);
                c.drawText("Start", x(i), y(i) + S * 0.06f, text);
            }
        }

        // Bäume
        for (int k = 0; k < b.trees(); k++) {
            int f = b.treeField[k];
            drawTree(c, x(f), y(f), S * 0.034f);
            boolean open = showAll || (game.phase == Game.REVEAL && game.revealTree == k);
            if (open) {
                p.setStyle(Paint.Style.FILL);
                p.setColor(Color.parseColor("#F3E5C0"));
                c.drawCircle(x(f), y(f) - S * 0.005f, S * 0.026f, p);
                text.setColor(Color.BLACK);
                text.setTextSize(S * 0.032f);
                c.drawText(Game.SYMBOL[game.treeSymbol[k]], x(f), y(f) + S * 0.006f, text);
            }
        }

        // Schloss
        drawCastle(c, cx, cy, S * 0.062f);

        // Ziel-Markierungen
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(S * 0.007f);
        p.setColor(Ui.GOLD);
        for (int f : targets) {
            float r = b.type.get(f) == Board.CASTLE ? S * 0.075f
                    : b.type.get(f) == Board.TREE ? S * 0.045f
                    : b.type.get(f) == Board.START ? fr * 2.3f : fr * 1.7f;
            c.drawCircle(x(f), y(f), r, p);
        }
        if (treeMode) {
            for (int k = 0; k < b.trees(); k++) {
                int f = b.treeField[k];
                c.drawCircle(x(f), y(f), S * 0.045f, p);
            }
        }

        // Figuren
        for (int pl = 0; pl < game.players(); pl++) {
            int f = game.pos[pl];
            int same = 0, idx = 0;
            for (int q = 0; q < game.players(); q++) {
                if (game.pos[q] == f) {
                    if (q < pl) idx++;
                    same++;
                }
            }
            float px = x(f), py = y(f);
            if (same > 1) {
                double a = Math.toRadians(-90 + idx * 360.0 / same);
                float rr = S * (b.type.get(f) == Board.CASTLE ? 0.035f : 0.022f);
                px += (float) Math.cos(a) * rr;
                py += (float) Math.sin(a) * rr;
            }
            drawPawn(c, px, py, S * 0.017f, Ui.PLAYER[pl], pl == game.current && game.phase != Game.OVER);
        }
    }

    private void drawTree(Canvas c, float x, float y, float r) {
        p.setStyle(Paint.Style.FILL);
        p.setColor(Color.parseColor("#6B4423"));
        c.drawRect(x - r * 0.18f, y + r * 0.1f, x + r * 0.18f, y + r * 0.95f, p);
        p.setColor(Color.parseColor("#1F5E2A"));
        c.drawCircle(x - r * 0.42f, y + r * 0.05f, r * 0.55f, p);
        c.drawCircle(x + r * 0.42f, y + r * 0.05f, r * 0.55f, p);
        c.drawCircle(x, y - r * 0.38f, r * 0.62f, p);
        p.setColor(Color.parseColor("#2F8040"));
        c.drawCircle(x - r * 0.15f, y - r * 0.45f, r * 0.3f, p);
        c.drawCircle(x + r * 0.3f, y - r * 0.05f, r * 0.22f, p);
    }

    private void drawCastle(Canvas c, float x, float y, float r) {
        p.setStyle(Paint.Style.FILL);
        // Hof
        p.setColor(Color.parseColor("#D9CBA3"));
        c.drawCircle(x, y, r * 1.15f, p);
        // Mauer
        int stone = Color.parseColor("#B8B2A7");
        int dark = Color.parseColor("#6E675C");
        p.setColor(stone);
        c.drawRect(x - r * 0.75f, y - r * 0.15f, x + r * 0.75f, y + r * 0.7f, p);
        // Türme
        c.drawRect(x - r * 0.95f, y - r * 0.5f, x - r * 0.55f, y + r * 0.7f, p);
        c.drawRect(x + r * 0.55f, y - r * 0.5f, x + r * 0.95f, y + r * 0.7f, p);
        c.drawRect(x - r * 0.22f, y - r * 0.8f, x + r * 0.22f, y + r * 0.7f, p);
        // Dächer
        p.setColor(Color.parseColor("#3D5BA9"));
        triangle(c, x - r * 1.02f, y - r * 0.5f, x - r * 0.48f, y - r * 0.5f, x - r * 0.75f, y - r * 1.0f);
        triangle(c, x + r * 0.48f, y - r * 0.5f, x + r * 1.02f, y - r * 0.5f, x + r * 0.75f, y - r * 1.0f);
        p.setColor(Color.parseColor("#C8483B"));
        triangle(c, x - r * 0.3f, y - r * 0.8f, x + r * 0.3f, y - r * 0.8f, x, y - r * 1.4f);
        // Tor und Fenster
        p.setColor(dark);
        RectF gate = new RectF(x - r * 0.2f, y + r * 0.25f, x + r * 0.2f, y + r * 0.85f);
        c.drawRoundRect(gate, r * 0.2f, r * 0.2f, p);
        c.drawRect(x - r * 0.82f, y - r * 0.25f, x - r * 0.68f, y - r * 0.05f, p);
        c.drawRect(x + r * 0.68f, y - r * 0.25f, x + r * 0.82f, y - r * 0.05f, p);
        c.drawRect(x - r * 0.07f, y - r * 0.55f, x + r * 0.07f, y - r * 0.3f, p);
        // Fähnchen
        p.setColor(Ui.GOLD);
        triangle(c, x, y - r * 1.4f, x, y - r * 1.65f, x + r * 0.3f, y - r * 1.52f);
    }

    private void triangle(Canvas c, float x1, float y1, float x2, float y2, float x3, float y3) {
        path.reset();
        path.moveTo(x1, y1);
        path.lineTo(x2, y2);
        path.lineTo(x3, y3);
        path.close();
        c.drawPath(path, p);
    }

    private void drawPawn(Canvas c, float x, float y, float r, int color, boolean active) {
        if (active) {
            p.setStyle(Paint.Style.FILL);
            p.setColor(Color.argb(150, 255, 255, 255));
            c.drawCircle(x, y - r * 0.3f, r * 1.9f, p);
        }
        p.setStyle(Paint.Style.FILL);
        p.setColor(color);
        RectF base = new RectF(x - r, y - r * 0.1f, x + r, y + r * 0.9f);
        c.drawOval(base, p);
        path.reset();
        path.moveTo(x - r * 0.65f, y + r * 0.3f);
        path.lineTo(x + r * 0.65f, y + r * 0.3f);
        path.lineTo(x + r * 0.25f, y - r * 1.1f);
        path.lineTo(x - r * 0.25f, y - r * 1.1f);
        path.close();
        c.drawPath(path, p);
        c.drawCircle(x, y - r * 1.35f, r * 0.55f, p);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(r * 0.15f);
        p.setColor(Color.parseColor("#202020"));
        c.drawOval(base, p);
        c.drawPath(path, p);
        c.drawCircle(x, y - r * 1.35f, r * 0.55f, p);
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        if (game == null || listener == null) return false;
        if (e.getAction() == MotionEvent.ACTION_DOWN) return true;
        if (e.getAction() != MotionEvent.ACTION_UP) return false;
        float tx = e.getX(), ty = e.getY();
        Board b = game.board;
        if (game.phase == Game.PEEK_ANY || game.phase == Game.GUESS) {
            int best = nearest(tx, ty, treeFields(), S * 0.06f);
            if (best >= 0) listener.onTree(b.treeIndex.get(best));
            return true;
        }
        if (game.phase == Game.MOVE) {
            Set<Integer> t = game.targets();
            int best = nearest(tx, ty, t, S * 0.06f);
            if (best >= 0) listener.onField(best);
        }
        return true;
    }

    private Iterable<Integer> treeFields() {
        java.util.ArrayList<Integer> l = new java.util.ArrayList<>();
        for (int f : game.board.treeField) l.add(f);
        return l;
    }

    private int nearest(float tx, float ty, Iterable<Integer> fields, float max) {
        int best = -1;
        float bd = max * max;
        for (int f : fields) {
            float dx = x(f) - tx, dy = y(f) - ty;
            float d = dx * dx + dy * dy;
            if (d < bd) {
                bd = d;
                best = f;
            }
        }
        return best;
    }

    /** Für Tests: Bildschirm-Mitte eines Feldes. */
    public float[] fieldCenter(int field) {
        return new float[]{x(field), y(field)};
    }
}
