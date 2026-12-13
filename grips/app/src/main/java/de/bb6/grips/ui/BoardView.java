package de.bb6.grips.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.view.MotionEvent;
import android.view.View;

import java.util.HashSet;
import java.util.Set;

import de.bb6.grips.game.Board;
import de.bb6.grips.game.Game;

/** Zeichnet das Sechseck-Spielbrett mit Feldern und Figuren. */
public class BoardView extends View {

    public interface Listener {
        void onField(int field);
    }

    private Game game;
    private Listener listener;
    private Set<Integer> targets = new HashSet<>();
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint tp = new Paint(Paint.ANTI_ALIAS_FLAG);
    private float cx, cy, scale, r;

    public BoardView(Context c) {
        super(c);
        tp.setTextAlign(Paint.Align.CENTER);
    }

    public void setGame(Game g, Listener l) {
        game = g;
        listener = l;
        invalidate();
    }

    public void setTargets(Set<Integer> t) {
        targets = t;
        invalidate();
    }

    private float fx(int f) {
        return cx + Board.x[f] * scale;
    }

    private float fy(int f) {
        return cy + Board.y[f] * scale;
    }

    private float radius(int f) {
        int t = Board.type[f];
        return t == Board.STONE ? r * 1.75f : t == Board.CENTER ? r * 2.1f : r;
    }

    @Override
    protected void onDraw(Canvas c) {
        int w = getWidth(), h = getHeight();
        if (w == 0 || h == 0 || game == null) return;
        cx = w / 2f;
        cy = h / 2f;
        float s = Math.min(h / 2f, w / 2f / 0.87f);
        r = s * 0.058f;
        scale = s - r * 2.0f;

        // Hintergrund-Sechseck
        Path hex = new Path();
        for (int k = 0; k < 6; k++) {
            float x = cx + Board.x[6 * k] * (scale + r * 1.9f);
            float y = cy + Board.y[6 * k] * (scale + r * 1.9f);
            if (k == 0) hex.moveTo(x, y);
            else hex.lineTo(x, y);
        }
        hex.close();
        p.setStyle(Paint.Style.FILL);
        p.setColor(Color.parseColor("#22355E"));
        c.drawPath(hex, p);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(r * 0.15f);
        p.setColor(Color.parseColor("#3B5288"));
        c.drawPath(hex, p);

        // Wege
        p.setColor(Color.parseColor("#0E1830"));
        p.setStrokeWidth(r * 0.55f);
        for (int a = 0; a < Board.SIZE; a++) {
            for (int b : Board.adj[a]) {
                if (b > a) c.drawLine(fx(a), fy(a), fx(b), fy(b), p);
            }
        }

        // Felder
        for (int f = 0; f < Board.SIZE; f++) drawField(c, f);

        // Ziele
        p.setStyle(Paint.Style.STROKE);
        p.setColor(Ui.GOLD);
        p.setStrokeWidth(r * 0.3f);
        for (int f : targets) c.drawCircle(fx(f), fy(f), radius(f) + r * 0.35f, p);

        // Figuren
        for (int f = 0; f < Board.SIZE; f++) {
            int n = 0;
            for (int pl = 0; pl < game.players(); pl++) if (game.pos[pl] == f) n++;
            if (n == 0) continue;
            int k = 0;
            for (int pl = 0; pl < game.players(); pl++) {
                if (game.pos[pl] != f) continue;
                float ox = 0, oy = 0;
                if (n > 1) {
                    double a = 2 * Math.PI * k / n - Math.PI / 2;
                    float d = Board.type[f] == Board.CENTER ? r * 1.15f : r * 0.75f;
                    ox = (float) Math.cos(a) * d;
                    oy = (float) Math.sin(a) * d;
                }
                drawPawn(c, fx(f) + ox, fy(f) + oy, pl, pl == game.current && game.phase != Game.OVER);
                k++;
            }
        }
    }

