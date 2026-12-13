package de.bb6.wunderwald.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.View;

/** Zwei Würfel mit Augen. Wert 0 = noch nicht gewürfelt. */
public class DiceView extends View {
    private int a, b;
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);

    public DiceView(Context c) {
        super(c);
    }

    public void set(int a, int b) {
        this.a = a;
        this.b = b;
        setContentDescription(a == 0 ? "Würfel" : "Würfel " + a + " und " + b);
        invalidate();
    }

    @Override
    protected void onDraw(Canvas c) {
        float s = Math.min(getHeight(), getWidth() / 2.3f);
        float gap = s * 0.3f;
        float left = (getWidth() - 2 * s - gap) / 2f;
        float top = (getHeight() - s) / 2f;
        die(c, left, top, s, a);
        die(c, left + s + gap, top, s, b);
    }

    private void die(Canvas c, float x, float y, float s, int v) {
        RectF r = new RectF(x, y, x + s, y + s);
        p.setStyle(Paint.Style.FILL);
        p.setColor(v == 0 ? Color.parseColor("#3C5A44") : Color.parseColor("#FBF7EC"));
        c.drawRoundRect(r, s * 0.18f, s * 0.18f, p);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(s * 0.04f);
        p.setColor(Color.parseColor("#2A2A2A"));
        c.drawRoundRect(r, s * 0.18f, s * 0.18f, p);
        if (v == 0) return;
        p.setStyle(Paint.Style.FILL);
        p.setColor(Color.parseColor("#1E1E1E"));
        float d = s * 0.25f, pr = s * 0.09f, cx = x + s / 2, cy = y + s / 2;
        boolean[][] pips = {
                {false, false, false, false, true, false, false, false, false},
                {true, false, false, false, false, false, false, false, true},
                {true, false, false, false, true, false, false, false, true},
                {true, false, true, false, false, false, true, false, true},
                {true, false, true, false, true, false, true, false, true},
                {true, false, true, true, false, true, true, false, true},
        };
        for (int i = 0; i < 9; i++) {
            if (pips[v - 1][i]) c.drawCircle(cx + (i % 3 - 1) * d, cy + (i / 3 - 1) * d, pr, p);
        }
    }
}
