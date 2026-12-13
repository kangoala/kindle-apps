package de.bb6.budenbummel.ui;

import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;

/** Zeichnet einen Würfel mit Augen. */
public final class DiceView {
    private DiceView() {
    }

    private static final boolean[][] PIPS = {
            {false, false, false, false, true, false, false, false, false},
            {true, false, false, false, false, false, false, false, true},
            {true, false, false, false, true, false, false, false, true},
            {true, false, true, false, false, false, true, false, true},
            {true, false, true, false, true, false, true, false, true},
            {true, false, true, true, false, true, true, false, true},
    };

    public static void drawDie(Canvas c, Paint p, float x, float y, float s, int v) {
        RectF r = new RectF(x, y, x + s, y + s);
        p.setStyle(Paint.Style.FILL);
        p.setColor(Color.parseColor("#FBF7EC"));
        c.drawRoundRect(r, s * 0.18f, s * 0.18f, p);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(s * 0.05f);
        p.setColor(Color.parseColor("#2A2A2A"));
        c.drawRoundRect(r, s * 0.18f, s * 0.18f, p);
        if (v < 1 || v > 6) return;
        p.setStyle(Paint.Style.FILL);
        p.setColor(Color.parseColor("#C8283B"));
        float d = s * 0.25f, pr = s * 0.09f, cx = x + s / 2, cy = y + s / 2;
        for (int i = 0; i < 9; i++) {
            if (PIPS[v - 1][i]) c.drawCircle(cx + (i % 3 - 1) * d, cy + (i / 3 - 1) * d, pr, p);
        }
    }
}
