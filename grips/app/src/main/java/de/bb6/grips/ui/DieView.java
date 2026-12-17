package de.bb6.grips.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.View;

/** Ein einzelner Spielwürfel. 0 = noch nicht gewürfelt (Fragezeichen). */
public class DieView extends View {
    private int value;
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);

    public DieView(Context c) {
        super(c);
    }

    public void set(int v) {
        value = v;
        invalidate();
    }

    @Override
    protected void onDraw(Canvas c) {
        float s = Math.min(getWidth(), getHeight()) * 0.92f;
        float x0 = (getWidth() - s) / 2f, y0 = (getHeight() - s) / 2f;
        RectF rc = new RectF(x0, y0, x0 + s, y0 + s);
        p.setStyle(Paint.Style.FILL);
        p.setColor(value == 0 ? Color.parseColor("#55688F") : Color.WHITE);
        c.drawRoundRect(rc, s * 0.18f, s * 0.18f, p);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(s * 0.04f);
        p.setColor(Color.parseColor("#0E1830"));
        c.drawRoundRect(rc, s * 0.18f, s * 0.18f, p);
        p.setStyle(Paint.Style.FILL);
        if (value == 0) {
            p.setColor(Color.WHITE);
            p.setTextAlign(Paint.Align.CENTER);
            p.setTextSize(s * 0.6f);
            c.drawText("?", x0 + s / 2, y0 + s * 0.72f, p);
            return;
        }
        p.setColor(Color.parseColor("#1A1A1A"));
        float pr = s * 0.085f;
        float a = 0.25f, m = 0.5f, b = 0.75f;
        float[][] pts;
        switch (value) {
            case 1: pts = new float[][]{{m, m}}; break;
            case 2: pts = new float[][]{{a, a}, {b, b}}; break;
            case 3: pts = new float[][]{{a, a}, {m, m}, {b, b}}; break;
            case 4: pts = new float[][]{{a, a}, {b, a}, {a, b}, {b, b}}; break;
            case 5: pts = new float[][]{{a, a}, {b, a}, {m, m}, {a, b}, {b, b}}; break;
            default: pts = new float[][]{{a, a}, {b, a}, {a, m}, {b, m}, {a, b}, {b, b}};
        }
        for (float[] q : pts) c.drawCircle(x0 + q[0] * s, y0 + q[1] * s, pr, p);
    }
}