    private void drawField(Canvas c, int f) {
        float x = fx(f), y = fy(f), rad = radius(f);
        int t = Board.type[f];
        p.setStyle(Paint.Style.FILL);
        if (t == Board.CENTER) {
            p.setColor(Ui.GOLD);
            c.drawCircle(x, y, rad, p);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(r * 0.2f);
            p.setColor(Color.WHITE);
            c.drawCircle(x, y, rad * 0.86f, p);
            emoji(c, "🎓", x, y, rad * 1.1f);
            return;
        }
        if (t == Board.AGAIN) {
            p.setColor(Color.WHITE);
            c.drawCircle(x, y, rad, p);
            emoji(c, "🎲", x, y, rad * 1.15f);
            return;
        }
        int col = Ui.CAT[Board.cat[f]];
        p.setColor(col);
        c.drawCircle(x, y, rad, p);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(r * 0.14f);
        p.setColor(Color.argb(120, 255, 255, 255));
        c.drawCircle(x, y, rad * 0.93f, p);
        if (t == Board.STONE) {
            // Wissensfeld: weißer Ring, Symbol, Stein-Markierungen der Spieler
            p.setColor(Color.WHITE);
            p.setStrokeWidth(r * 0.22f);
            c.drawCircle(x, y, rad * 0.78f, p);
            emoji(c, Game.CAT_ICON[Board.cat[f]], x, y, rad * 0.95f);
        }
    }

    private void emoji(Canvas c, String s, float x, float y, float size) {
        tp.setTextSize(size);
        tp.setColor(Color.BLACK);
        Paint.FontMetrics fm = tp.getFontMetrics();
        c.drawText(s, x, y - (fm.ascent + fm.descent) / 2, tp);
    }

    private void drawPawn(Canvas c, float x, float y, int pl, boolean active) {
        float pr = r * 0.62f;
        p.setStyle(Paint.Style.FILL);
        p.setColor(Color.argb(110, 0, 0, 0));
        c.drawCircle(x + pr * 0.15f, y + pr * 0.2f, pr * 1.05f, p);
        p.setColor(Ui.PLAYER[pl]);
        c.drawCircle(x, y, pr, p);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(r * 0.16f);
        p.setColor(Color.BLACK);
        c.drawCircle(x, y, pr, p);
        if (active) {
            p.setColor(Color.WHITE);
            p.setStrokeWidth(r * 0.14f);
            c.drawCircle(x, y, pr * 1.35f, p);
        }
        // kleiner Glanzpunkt
        p.setStyle(Paint.Style.FILL);
        p.setColor(Color.argb(140, 255, 255, 255));
        c.drawCircle(x - pr * 0.3f, y - pr * 0.3f, pr * 0.25f, p);
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        if (e.getAction() == MotionEvent.ACTION_DOWN) return true;
        if (e.getAction() != MotionEvent.ACTION_UP || listener == null || game == null) return true;
        int best = -1;
        float bd = Float.MAX_VALUE;
        for (int f = 0; f < Board.SIZE; f++) {
            float dx = e.getX() - fx(f), dy = e.getY() - fy(f);
            float d = dx * dx + dy * dy;
            float lim = radius(f) + r * 0.8f;
            if (d < lim * lim && d < bd) {
                bd = d;
                best = f;
            }
        }
        // Bei mehreren Kandidaten bevorzugt ein leuchtendes Feld
        if (best >= 0 && !targets.contains(best)) {
            for (int f : targets) {
                float dx = e.getX() - fx(f), dy = e.getY() - fy(f);
                float lim = radius(f) + r * 1.2f;
                if (dx * dx + dy * dy < lim * lim) best = f;
            }
        }
        if (best >= 0) listener.onField(best);
        return true;
    }

    /** Bildschirmmitte eines Feldes (für Tests). */
    public float[] fieldCenter(int f) {
        return new float[]{fx(f), fy(f)};
    }
}
