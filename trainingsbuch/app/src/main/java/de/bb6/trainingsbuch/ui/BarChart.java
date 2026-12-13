package de.bb6.trainingsbuch.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.MotionEvent;
import android.view.View;

import java.util.Locale;

/** Säulendiagramm für die Übersicht. Antippen einer Säule wählt sie aus. */
public class BarChart extends View {
    public interface OnSelect {
        void onSelect(int index);
    }

    private double[] values = new double[0];
    private String[] labels = new String[0];
    private int decimals;
    private int color = Ui.ACCENT;
    private int selected = -1;
    private OnSelect listener;
    private final Paint bar = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint grid = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);

    public BarChart(Context c) {
        super(c);
        grid.setColor(Ui.PANEL_LIGHT);
        grid.setStrokeWidth(Ui.dp(c, 1));
        text.setTextSize(Ui.dp(c, 12));
    }

    public void setData(double[] values, String[] labels, int decimals, int color, int selected, OnSelect l) {
        this.values = values;
        this.labels = labels;
        this.decimals = decimals;
        this.color = color;
        this.selected = selected;
        this.listener = l;
        invalidate();
    }

    public void select(int i) {
        selected = i;
        invalidate();
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        if (values.length == 0) return false;
        if (e.getActionMasked() == MotionEvent.ACTION_DOWN || e.getActionMasked() == MotionEvent.ACTION_MOVE) {
            float left = Ui.dp(getContext(), 8), right = getWidth() - Ui.dp(getContext(), 8);
            int i = (int) ((e.getX() - left) / ((right - left) / values.length));
            i = Math.max(0, Math.min(values.length - 1, i));
            if (i != selected) {
                selected = i;
                invalidate();
                if (listener != null) listener.onSelect(i);
            }
            getParent().requestDisallowInterceptTouchEvent(true);
            return true;
        }
        if (e.getActionMasked() == MotionEvent.ACTION_UP || e.getActionMasked() == MotionEvent.ACTION_CANCEL) {
            getParent().requestDisallowInterceptTouchEvent(false);
            return true;
        }
        return super.onTouchEvent(e);
    }

    @Override
    protected void onDraw(Canvas c) {
        Context ctx = getContext();
        int w = getWidth(), h = getHeight();
        float left = Ui.dp(ctx, 8), right = w - Ui.dp(ctx, 8);
        float top = Ui.dp(ctx, 26), bottom = h - Ui.dp(ctx, 24);
        c.drawLine(left, bottom, right, bottom, grid);
        int n = values.length;
        if (n == 0) return;
        double max = 0;
        for (double v : values) max = Math.max(max, v);
        if (max <= 0) max = 1;
        float slot = (right - left) / n;
        float gap = Math.max(Ui.dp(ctx, 2), slot * 0.18f);
        int labelEvery = Math.max(1, (int) Math.ceil(text.measureText("00.00.") * 1.2f / slot));
        for (int i = 0; i < n; i++) {
            float x0 = left + i * slot + gap / 2, x1 = left + (i + 1) * slot - gap / 2;
            float y = (float) (bottom - (bottom - top) * values[i] / max);
            boolean sel = i == selected;
            bar.setColor(sel ? Ui.YELLOW : color);
            if (values[i] > 0) {
                c.drawRoundRect(new RectF(x0, Math.min(y, bottom - Ui.dp(ctx, 2)), x1, bottom), Ui.dp(ctx, 3), Ui.dp(ctx, 3), bar);
            }
            String v = fmt(values[i]);
            if (values[i] > 0 && (sel || n <= 14)) {
                text.setColor(sel ? Ui.YELLOW : Ui.TEXT);
                float tw = text.measureText(v);
                if (tw <= slot + Ui.dp(ctx, 6) || sel) c.drawText(v, (x0 + x1 - tw) / 2, y - Ui.dp(ctx, 5), text);
            }
            if ((n - 1 - i) % labelEvery == 0 || sel) {
                text.setColor(sel ? Ui.YELLOW : Ui.MUTED);
                float tw = text.measureText(labels[i]);
                float tx = Math.max(0, Math.min(w - tw, (x0 + x1 - tw) / 2));
                c.drawText(labels[i], tx, h - Ui.dp(ctx, 6), text);
            }
        }
    }

    private String fmt(double v) {
        return String.format(Locale.GERMANY, "%,." + decimals + "f", v);
    }
}
