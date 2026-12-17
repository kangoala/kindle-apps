package de.bb6.staedtereise.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.View;

/** Ein Würfel mit Augen. Wert 0 = noch nicht gewürfelt. Kurzes Rollen beim neuen Wert. */
public class DiceView extends View {
    private int value, shown;
    private long rollUntil;
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);

    public DiceView(Context c) {
        super(c);
    }

    public void set(int v, boolean animate) {
        if (v == value) return;
        value = v;
        setContentDescription(v == 0 ? "Würfel" : "Würfel " + v);
        rollUntil = animate && v > 0 ? System.currentTimeMillis() + 550 : 0;
        invalidate();
    }

    @Override
    protected void onDraw(Canvas c) {
        boolean rolling = System.currentTimeMillis() < rollUntil;
        shown = rolling ? 1 + (int) ((System.currentTimeMillis() / 70) % 6) : value;
        float s = Math.min(getWidth(), getHeight()) * 0.9f;
        float x = (getWidth() - s) / 2f, y = (getHeight() - s) / 2f;
        if (rolling) {
            c.save();
            c.rotate((System.currentTimeMillis() / 4) % 360, getWidth() / 2f, getHeight() / 2f);
        }
        RectF r = new RectF(x, y, x + s, y + s);
        p.setStyle(Paint.Style.FILL);
        p.setColor(shown == 0 ? Color.parseColor("#2E4670") : Color.parseColor("#FBF7EC"));
        c.drawRoundRect(r, s * 0.18f, s * 0.18f, p);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(s * 0.04f);
        p.setColor(Color.parseColor("#0E1626"));
        c.drawRoundRect(r, s * 0.18f, s * 0.18f, p);
        if (shown > 0) {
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
                if (pips[shown - 1][i]) c.drawCircle(cx + (i % 3 - 1) * d, cy + (i / 3 - 1) * d, pr, p);
            }
        }
        if (rolling) {
            c.restore();
            postInvalidateOnAnimation();
        }
    }
}
