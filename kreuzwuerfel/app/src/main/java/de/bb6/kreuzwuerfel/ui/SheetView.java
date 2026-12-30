package de.bb6.kreuzwuerfel.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.view.MotionEvent;
import android.view.View;

import java.util.ArrayList;
import java.util.List;

import de.bb6.kreuzwuerfel.game.Board;
import de.bb6.kreuzwuerfel.game.Sheet;

/** Zeichnet ein Spielblatt und meldet Tipper auf Felder. */
public class SheetView extends View {

    public interface OnCell {
        /** move wie in Sheet; bei Spalte 11 wurde das Schloss angetippt. */
        void onCell(int move);
    }

    private static final float COLS = 13.6f; // 11 Felder + Schloss + Punkte
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rc = new RectF();
    private Sheet sheet;
    private boolean[] closed = new boolean[4];
    private List<Integer> legal = new ArrayList<>();
    private int pending = -1, last = -1;
    private boolean hideScore;
    private OnCell listener;
    private float cw, rh, pad;

    public SheetView(Context c) {
        super(c);
    }

    public void setListener(OnCell l) {
        listener = l;
    }

    public void show(Sheet s, boolean[] closed, List<Integer> legal, int pending, int last, boolean hideScore) {
        this.sheet = s;
        this.closed = closed;
        this.legal = legal;
        this.pending = pending;
        this.last = last;
        this.hideScore = hideScore;
        invalidate();
    }

    private void measureGrid() {
        pad = getWidth() * 0.006f;
        cw = (getWidth() - 2 * pad) / COLS;
        rh = (getHeight() - 2 * pad) / 4.9f;
    }

    private void cell(int r, int c, RectF out) {
        boolean twins = sheet.board.variant == Board.DOUBLE_A;
        float g = cw * 0.06f, x = pad + cw * 0.15f + c * cw, y = pad + r * rh;
        out.set(x + g, y + rh * 0.12f, x + cw - g, y + rh * (twins ? 0.60f : 0.86f));
    }

    private void twin(int r, int c, RectF out) {
        cell(r, c, out);
        float y = pad + r * rh;
        out.set(out.left + cw * 0.12f, y + rh * 0.63f, out.right - cw * 0.12f, y + rh * 0.89f);
    }

    /** Mitte eines Feldes in Pixeln (für die automatischen Tests). */
    public int[] center(int move) {
        measureGrid();
        RectF f = new RectF();
        if (Sheet.second(move)) twin(Sheet.row(move), Sheet.col(move), f);
        else cell(Sheet.row(move), Sheet.col(move), f);
        return new int[]{(int) f.centerX(), (int) f.centerY()};
    }

    private static int mix(int a, int b, float t) {
        return Color.rgb((int) (Color.red(a) * (1 - t) + Color.red(b) * t),
                (int) (Color.green(a) * (1 - t) + Color.green(b) * t),
                (int) (Color.blue(a) * (1 - t) + Color.blue(b) * t));
    }

