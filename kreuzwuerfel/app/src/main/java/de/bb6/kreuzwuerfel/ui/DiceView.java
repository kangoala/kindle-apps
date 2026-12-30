package de.bb6.kreuzwuerfel.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.os.SystemClock;
import android.view.View;

import java.util.Random;

/** Sechs Würfel: zwei weiße und vier farbige. Beim Würfeln rollen sie kurz. */
public class DiceView extends View {
    private static final long ROLL_MS = 450;
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rc = new RectF();
    private final Random rnd = new Random();
    private final int[] dice = new int[6];
    private final boolean[] out = new boolean[4];
    private long rollStart = -10000;

    public DiceView(Context c) {
        super(c);
    }

    public void show(int[] d, boolean[] o, boolean roll) {
        System.arraycopy(d, 0, dice, 0, 6);
        System.arraycopy(o, 0, out, 0, 4);
        if (roll) rollStart = SystemClock.uptimeMillis();
        invalidate();
    }

    @Override
    protected void onDraw(Canvas cv) {
        float s = Math.min(getHeight() * 0.92f, getWidth() / 6.9f), gap = s * 0.12f;
        boolean rolling = SystemClock.uptimeMillis() - rollStart < ROLL_MS;
        for (int i = 0; i < 6; i++) {
            float x = gap + i * (s + gap) + (i >= 2 ? s * 0.2f : 0), y = (getHeight() - s) / 2;
            boolean gone = i >= 2 && out[i - 2];
            int bg = i < 2 ? Color.WHITE : Ui.ROW[i - 2];
            rc.set(x, y, x + s, y + s);
            p.setStyle(Paint.Style.FILL);
            p.setColor(bg);
            p.setAlpha(gone ? 50 : 255);
            cv.drawRoundRect(rc, s * 0.18f, s * 0.18f, p);
            p.setAlpha(255);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(s * 0.03f);
            p.setColor(Ui.MUTED);
            cv.drawRoundRect(rc, s * 0.18f, s * 0.18f, p);
            if (gone) {
                cv.drawLine(x + s * 0.2f, y + s * 0.2f, x + s * 0.8f, y + s * 0.8f, p);
                continue;
            }
            int n = rolling ? 1 + rnd.nextInt(6) : dice[i];
            p.setStyle(Paint.Style.FILL);
            p.setColor(i < 2 || i == 3 ? Color.parseColor("#1B1B1B") : Color.WHITE);
            pips(cv, n, x, y, s);
        }
        if (rolling) postInvalidateDelayed(60);
    }

    private void pips(Canvas cv, int n, float x, float y, float s) {
        float a = 0.25f, m = 0.5f, b = 0.75f;
        if (n % 2 == 1) dot(cv, x, y, s, m, m);
        if (n >= 2) {
            dot(cv, x, y, s, a, a);
            dot(cv, x, y, s, b, b);
        }
        if (n >= 4) {
            dot(cv, x, y, s, a, b);
            dot(cv, x, y, s, b, a);
        }
        if (n == 6) {
            dot(cv, x, y, s, a, m);
            dot(cv, x, y, s, b, m);
        }
    }

    private void dot(Canvas cv, float x, float y, float s, float fx, float fy) {
        cv.drawCircle(x + s * fx, y + s * fy, s * 0.09f, p);
    }
}
