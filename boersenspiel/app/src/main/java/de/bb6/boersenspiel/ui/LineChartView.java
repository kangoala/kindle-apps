package de.bb6.boersenspiel.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Typeface;
import android.view.View;

import java.util.ArrayList;
import java.util.List;

/** Einfaches Liniendiagramm: Werte über der Zahl der ausgespielten Karten. */
public class LineChartView extends View {

    public static class Series {
        final String name;
        final int color;
        final int[] values;

        public Series(String name, int color, int[] values) {
            this.name = name;
            this.color = color;
            this.values = values;
        }
    }

    private final List<Series> series = new ArrayList<>();
    private String title = "";
    private String unit = "";
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();

    public LineChartView(Context c) {
        super(c);
    }

    public void setData(String title, String unit, List<Series> s) {
        this.title = title;
        this.unit = unit;
        series.clear();
        series.addAll(s);
        invalidate();
    }

    private float dp(float v) {
        return v * getResources().getDisplayMetrics().density;
    }

    /** "Schöne" Schrittweite für die Achsenbeschriftung. */
    private static int niceStep(int max, int parts) {
        double raw = Math.max(1, max) / (double) parts;
        double mag = Math.pow(10, Math.floor(Math.log10(raw)));
        double n = raw / mag;
        double step = n <= 1 ? 1 : n <= 2 ? 2 : n <= 5 ? 5 : 10;
        return (int) Math.max(1, Math.round(step * mag));
    }

    @Override
    protected void onDraw(Canvas c) {
        float w = getWidth(), h = getHeight();
        p.setStyle(Paint.Style.FILL);
        p.setColor(Ui.PANEL);
        c.drawRoundRect(0, 0, w, h, dp(12), dp(12), p);
        if (series.isEmpty()) return;

        int n = 0, max = 1;
        for (Series s : series) {
            n = Math.max(n, s.values.length);
            for (int v : s.values) max = Math.max(max, v);
        }
        int xMax = Math.max(1, n - 1);
        int yStep = niceStep(max, 5);
        int yMax = ((max + yStep - 1) / yStep) * yStep;

        // Titel
        p.setColor(Ui.GOLD);
        p.setTypeface(Typeface.DEFAULT_BOLD);
        p.setTextSize(dp(17));
        c.drawText(title, dp(14), dp(26), p);

        // Legende (rechts oben, umbrechend)
        p.setTextSize(dp(13));
        float lx = dp(14), ly = dp(48);
        for (Series s : series) {
            float tw = p.measureText(s.name) + dp(34);
            if (lx + tw > w - dp(10)) {
                lx = dp(14);
                ly += dp(20);
            }
            p.setColor(s.color);
            c.drawRect(lx, ly - dp(9), lx + dp(18), ly - dp(5), p);
            p.setColor(Ui.TEXT);
            c.drawText(s.name, lx + dp(24), ly, p);
            lx += tw;
        }

        float left = dp(70), right = w - dp(16), top = ly + dp(16), bottom = h - dp(34);
        if (bottom - top < dp(40)) return;
        p.setTypeface(Typeface.DEFAULT);
        p.setTextSize(dp(12));

        // Raster + Y-Achse
        for (int v = 0; v <= yMax; v += yStep) {
            float y = bottom - (bottom - top) * v / yMax;
            p.setColor(Ui.PANEL_LIGHT);
            p.setStrokeWidth(dp(1));
            c.drawLine(left, y, right, y, p);
            p.setColor(Ui.MUTED);
            p.setTextAlign(Paint.Align.RIGHT);
            c.drawText(v + unit, left - dp(6), y + dp(4), p);
        }
        // X-Achse
        int xStep = niceStep(xMax, 10);
        p.setTextAlign(Paint.Align.CENTER);
        for (int x = 0; x <= xMax; x += xStep) {
            float px = left + (right - left) * x / xMax;
            p.setColor(Ui.MUTED);
            c.drawText(String.valueOf(x), px, bottom + dp(16), p);
        }
        c.drawText("ausgespielte Karten", (left + right) / 2, bottom + dp(31), p);
        p.setTextAlign(Paint.Align.LEFT);

        // Linien
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(dp(3));
        p.setStrokeJoin(Paint.Join.ROUND);
        for (Series s : series) {
            path.reset();
            for (int i = 0; i < s.values.length; i++) {
                float px = left + (right - left) * i / xMax;
                float py = bottom - (bottom - top) * s.values[i] / (float) yMax;
                if (i == 0) path.moveTo(px, py);
                else path.lineTo(px, py);
            }
            p.setColor(s.color);
            c.drawPath(path, p);
        }
        p.setStyle(Paint.Style.FILL);
    }
}