    private void text(Canvas cv, String s, float x, float y, float size, int color, boolean bold) {
        p.setStyle(Paint.Style.FILL);
        p.setColor(color);
        p.setTextSize(size);
        p.setTextAlign(Paint.Align.CENTER);
        p.setTypeface(bold ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
        cv.drawText(s, x, y - (p.ascent() + p.descent()) / 2, p);
    }

    private void crossMark(Canvas cv, RectF f, int color, float width) {
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setStrokeWidth(width);
        p.setColor(color);
        p.setAlpha(215); // die Zahl soll darunter lesbar bleiben
        float d = Math.min(f.width(), f.height()) * 0.36f;
        cv.drawLine(f.centerX() - d, f.centerY() - d, f.centerX() + d, f.centerY() + d, p);
        cv.drawLine(f.centerX() - d, f.centerY() + d, f.centerX() + d, f.centerY() - d, p);
        p.setAlpha(255);
    }

    @Override
    protected void onDraw(Canvas cv) {
        if (sheet == null) return;
        measureGrid();
        Board b = sheet.board;
        int ink = Color.parseColor("#1B1B1B");
        for (int r = 0; r < 4; r++) {
            // Farbband der Reihe
            float top = pad + r * rh + rh * 0.04f, bottom = pad + (r + 1) * rh - rh * 0.05f;
            for (int c = 0; c <= Board.COLS; c++) {
                int col = Ui.ROW[b.color[r][Math.min(c, Board.COLS - 1)]];
                p.setStyle(Paint.Style.FILL);
                p.setColor(Ui.dark ? mix(col, Color.BLACK, 0.35f) : col);
                float x = pad + cw * 0.15f + c * cw;
                rc.set(c == 0 ? pad : x - 0.5f, top, c == Board.COLS ? x + cw * 1.05f : x + cw + 0.5f, bottom);
                cv.drawRect(rc, p);
            }
        }
        if (b.variant == Board.CHAIN) {
            p.setStyle(Paint.Style.STROKE);
            for (int r = 0; r < 3; r++) {
                for (int c = 0; c < Board.COLS; c++) {
                    if (b.link[r][c] != (r + 1) * 100 + c) continue;
                    cell(r, c, rc);
                    p.setColor(ink);
                    p.setStrokeWidth(cw * 0.14f);
                    cv.drawLine(rc.centerX(), rc.centerY(), rc.centerX(), rc.centerY() + rh, p);
                }
            }
        }
        for (int r = 0; r < 4; r++) {
            int right = sheet.right(r);
            boolean shut = closed[r] || sheet.lock[r];
            for (int c = 0; c < Board.COLS; c++) {
                int col = Ui.ROW[b.color[r][c]];
                int v = r * 100 + c;
                boolean ok = legal.contains(v);
                boolean dead = !sheet.x[r][c] && (shut || c < right);
                cell(r, c, rc);
                float rad = b.link[r][c] >= 0 ? rc.width() : cw * 0.12f;
                p.setStyle(Paint.Style.FILL);
                p.setColor(ok ? Color.WHITE : dead ? mix(col, Color.BLACK, 0.18f) : mix(col, Color.WHITE, Ui.dark ? 0.66f : 0.8f));
                cv.drawRoundRect(rc, rad, rad, p);
                if (b.step[r][c] || b.link[r][c] >= 0) {
                    p.setStyle(Paint.Style.STROKE);
                    p.setStrokeWidth(cw * 0.075f);
                    p.setColor(ink);
                    cv.drawRoundRect(rc, rad, rad, p);
                }
                float size = Math.min(cw * 0.5f, rc.height() * 0.62f);
                int numCol = dead ? mix(col, Color.BLACK, 0.5f) : mix(col, Color.BLACK, 0.45f);
                if (b.twice[r][c]) {
                    text(cv, String.valueOf(b.num[r][c]), rc.centerX(), rc.top + rc.height() * 0.32f, size * 0.85f, numCol, true);
                    text(cv, String.valueOf(b.num[r][c]), rc.centerX(), rc.top + rc.height() * 0.72f, size * 0.85f, numCol, true);
                } else {
                    text(cv, String.valueOf(b.num[r][c]), rc.centerX(), rc.centerY(), size, numCol, true);
                }
                if (ok) ring(cv, rad, pending == v);
                if (sheet.x[r][c]) {
                    if (b.twice[r][c]) {
                        float h = rc.height() / 2, l = rc.left, t = rc.top, ri = rc.right;
                        rc.set(l, t, ri, t + h);
                        crossMark(cv, rc, ink, cw * 0.09f);
                        rc.set(l, t + h, ri, t + 2 * h);
                        crossMark(cv, rc, ink, cw * 0.09f);
                    } else crossMark(cv, rc, last == v ? Color.parseColor("#7A0FA0") : ink, cw * 0.1f);
                } else if (pending == v) crossMark(cv, rc, Color.parseColor("#7A0FA0"), cw * 0.1f);

                if (b.hasTwin(c)) {
                    twin(r, c, rc);
                    int tv = v + Sheet.SECOND;
                    boolean tok = legal.contains(tv);
                    boolean tdead = !sheet.x2[r][c] && (shut || c < right);
                    p.setStyle(Paint.Style.FILL);
                    p.setColor(tok ? Color.WHITE : tdead ? mix(col, Color.BLACK, 0.18f) : mix(col, Color.WHITE, 0.6f));
                    cv.drawRoundRect(rc, cw * 0.08f, cw * 0.08f, p);
                    if (tok) ring(cv, cw * 0.08f, pending == tv);
                    if (sheet.x2[r][c]) crossMark(cv, rc, last == tv ? Color.parseColor("#7A0FA0") : ink, cw * 0.07f);
                    else if (pending == tv) crossMark(cv, rc, Color.parseColor("#7A0FA0"), cw * 0.07f);
                }
            }
            // Schloss
            float lx = pad + cw * 0.15f + 11.5f * cw, ly = pad + (r + 0.5f) * rh;
            p.setStyle(Paint.Style.FILL);
            p.setColor(shut ? ink : mix(Ui.ROW[b.lockColor(r)], Color.WHITE, 0.8f));
            cv.drawCircle(lx, ly, cw * 0.4f, p);
            drawLock(cv, lx, ly, shut ? Color.WHITE : mix(Ui.ROW[b.lockColor(r)], Color.BLACK, 0.45f), shut);
            if (sheet.lock[r]) {
                rc.set(lx - cw * 0.4f, ly - cw * 0.4f, lx + cw * 0.4f, ly + cw * 0.4f);
                crossMark(cv, rc, Color.parseColor("#FFC93C"), cw * 0.08f);
            }
            // Punkte
            int n = Math.min(Board.MAX_COUNT, sheet.crosses(r));
            float px = pad + cw * 12.9f;
            text(cv, hideScore ? "?" : String.valueOf(Sheet.points(n)), px, ly - rh * 0.1f, cw * 0.5f, Ui.TEXT, true);
            text(cv, n + " ×", px, ly + rh * 0.24f, cw * 0.26f, Ui.MUTED, false);
        }
        bottom(cv, b);
    }

    private void ring(Canvas cv, float rad, boolean strong) {
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(cw * (strong ? 0.13f : 0.09f));
        p.setColor(Color.parseColor("#7A0FA0"));
        cv.drawRoundRect(rc, rad, rad, p);
    }

    private void drawLock(Canvas cv, float x, float y, int color, boolean shut) {
        float s = cw * 0.17f;
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(s * 0.4f);
        p.setColor(color);
        RectF a = new RectF(x - s * 0.7f, y - s * 1.4f, x + s * 0.7f, y + s * 0.4f);
        cv.drawArc(a, 180, shut ? 180 : 130, false, p);
        p.setStyle(Paint.Style.FILL);
        cv.drawRect(x - s, y - s * 0.4f, x + s, y + s * 1.1f, p);
    }

    /** Punktetabelle, Fehlwürfe, Treppe und Gesamtpunkte. */
    private void bottom(Canvas cv, Board b) {
        float y0 = pad + 4 * rh, h = getHeight() - pad - y0;
        int max = b.variant == Board.DOUBLE_A || b.variant == Board.DOUBLE_B ? 16 : 12;
        float x = pad + cw * 0.75f, w = cw * 6.2f / max;
        text(cv, "Kreuze", pad + cw * 0.36f, y0 + h * 0.3f, Math.min(h * 0.2f, cw * 0.2f), Ui.MUTED, false);
        text(cv, "Punkte", pad + cw * 0.36f, y0 + h * 0.72f, Math.min(h * 0.2f, cw * 0.2f), Ui.MUTED, false);
        for (int i = 1; i <= max; i++) {
            float cx = x + (i - 0.5f) * w;
            text(cv, String.valueOf(i), cx, y0 + h * 0.3f, Math.min(h * 0.26f, w * 0.6f), Ui.MUTED, false);
            text(cv, String.valueOf(Sheet.points(i)), cx, y0 + h * 0.72f, Math.min(h * 0.32f, w * 0.5f), Ui.TEXT, true);
        }
        float mx = pad + cw * 7.2f;
        text(cv, "Fehlwurf −5", mx + cw * 0.95f, y0 + h * 0.2f, h * 0.2f, Ui.MUTED, false);
        for (int i = 0; i < Sheet.MAX_MISS; i++) {
            float s = Math.min(cw * 0.42f, h * 0.5f);
            rc.set(mx + i * cw * 0.5f, y0 + h * 0.4f, mx + i * cw * 0.5f + s, y0 + h * 0.4f + s);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(cw * 0.03f);
            p.setColor(Ui.MUTED);
            cv.drawRoundRect(rc, cw * 0.06f, cw * 0.06f, p);
            if (i < sheet.miss) crossMark(cv, rc, Ui.RED, cw * 0.07f);
        }
        if (b.variant == Board.STEPS) {
            int st = sheet.stepCrosses();
            text(cv, "Treppe (" + st + " ×)", pad + cw * 10.35f, y0 + h * 0.2f, h * 0.2f, Ui.MUTED, false);
            text(cv, hideScore ? "?" : "+" + Sheet.points(st), pad + cw * 10.35f, y0 + h * 0.65f, h * 0.44f, Ui.TEXT, true);
        }
        text(cv, "Gesamt", pad + cw * 12.6f, y0 + h * 0.2f, h * 0.2f, Ui.MUTED, false);
        text(cv, hideScore ? "?" : String.valueOf(sheet.score()), pad + cw * 12.6f, y0 + h * 0.65f, h * 0.56f, Ui.GOLD, true);
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        if (listener == null || sheet == null) return false;
        if (e.getAction() == MotionEvent.ACTION_UP) {
            measureGrid();
            int r = (int) Math.floor((e.getY() - pad) / rh);
            int c = (int) Math.floor((e.getX() - pad - cw * 0.15f) / cw);
            if (r >= 0 && r < 4 && c >= 0 && c <= Board.COLS) {
                int v = r * 100 + c;
                if (c < Board.COLS && sheet.board.hasTwin(c)) {
                    // Das kleine Feld ist schmal: Ist das große schon angekreuzt, ist immer das kleine gemeint
                    if (sheet.x[r][c]) v += Sheet.SECOND;
                }
                playSoundEffect(android.view.SoundEffectConstants.CLICK);
                listener.onCell(v);
            }
        }
        return true;
    }
}
