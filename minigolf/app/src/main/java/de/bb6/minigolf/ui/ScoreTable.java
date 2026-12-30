package de.bb6.minigolf.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.text.TextPaint;
import android.text.TextUtils;
import android.view.MotionEvent;
import android.view.View;

import de.bb6.minigolf.game.Round;

/** Der ganze Zettel als Tabelle. Quer stehen die Spieler in Zeilen, hochkant in Spalten. */
public class ScoreTable extends View {
    public interface Listener {
        void onHole(int hole);
    }

    private Round r;
    private int current = -1;
    private Listener listener;
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final TextPaint tp = new TextPaint(Paint.ANTI_ALIAS_FLAG);

    public ScoreTable(Context c) {
        super(c);
    }

    public void show(Round r, int current, Listener l) {
        this.r = r;
        this.current = current;
        listener = l;
        requestLayout();
        invalidate();
    }

    private boolean wide() {
        return getResources().getDisplayMetrics().widthPixels > getResources().getDisplayMetrics().heightPixels;
    }

    private int rows() {
        return wide() ? r.players.size() + 1 : r.holes + 2;
    }

    @Override
    protected void onMeasure(int w, int h) {
        int width = MeasureSpec.getSize(w);
        int row = Ui.dp(getContext(), wide() ? 50 : 34);
        setMeasuredDimension(width, r == null ? 0 : rows() * row);
    }

    /** Breite der ersten Spalte (Name oder Bahnnummer). */
    private float first() {
        return wide() ? Math.min(getWidth() * 0.2f, Ui.dp(getContext(), 170)) : Ui.dp(getContext(), 48);
    }

    private float colWidth() {
        return (getWidth() - first()) / (wide() ? r.holes + 1.6f : r.players.size());
    }

    @Override
    protected void onDraw(Canvas c) {
        if (r == null) return;
        boolean wide = wide();
        int rows = rows();
        float rh = getHeight() / (float) rows, x0 = first(), cw = colWidth(), w = getWidth(), h = getHeight();
        p.setStyle(Paint.Style.FILL);
        p.setColor(Ui.PANEL);
        c.drawRect(0, 0, w, h, p);
        p.setColor(Ui.PANEL_LIGHT);
        c.drawRect(0, 0, w, rh, p);
        float sumX = x0 + r.holes * cw;
        if (wide) c.drawRect(sumX, 0, w, h, p);
        else c.drawRect(0, h - rh, w, h, p);
        if (current >= 0) { // aktuelle Bahn hervorheben
            p.setColor(Color.argb(70, 47, 138, 67));
            if (wide) c.drawRect(x0 + current * cw, 0, x0 + (current + 1) * cw, h, p);
            else c.drawRect(0, rh * (current + 1), w, rh * (current + 2), p);
        }
        p.setColor(Ui.MUTED);
        p.setStrokeWidth(1);
        for (int i = 0; i <= rows; i++) c.drawLine(0, Math.min(h - 1, i * rh), w, Math.min(h - 1, i * rh), p);
        for (int i = 0; i <= (wide ? r.holes : r.players.size() - 1); i++) c.drawLine(x0 + i * cw, 0, x0 + i * cw, h, p);

        float ts = Ui.dp(getContext(), 17);
        cell(c, wide ? "Bahn" : "Nr.", 0, 0, x0, rh, ts * 0.85f, Ui.MUTED, true);
        for (int k = 0; k < r.holes; k++) {
            if (wide) cell(c, "" + (k + 1), x0 + k * cw, 0, cw, rh, ts, Ui.TEXT, true);
            else cell(c, "" + (k + 1), 0, rh * (k + 1), x0, rh, ts, Ui.TEXT, true);
        }
        if (wide) cell(c, "Summe", sumX, 0, w - sumX, rh, ts * 0.85f, Ui.TEXT, true);
        else cell(c, "Σ", 0, h - rh, x0, rh, ts, Ui.TEXT, true);
        for (int i = 0; i < r.players.size(); i++) {
            Round.Player q = r.players.get(i);
            int color = Ui.PLAYER[i % Ui.PLAYER.length];
            float bar = Ui.dp(getContext(), 5);
            p.setColor(color);
            if (wide) {
                float y = rh * (i + 1);
                c.drawRect(0, y, bar, y + rh, p);
                cell(c, q.name, bar, y, x0 - bar, rh, ts, Ui.TEXT, true);
                for (int k = 0; k < r.holes; k++) score(c, q.s[k], x0 + k * cw, y, cw, rh, ts);
                cell(c, "" + q.total(), sumX, y, w - sumX, rh, ts * 1.2f, Ui.TEXT, true);
            } else {
                float x = x0 + i * cw;
                c.drawRect(x, 0, x + cw, bar, p);
                cell(c, q.name, x, bar, cw, rh - bar, ts * 0.8f, Ui.TEXT, true);
                for (int k = 0; k < r.holes; k++) score(c, q.s[k], x, rh * (k + 1), cw, rh, ts);
                cell(c, "" + q.total(), x, h - rh, cw, rh, ts * 1.2f, Ui.TEXT, true);
            }
        }
    }

    private void score(Canvas c, int v, float x, float y, float w, float h, float ts) {
        if (v == 0) {
            cell(c, "·", x, y, w, h, ts, Ui.MUTED, false);
            return;
        }
        if (v == 1 || v == r.max) {
            p.setColor(v == 1 ? Ui.ACE : Ui.RED);
            c.drawCircle(x + w / 2, y + h / 2, Math.min(w, h) * 0.42f, p);
        }
        cell(c, "" + v, x, y, w, h, ts, v == 1 ? Color.BLACK : v == r.max ? Color.WHITE : Ui.TEXT, v == 1);
    }

    private void cell(Canvas c, String s, float x, float y, float w, float h, float size, int color, boolean bold) {
        tp.setTextSize(size);
        tp.setColor(color);
        tp.setTextAlign(Paint.Align.CENTER);
        tp.setTypeface(bold ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
        String t = TextUtils.ellipsize(s, tp, w - Ui.dp(getContext(), 2), TextUtils.TruncateAt.END).toString();
        c.drawText(t, x + w / 2, y + h / 2 - (tp.ascent() + tp.descent()) / 2, tp);
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        if (r == null || listener == null) return false;
        if (e.getAction() == MotionEvent.ACTION_UP) {
            int hole = wide() ? (int) Math.floor((e.getX() - first()) / colWidth())
                    : (int) (e.getY() / (getHeight() / (float) rows())) - 1;
            if (hole >= 0 && hole < r.holes) listener.onHole(hole);
        }
        return true;
    }
}
