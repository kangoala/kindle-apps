package de.bb6.trainingsbuch.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.view.MotionEvent;
import android.view.View;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Großes Diagramm für ein Training. Jede Kurve hat ihren eigenen Maßstab.
 * Mit dem Finger über das Diagramm fahren zeigt die genauen Werte an dieser Stelle.
 */
public class SeriesChart extends View {

    /** Eine Messgröße: Spalte in den Messpunkten, Name, Farbe, Einheit und Umrechnung. */
    public static final class Series {
        public final int column;
        public final String name;
        public final int color;
        public final String unit;
        public final double scale;   // gespeicherter Wert × scale = angezeigter Wert
        public final int decimals;
        public final boolean fromMin; // Achse beginnt beim kleinsten Wert (Puls) statt bei 0

        public Series(int column, String name, int color, String unit, double scale, int decimals, boolean fromMin) {
            this.column = column;
            this.name = name;
            this.color = color;
            this.unit = unit;
            this.scale = scale;
            this.decimals = decimals;
            this.fromMin = fromMin;
        }

        public String format(double v) {
            return String.format(Locale.GERMANY, "%." + decimals + "f", v) + (unit.isEmpty() ? "" : " " + unit);
        }
    }

    private final List<int[]> samples;
    private final List<Series> series = new ArrayList<>();
    private int smooth = 1;

    // aufbereitete Punkte: Zeit + Mittelwerte je Kurve
    private float[] times = new float[0];
    private double[][] values = new double[0][];
    private double[] lo = new double[0], hi = new double[0];

    private float cursorX = -1;
    private final Paint grid = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint line = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint box = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint cursor = new Paint(Paint.ANTI_ALIAS_FLAG);

    public SeriesChart(Context c, List<int[]> samples) {
        super(c);
        this.samples = samples;
        grid.setColor(Ui.PANEL_LIGHT);
        grid.setStrokeWidth(Ui.dp(c, 1));
        line.setStyle(Paint.Style.STROKE);
        line.setStrokeWidth(Ui.dp(c, 2.5f));
        line.setStrokeJoin(Paint.Join.ROUND);
        text.setTextSize(Ui.dp(c, 13));
        box.setColor(Color.argb(230, 20, 32, 46));
        cursor.setColor(Ui.TEXT);
        cursor.setStrokeWidth(Ui.dp(c, 1.5f));
    }

    public void setSeries(List<Series> s, int smoothSeconds) {
        series.clear();
        series.addAll(s);
        smooth = Math.max(1, smoothSeconds);
        prepare();
        invalidate();
    }

    /** Messpunkte in Abschnitte von „smooth“ Sekunden mitteln. Nullen beim Puls zählen nicht. */
    private void prepare() {
        int n = series.size();
        if (samples == null || samples.isEmpty()) {
            times = new float[0];
            values = new double[n][0];
            lo = new double[n];
            hi = new double[n];
            return;
        }
        List<Float> t = new ArrayList<>();
        List<double[]> v = new ArrayList<>();
        int bucket = Integer.MIN_VALUE;
        double tSum = 0;
        int count = 0;
        double[] sum = new double[n];
        int[] cnt = new int[n];
        for (int i = 0; i <= samples.size(); i++) {
            int[] s = i < samples.size() ? samples.get(i) : null;
            int b = s == null ? Integer.MAX_VALUE : (s[0] - 1) / smooth;
            if (b != bucket && count > 0) {
                double[] row = new double[n];
                for (int k = 0; k < n; k++) row[k] = cnt[k] > 0 ? sum[k] / cnt[k] : Double.NaN;
                t.add((float) (tSum / count));
                v.add(row);
                tSum = 0;
                count = 0;
                java.util.Arrays.fill(sum, 0);
                java.util.Arrays.fill(cnt, 0);
            }
            if (s == null) break;
            bucket = b;
            tSum += s[0];
            count++;
            for (int k = 0; k < n; k++) {
                Series se = series.get(k);
                if (se.column >= s.length) continue;
                int raw = s[se.column];
                if (se.fromMin && raw <= 0) continue; // Puls 0 = kein Signal
                sum[k] += raw * se.scale;
                cnt[k]++;
            }
        }
        times = new float[t.size()];
        values = new double[n][t.size()];
        lo = new double[n];
        hi = new double[n];
        for (int i = 0; i < t.size(); i++) {
            times[i] = t.get(i);
            for (int k = 0; k < n; k++) values[k][i] = v.get(i)[k];
        }
        for (int k = 0; k < n; k++) {
            double mn = Double.MAX_VALUE, mx = -Double.MAX_VALUE;
            for (double d : values[k]) {
                if (Double.isNaN(d)) continue;
                mn = Math.min(mn, d);
                mx = Math.max(mx, d);
            }
            if (mn > mx) {
                mn = 0;
                mx = 1;
            }
            Series se = series.get(k);
            if (!se.fromMin) mn = Math.min(0, mn);
            double range = Math.max(mx - mn, se.fromMin ? 20 : (se.decimals > 0 ? 1 : 10));
            double step = niceStep(range / 4);
            lo[k] = Math.floor(mn / step) * step;
            hi[k] = Math.ceil((lo[k] + Math.max(range, mx - lo[k])) / step) * step;
            if (hi[k] <= lo[k]) hi[k] = lo[k] + step;
        }
    }

