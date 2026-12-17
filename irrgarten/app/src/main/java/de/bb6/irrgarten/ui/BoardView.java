package de.bb6.irrgarten.ui;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.view.MotionEvent;
import android.view.View;

import de.bb6.irrgarten.game.Game;

/** Zeichnet den Irrgarten mit den 12 Einschub-Pfeilen am Rand. */
public class BoardView extends View {

    public interface Listener {
        void onCell(int cell);

        void onSlot(int slot);
    }

    private static final float M = 0.8f; // Randbreite in Plattengrößen

    private Game game;
    private Listener listener;
    private final TileArt art = new TileArt();
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF r = new RectF();
    private final Path tri = new Path();

    private boolean pushMode, moveMode;
    private int selectedSlot = -1;
    private int targetCell = -1;
    private boolean[] reach;

    private int seenPush = -1;
    private int animSlot = -1;
    private float anim = 1f;
    private ValueAnimator animator;

    // Maße (in onDraw berechnet)
    private float cell, ox, oy;

    public BoardView(Context c) {
        super(c);
    }

    public void setGame(Game g, Listener l) {
        game = g;
        listener = l;
        if (g != null) seenPush = g.pushCount;
        invalidate();
    }

    /** Neuer Spielstand (z. B. nach einem Schub); animiert das Schieben. */
    public void update(Game g) {
        game = g;
        if (g.pushCount != seenPush && seenPush >= 0 && g.lastSlot >= 0 && g.pushCount == seenPush + 1) {
            animSlot = g.lastSlot;
            if (animator != null) animator.cancel();
            animator = ValueAnimator.ofFloat(0f, 1f);
            animator.setDuration(450);
            animator.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
                @Override
                public void onAnimationUpdate(ValueAnimator a) {
                    anim = (Float) a.getAnimatedValue();
                    invalidate();
                }
            });
            anim = 0f;
            animator.start();
        }
        seenPush = g.pushCount;
        invalidate();
    }

    public void setModes(boolean push, boolean move, boolean[] reach, int selectedSlot, int targetCell) {
        this.pushMode = push;
        this.moveMode = move;
        this.reach = reach;
        this.selectedSlot = selectedSlot;
        this.targetCell = targetCell;
        invalidate();
    }

    private void measure() {
        float size = Math.min(getWidth(), getHeight());
        cell = size / (Game.N + 2 * M);
        ox = (getWidth() - size) / 2f + M * cell;
        oy = (getHeight() - size) / 2f + M * cell;
    }

    /** Mittelpunkt des Pfeils/Einschubs im Rand. */
    private float[] slotCenter(int slot) {
        int side = slot / 3, k = 1 + 2 * (slot % 3);
        float mid = (k + 0.5f) * cell, b = Game.N * cell, h = M * cell / 2;
        switch (side) {
            case 0: return new float[]{ox + mid, oy - h};
            case 1: return new float[]{ox + b + h, oy + mid};
            case 2: return new float[]{ox + mid, oy + b + h};
            default: return new float[]{ox - h, oy + mid};
        }
    }

    private static float[] dir(int slot) {
        switch (slot / 3) {
            case 0: return new float[]{0, 1};
            case 1: return new float[]{-1, 0};
            case 2: return new float[]{0, -1};
            default: return new float[]{1, 0};
        }
    }

    @Override
    protected void onDraw(Canvas c) {
        if (game == null) return;
        measure();
        float b = Game.N * cell;
        // Rahmen
        p.setStyle(Paint.Style.FILL);
        p.setColor(Color.parseColor("#4A3B26"));
        float f = cell * 0.12f;
        r.set(ox - f, oy - f, ox + b + f, oy + b + f);
        c.drawRoundRect(r, f * 2, f * 2, p);

        boolean[] inLine = new boolean[Game.CELLS];
        float offX = 0, offY = 0;
        if (anim < 1f && animSlot >= 0) {
            for (int x : Game.line(animSlot)) inLine[x] = true;
            float[] d = dir(animSlot);
            offX = -d[0] * (1 - anim) * cell;
            offY = -d[1] * (1 - anim) * cell;
        }

        for (int i = 0; i < Game.CELLS; i++) {
            if (inLine[i]) continue;
            drawCell(c, i, 0, 0);
        }
        if (offX != 0 || offY != 0) {
            c.save();
            c.clipRect(ox, oy, ox + b, oy + b);
            for (int i = 0; i < Game.CELLS; i++) if (inLine[i]) drawCell(c, i, offX, offY);
            c.restore();
        } else {
            for (int i = 0; i < Game.CELLS; i++) if (inLine[i]) drawCell(c, i, 0, 0);
        }

        // Ziel markieren
        if (targetCell >= 0) {
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(cell * 0.08f);
            p.setColor(Ui.GOLD);
            float x = ox + Game.col(targetCell) * cell, y = oy + Game.row(targetCell) * cell;
            r.set(x + cell * 0.05f, y + cell * 0.05f, x + cell * 0.95f, y + cell * 0.95f);
            c.drawRoundRect(r, cell * 0.15f, cell * 0.15f, p);
            p.setStyle(Paint.Style.FILL);
        }

        // Figuren
        int n = game.players();
        for (int pl = 0; pl < n; pl++) {
            int at = game.pos[pl];
            int same = 0, idx = 0;
            for (int q = 0; q < n; q++) {
                if (game.pos[q] == at) {
                    if (q < pl) idx++;
                    same++;
                }
            }
            float x = ox + (Game.col(at) + 0.5f) * cell, y = oy + (Game.row(at) + 0.5f) * cell;
            if (inLine[at]) {
                x += offX;
                y += offY;
            }
            if (same > 1) {
                double ang = Math.PI * 2 * idx / same - Math.PI / 4;
                x += (float) Math.cos(ang) * cell * 0.2f;
                y += (float) Math.sin(ang) * cell * 0.2f;
            }
            float rad = cell * (same > 1 ? 0.16f : 0.2f);
            p.setStyle(Paint.Style.FILL);
            p.setColor(Color.argb(110, 0, 0, 0));
            c.drawCircle(x + rad * 0.15f, y + rad * 0.25f, rad, p);
            p.setColor(Ui.PLAYER[pl]);
            c.drawCircle(x, y, rad, p);
            p.setStyle(Paint.Style.STROKE);
            boolean cur = pl == game.current && game.phase != Game.OVER;
            p.setStrokeWidth(cell * (cur ? 0.06f : 0.03f));
            p.setColor(cur ? Color.WHITE : Color.BLACK);
            c.drawCircle(x, y, rad, p);
            p.setStyle(Paint.Style.FILL);
            p.setColor(Color.argb(110, 255, 255, 255));
            c.drawCircle(x - rad * 0.3f, y - rad * 0.3f, rad * 0.3f, p);
        }

        // Pfeile
        int blocked = game.blockedSlot();
        for (int s = 0; s < 12; s++) {
            float[] m = slotCenter(s);
            if (s == selectedSlot && pushMode) {
                float ts = M * cell * 0.92f;
                art.draw(c, m[0] - ts / 2, m[1] - ts / 2, ts, game.spareOpen, game.spareTreasure, false, 0);
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(cell * 0.06f);
                p.setColor(Ui.GOLD);
                r.set(m[0] - ts / 2, m[1] - ts / 2, m[0] + ts / 2, m[1] + ts / 2);
                c.drawRoundRect(r, ts * 0.12f, ts * 0.12f, p);
                p.setStyle(Paint.Style.FILL);
                continue;
            }
            boolean isBlocked = s == blocked;
            int col;
            if (isBlocked) col = Color.parseColor("#6B6B6B");
            else if (pushMode) col = Ui.GOLD;
            else col = Color.argb(90, 242, 193, 78);
            drawArrow(c, s, m, col);
            if (isBlocked) {
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(cell * 0.06f);
                p.setColor(Color.parseColor("#D04A3A"));
                float k = cell * 0.22f;
                c.drawLine(m[0] - k, m[1] - k, m[0] + k, m[1] + k, p);
                c.drawLine(m[0] - k, m[1] + k, m[0] + k, m[1] - k, p);
                p.setStyle(Paint.Style.FILL);
            }
        }
    }

    private void drawCell(Canvas c, int i, float dx, float dy) {
        float x = ox + Game.col(i) * cell + dx, y = oy + Game.row(i) * cell + dy;
        int home = 0;
        for (int pl = 0; pl < game.players(); pl++) if (Game.HOME[pl] == i) home = Ui.PLAYER[pl];
        art.draw(c, x, y, cell, game.open[i], game.treasure[i], Game.isFixed(i), home);
        if (moveMode && reach != null && reach[i] && dx == 0 && dy == 0) {
            p.setStyle(Paint.Style.FILL);
            p.setColor(Color.argb(70, 255, 215, 80));
            c.drawRect(x, y, x + cell, y + cell, p);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(cell * 0.035f);
            p.setColor(Color.argb(200, 255, 215, 80));
            c.drawRect(x + cell * 0.03f, y + cell * 0.03f, x + cell * 0.97f, y + cell * 0.97f, p);
            p.setStyle(Paint.Style.FILL);
        }
    }

    private void drawArrow(Canvas c, int s, float[] m, int color) {
        float[] d = dir(s);
        float len = M * cell * 0.38f, wid = cell * 0.3f;
        float tipX = m[0] + d[0] * len, tipY = m[1] + d[1] * len;
        float baseX = m[0] - d[0] * len, baseY = m[1] - d[1] * len;
        float px = -d[1] * wid, py = d[0] * wid;
        tri.reset();
        tri.moveTo(tipX, tipY);
        tri.lineTo(baseX + px, baseY + py);
        tri.lineTo(baseX - px, baseY - py);
        tri.close();
        p.setStyle(Paint.Style.FILL);
        p.setColor(color);
        c.drawPath(tri, p);
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        if (game == null || listener == null) return false;
        if (e.getAction() == MotionEvent.ACTION_DOWN) return true;
        if (e.getAction() != MotionEvent.ACTION_UP) return true;
        measure();
        float x = e.getX(), y = e.getY();
        float b = Game.N * cell;
        if (x >= ox && x < ox + b && y >= oy && y < oy + b) {
            int col = (int) ((x - ox) / cell), row = (int) ((y - oy) / cell);
            if (moveMode) listener.onCell(row * Game.N + col);
            return true;
        }
        if (!pushMode) return true;
        int best = -1;
        float bd = cell * 0.8f;
        for (int s = 0; s < 12; s++) {
            float[] m = slotCenter(s);
            float d = (float) Math.hypot(m[0] - x, m[1] - y);
            if (d < bd) {
                bd = d;
                best = s;
            }
        }
        if (best >= 0) listener.onSlot(best);
        return true;
    }
}
