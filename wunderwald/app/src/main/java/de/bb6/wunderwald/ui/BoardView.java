package de.bb6.wunderwald.ui;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.view.MotionEvent;
import android.view.View;

import java.util.Collections;
import java.util.Set;

import de.bb6.wunderwald.R;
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
    private float mw, mh, ox, oy;
    private Bitmap map;
    private final RectF dst = new RectF();
    private final Paint bmp = new Paint(Paint.FILTER_BITMAP_FLAG);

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
        return ox + game.board.pos.get(field)[0] * mw;
    }

    private float y(int field) {
        return oy + game.board.pos.get(field)[1] * mh;
    }

    /** Größenmaß: Höhe der gezeichneten Karte geteilt durch 1024 (Bildpunkte der Vorlage). */
    public float unit() {
        return mh / 1024f;
    }

    private Bitmap map() {
        if (map == null) {
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inPreferredConfig = Bitmap.Config.RGB_565;
            map = BitmapFactory.decodeResource(getResources(), R.drawable.wald_karte, o);
        }
        return map;
    }

    @Override
    protected void onDraw(Canvas c) {
        if (game == null) return;
        Board b = game.board;
        float w = getWidth(), h = getHeight();
        if (w / h > Board.ASPECT) {
            mh = h;
            mw = h * Board.ASPECT;
        } else {
            mw = w;
            mh = w / Board.ASPECT;
        }
        ox = (w - mw) / 2f;
        oy = (h - mh) / 2f;
        float u = unit();

        dst.set(ox, oy, ox + mw, oy + mh);
        c.drawBitmap(map(), null, dst, bmp);

        Set<Integer> targets = game.phase == Game.MOVE ? game.targets() : Collections.<Integer>emptySet();
        boolean treeMode = game.phase == Game.PEEK_ANY || game.phase == Game.GUESS || game.phase == Game.JUMP;
        float fr = 11 * u;

        // Felder
        for (int i = 0; i < b.size(); i++) {
            int t = b.type.get(i);
            if (t == Board.NORMAL) {
                p.setStyle(Paint.Style.FILL);
                p.setColor(Color.argb(215, 250, 238, 205));
                c.drawCircle(x(i), y(i), fr, p);
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(2.5f * u);
                p.setColor(Color.argb(230, 110, 75, 35));
                c.drawCircle(x(i), y(i), fr, p);
            } else if (t == Board.TREE) {
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(3 * u);
                p.setColor(Color.argb(200, 255, 255, 255));
                c.drawCircle(x(i), y(i), 40 * u, p);
            } else if (t == Board.START) {
                label(c, "Start", x(i), y(i), u, Color.parseColor("#2E7D32"));
            } else if (t == Board.CASTLE) {
                p.setStyle(Paint.Style.FILL);
                p.setColor(Ui.GOLD);
                c.drawCircle(x(i), y(i), 20 * u, p);
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(3 * u);
                p.setColor(Color.parseColor("#7A4A00"));
                c.drawCircle(x(i), y(i), 20 * u, p);
                text.setColor(Color.parseColor("#7A4A00"));
                text.setTextSize(24 * u);
                text.setFakeBoldText(true);
                c.drawText("\u2605", x(i), y(i) + 8 * u, text);
            }
        }

        // aufgedeckte Schätze
        for (int k = 0; k < b.trees(); k++) {
            boolean open = showAll || (game.phase == Game.REVEAL && game.revealTree == k);
            if (!open || game.treeSymbol[k] < 0) continue;
            int f = b.treeField[k];
            p.setStyle(Paint.Style.FILL);
            p.setColor(Color.parseColor("#F3E5C0"));
            c.drawCircle(x(f), y(f) - 6 * u, 30 * u, p);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(3 * u);
            p.setColor(Color.parseColor("#8A6A3A"));
            c.drawCircle(x(f), y(f) - 6 * u, 30 * u, p);
            text.setColor(Color.BLACK);
            text.setTextSize(36 * u);
            c.drawText(Game.SYMBOL[game.treeSymbol[k]], x(f), y(f) + 7 * u, text);
        }

        // Ziel-Markierungen
        for (int f : targets) {
            int t = b.type.get(f);
            float r = t == Board.TREE ? 44 * u : t == Board.CASTLE ? 30 * u : t == Board.START ? 32 * u : 21 * u;
            p.setStyle(Paint.Style.FILL);
            p.setColor(Color.argb(t == Board.TREE ? 70 : 150, 255, 200, 40));
            c.drawCircle(x(f), y(f), r, p);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(9 * u);
            p.setColor(Color.argb(140, 0, 0, 0));
            c.drawCircle(x(f), y(f), r + 2 * u, p);
            p.setStrokeWidth(6 * u);
            p.setColor(Ui.GOLD);
            c.drawCircle(x(f), y(f), r, p);
        }
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(6 * u);
        p.setColor(Ui.GOLD);
        if (treeMode) {
            for (int k = 0; k < b.trees(); k++) {
                int f = b.treeField[k];
                c.drawCircle(x(f), y(f), 44 * u, p);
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
                px += (float) Math.cos(a) * 20 * u;
                py += (float) Math.sin(a) * 20 * u;
            }
            drawPawn(c, px, py, 17 * u, Ui.PLAYER[pl], pl == game.current && game.phase != Game.OVER);
        }
    }

    private void label(Canvas c, String s, float x, float y, float u, int color) {
        text.setTextSize(22 * u);
        text.setFakeBoldText(true);
        float tw = text.measureText(s);
        RectF r = new RectF(x - tw / 2 - 10 * u, y - 18 * u, x + tw / 2 + 10 * u, y + 14 * u);
        p.setStyle(Paint.Style.FILL);
        p.setColor(color);
        c.drawRoundRect(r, 10 * u, 10 * u, p);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(2.5f * u);
        p.setColor(Color.WHITE);
        c.drawRoundRect(r, 10 * u, 10 * u, p);
        text.setColor(Color.WHITE);
        c.drawText(s, x, y + 6 * u, text);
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
        if (game.phase == Game.PEEK_ANY || game.phase == Game.GUESS || game.phase == Game.JUMP) {
            int best = nearest(tx, ty, treeFields(), 45 * unit());
            if (best >= 0) listener.onTree(b.treeIndex.get(best));
            return true;
        }
        if (game.phase == Game.MOVE) {
            Set<Integer> t = game.targets();
            int best = nearest(tx, ty, t, 45 * unit());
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