    private static double niceStep(double raw) {
        double p = Math.pow(10, Math.floor(Math.log10(Math.max(raw, 1e-9))));
        double r = raw / p;
        double s = r <= 1 ? 1 : r <= 2 ? 2 : r <= 5 ? 5 : 10;
        return s * p;
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
            case MotionEvent.ACTION_MOVE:
                getParent().requestDisallowInterceptTouchEvent(true);
                cursorX = e.getX();
                invalidate();
                return true;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                getParent().requestDisallowInterceptTouchEvent(false);
                return true;
        }
        return super.onTouchEvent(e);
    }

    @Override
    protected void onDraw(Canvas c) {
        Context ctx = getContext();
        int w = getWidth(), h = getHeight();
        float left = Ui.dp(ctx, 46), right = w - Ui.dp(ctx, 46);
        float top = Ui.dp(ctx, 12), bottom = h - Ui.dp(ctx, 26);
        for (int i = 0; i <= 4; i++) {
            float y = top + (bottom - top) * i / 4f;
            c.drawLine(left, y, right, y, grid);
        }
        text.setColor(Ui.MUTED);
        if (times.length < 2 || series.isEmpty()) {
            c.drawText(series.isEmpty() ? "Bitte unten mindestens eine Kurve einschalten"
                    : "Für dieses Training gibt es keinen Verlauf", left + 10, (top + bottom) / 2, text);
            return;
        }
        float tMax = Math.max(1, times[times.length - 1]);
        // Zeitachse
        int stepMin = niceMinutes(tMax / 60f);
        for (int m = 0; m <= tMax / 60f; m += stepMin) {
            float x = left + (right - left) * (m * 60f) / tMax;
            c.drawLine(x, bottom, x, bottom + Ui.dp(ctx, 4), grid);
            String s = m + " min";
            float tx = Math.min(Math.max(x - text.measureText(s) / 2, 0), w - text.measureText(s));
            c.drawText(s, tx, h - Ui.dp(ctx, 6), text);
        }
        // Kurven
        for (int k = 0; k < series.size(); k++) {
            line.setColor(series.get(k).color);
            Path p = new Path();
            boolean started = false;
            for (int i = 0; i < times.length; i++) {
                double v = values[k][i];
                if (Double.isNaN(v)) {
                    started = false;
                    continue;
                }
                float x = left + (right - left) * times[i] / tMax;
                float y = (float) (bottom - (bottom - top) * (v - lo[k]) / (hi[k] - lo[k]));
                if (!started) p.moveTo(x, y);
                else p.lineTo(x, y);
                started = true;
            }
            c.drawPath(p, line);
        }
        // Achsenbeschriftung: erste Kurve links, zweite rechts
        for (int k = 0; k < Math.min(2, series.size()); k++) {
            Series se = series.get(k);
            text.setColor(se.color);
            for (int i = 0; i <= 4; i++) {
                double v = hi[k] - (hi[k] - lo[k]) * i / 4.0;
                String s = String.format(Locale.GERMANY, "%." + (hi[k] - lo[k] < 4 ? 1 : 0) + "f", v);
                float y = top + (bottom - top) * i / 4f + text.getTextSize() / 3;
                float x = k == 0 ? left - Ui.dp(ctx, 4) - text.measureText(s) : right + Ui.dp(ctx, 4);
                c.drawText(s, x, y, text);
            }
        }
        // Fingerposition mit Werten
        if (cursorX >= 0) {
            float cx = Math.max(left, Math.min(right, cursorX));
            float t = (cx - left) / (right - left) * tMax;
            int idx = 0;
            for (int i = 1; i < times.length; i++) if (Math.abs(times[i] - t) < Math.abs(times[idx] - t)) idx = i;
            float x = left + (right - left) * times[idx] / tMax;
            c.drawLine(x, top, x, bottom, cursor);
            List<String> lines = new ArrayList<>();
            List<Integer> colors = new ArrayList<>();
            int sec = Math.round(times[idx]);
            lines.add(String.format(Locale.GERMANY, "nach %d:%02d min", sec / 60, sec % 60));
            colors.add(Ui.TEXT);
            for (int k = 0; k < series.size(); k++) {
                double v = values[k][idx];
                lines.add(series.get(k).name + ": " + (Double.isNaN(v) ? "–" : series.get(k).format(v)));
                colors.add(series.get(k).color);
            }
            float lh = text.getTextSize() * 1.35f, pad = Ui.dp(ctx, 8);
            float bw = 0;
            for (String s : lines) bw = Math.max(bw, text.measureText(s));
            bw += 2 * pad;
            float bh = lines.size() * lh + pad;
            float bx = x + Ui.dp(ctx, 10);
            if (bx + bw > w - 4) bx = x - Ui.dp(ctx, 10) - bw;
            float by = top + Ui.dp(ctx, 4);
            c.drawRoundRect(new RectF(bx, by, bx + bw, by + bh), pad, pad, box);
            line.setStyle(Paint.Style.FILL);
            for (int k = 0; k < series.size(); k++) {
                double v = values[k][idx];
                if (Double.isNaN(v)) continue;
                line.setColor(series.get(k).color);
                c.drawCircle(x, (float) (bottom - (bottom - top) * (v - lo[k]) / (hi[k] - lo[k])), Ui.dp(ctx, 4), line);
            }
            line.setStyle(Paint.Style.STROKE);
            for (int i = 0; i < lines.size(); i++) {
                text.setColor(colors.get(i));
                c.drawText(lines.get(i), bx + pad, by + (i + 1) * lh, text);
            }
        }
    }

    private static int niceMinutes(float total) {
        int[] steps = {1, 2, 5, 10, 15, 30, 60};
        for (int s : steps) if (total / s <= 8) return s;
        return 120;
    }
}
