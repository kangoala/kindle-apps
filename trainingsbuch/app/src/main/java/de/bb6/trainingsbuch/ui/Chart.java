package de.bb6.trainingsbuch.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.view.View;

import java.util.List;
import java.util.Locale;

/** Einfacher Verlauf: Puls (rot) und Tempo (blau) über die Zeit. */
public class Chart extends View {
    private final List<int[]> samples;
    private final Paint grid = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint hr = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint sp = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint label = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint rp = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final String speedUnit;
    private final double factor;

    public Chart(Context c, List<int[]> samples, String speedUnit, double factor) {
        super(c);
        this.samples = samples;
        this.speedUnit = speedUnit;
        this.factor = factor;
        rp.setColor(Ui.GREEN);
        rp.setStyle(Paint.Style.STROKE);
        rp.setStrokeWidth(Ui.dp(c, 2f));
        grid.setColor(Ui.PANEL_LIGHT);
        grid.setStrokeWidth(Ui.dp(c, 1));
        hr.setColor(Ui.RED);
        hr.setStyle(Paint.Style.STROKE);
        hr.setStrokeWidth(Ui.dp(c, 2.5f));
        sp.setColor(Ui.BLUE);
        sp.setStyle(Paint.Style.STROKE);
        sp.setStrokeWidth(Ui.dp(c, 2.5f));
        label.setColor(Ui.MUTED);
        label.setTextSize(Ui.dp(c, 12));
    }

    @Override
    protected void onDraw(Canvas c) {
        int w = getWidth(), h = getHeight();
        float left = Ui.dp(getContext(), 36), right = w - Ui.dp(getContext(), 44);
        float top = Ui.dp(getContext(), 10), bottom = h - Ui.dp(getContext(), 22);
        for (int i = 0; i <= 4; i++) {
            float y = top + (bottom - top) * i / 4f;
            c.drawLine(left, y, right, y, grid);
        }
        if (samples == null || samples.size() < 2) {
            c.drawText("Keine Verlaufsdaten", left + 10, (top + bottom) / 2, label);
            return;
        }
        int tMax = Math.max(1, samples.get(samples.size() - 1)[0]);
        int hrMax = 60, hrMin = 250;
        int spMax = 10;
        int rpmMax = 0;
        for (int[] s : samples) {
            if (s.length > 6) rpmMax = Math.max(rpmMax, s[6]);
            if (s[1] > 0) {
                hrMax = Math.max(hrMax, s[1]);
                hrMin = Math.min(hrMin, s[1]);
            }
            spMax = Math.max(spMax, s[2]);
        }
        if (hrMin > hrMax) hrMin = 40;
        hrMin = Math.max(0, (hrMin / 10) * 10 - 10);
        hrMax = (hrMax / 10 + 1) * 10;
        spMax = (spMax / 10 + 1) * 10;
        int rpmTop = rpmMax > 0 ? (rpmMax / 20 + 1) * 20 : 0;
        Path ph = new Path(), ps = new Path(), pr = new Path();
        boolean rStarted = false;
        boolean hStarted = false, sStarted = false;
        for (int[] s : samples) {
            float x = left + (right - left) * s[0] / (float) tMax;
            if (s[1] > 0) {
                float y = bottom - (bottom - top) * (s[1] - hrMin) / (float) (hrMax - hrMin);
                if (!hStarted) ph.moveTo(x, y);
                else ph.lineTo(x, y);
                hStarted = true;
            }
            if (rpmTop > 0 && s.length > 6) {
                float yr = bottom - (bottom - top) * s[6] / (float) rpmTop;
                if (!rStarted) pr.moveTo(x, yr);
                else pr.lineTo(x, yr);
                rStarted = true;
            }
            float ys = bottom - (bottom - top) * s[2] / (float) spMax;
            if (!sStarted) ps.moveTo(x, ys);
            else ps.lineTo(x, ys);
            sStarted = true;
        }
        if (rpmTop > 0) c.drawPath(pr, rp);
        c.drawPath(ps, sp);
        c.drawPath(ph, hr);
        label.setColor(Ui.RED);
        c.drawText(String.valueOf(hrMax), 4, top + label.getTextSize(), label);
        c.drawText(String.valueOf(hrMin), 4, bottom, label);
        label.setColor(Ui.BLUE);
        c.drawText(String.format(Locale.GERMANY, "%.0f", spMax / 10.0 * factor), right + 6, top + label.getTextSize(), label);
        if (rpmTop > 0) {
            label.setColor(Ui.GREEN);
            c.drawText(String.valueOf(rpmTop), right + 6, top + 2.4f * label.getTextSize(), label);
            label.setColor(Ui.BLUE);
        }
        c.drawText(speedUnit, right + 6, bottom, label);
        label.setColor(Ui.MUTED);
        c.drawText("0 min", left, h - 4, label);
        String end = (tMax / 60) + " min";
        c.drawText(end, right - label.measureText(end), h - 4, label);
    }
}
