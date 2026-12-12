package de.bb6.boersenspiel.ui;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.view.MotionEvent;
import android.view.View;

/** Das digitale Spielbrett: vier Kursleisten von 10 bis 250. */
public class BoardView extends View {

    public interface OnCompanyClick {
        void onCompany(int company);
    }

    private static final int STEPS = 25; // 10, 20, ... 250

    private String[] names = {"", "", "", ""};
    private final int[] prices = {100, 100, 100, 100};
    private final int[] last = {100, 100, 100, 100};
    private final int[] shares = new int[4];
    private final int[] bank = new int[4];
    private final float[] shown = {100, 100, 100, 100};
    private final ValueAnimator[] anims = new ValueAnimator[4];
    private int highlight = -1;
    private boolean selectMode = false;
    private OnCompanyClick click;
    private boolean first = true;

    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF r = new RectF();

    public BoardView(Context c) {
        super(c);
    }

    public void setOnCompanyClick(OnCompanyClick c) {
        click = c;
    }

    public void setSelectMode(boolean on) {
        selectMode = on;
        invalidate();
    }

    public void setHighlight(int company) {
        highlight = company;
        invalidate();
    }

    public void setData(String[] names, int[] prices, int[] lastPrices, int[] myShares, int[] bank) {
        this.names = names;
        for (int i = 0; i < 4; i++) {
            final int idx = i;
            last[i] = lastPrices[i];
            shares[i] = myShares[i];
            this.bank[i] = bank[i];
            if (first || prices[i] == this.prices[i]) {
                if (first) shown[i] = prices[i];
                this.prices[i] = prices[i];
                continue;
            }
            this.prices[i] = prices[i];
            if (anims[i] != null) anims[i].cancel();
            ValueAnimator a = ValueAnimator.ofFloat(shown[i], prices[i]);
            a.setDuration(900);
            a.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
                @Override
                public void onAnimationUpdate(ValueAnimator va) {
                    shown[idx] = (Float) va.getAnimatedValue();
                    invalidate();
                }
            });
            anims[i] = a;
            a.start();
        }
        first = false;
        invalidate();
    }

    private float dp(float v) {
        return v * getResources().getDisplayMetrics().density;
    }

    @Override
    protected void onDraw(Canvas canvas) {
        float w = getWidth(), h = getHeight();
        float gap = dp(6);
        float rowH = (h - gap * 3) / 4f;
        float labelW = Math.min(dp(170), w * 0.3f);
        for (int i = 0; i < 4; i++) {
            float top = i * (rowH + gap);
            drawRow(canvas, i, 0, top, w, rowH, labelW);
        }
    }

    private void drawRow(Canvas c, int i, float left, float top, float w, float h, float labelW) {
        int col = Ui.COMPANY[i];
        float rad = dp(10);

        // Hintergrund der Zeile
        r.set(left, top, w, top + h);
        p.setStyle(Paint.Style.FILL);
        p.setColor(Ui.PANEL);
        c.drawRoundRect(r, rad, rad, p);
        if (highlight == i || selectMode) {
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(dp(selectMode ? 3 : 2));
            p.setColor(selectMode ? Ui.GOLD : Color.WHITE);
            c.drawRoundRect(r, rad, rad, p);
            p.setStyle(Paint.Style.FILL);
        }

        // Namensfeld
        r.set(left, top, left + labelW, top + h);
        p.setColor(col);
        c.drawRoundRect(r, rad, rad, p);
        int txt = Ui.isLight(col) ? Color.parseColor("#1A1A1A") : Color.WHITE;
        p.setColor(txt);
        p.setTypeface(Typeface.DEFAULT_BOLD);
        p.setTextAlign(Paint.Align.LEFT);
        float pad = dp(10);
        float nameSize = Math.min(dp(16), h * 0.24f);
        p.setTextSize(nameSize);
        c.drawText(ellipsize(names[i], labelW - 2 * pad), left + pad, top + pad + nameSize * 0.85f, p);
        float priceSize = Math.min(dp(28), h * 0.38f);
        p.setTextSize(priceSize);
        String price = String.valueOf(prices[i]);
        float priceY = top + pad + nameSize + priceSize * 0.95f;
        c.drawText(price, left + pad, priceY, p);
        int delta = prices[i] - last[i];
        if (delta != 0) {
            float pw = p.measureText(price);
            p.setTextSize(Math.min(dp(15), h * 0.22f));
            p.setColor(txt);
            String d = (delta > 0 ? "▲ +" : "▼ −") + Math.abs(delta);
            c.drawText(d, left + pad + pw + dp(8), priceY, p);
        }
        p.setTypeface(Typeface.DEFAULT);
        p.setTextSize(Math.min(dp(12), h * 0.18f));
        p.setColor(txt);
        c.drawText("Du: " + shares[i] + " Stk · Bank: " + bank[i], left + pad, top + h - pad * 0.7f, p);

        // Kursleiste
        float tl = left + labelW + dp(10);
        float tr = w - dp(10);
        float cellW = (tr - tl) / STEPS;
        float cellH = Math.min(h * 0.42f, dp(34));
        float cy = top + h * 0.42f;
        float cTop = cy - cellH / 2, cBot = cy + cellH / 2;
        int lighter = blend(col, Ui.PANEL, 0.55f);
        for (int s = 0; s < STEPS; s++) {
            int value = (s + 1) * 10;
            float x0 = tl + s * cellW + dp(1.2f), x1 = tl + (s + 1) * cellW - dp(1.2f);
            r.set(x0, cTop, x1, cBot);
            p.setStyle(Paint.Style.FILL);
            p.setColor(value <= shown[i] ? lighter : Ui.PANEL_LIGHT);
            c.drawRoundRect(r, dp(3), dp(3), p);
            if (value == 10 || value == 250) {
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(dp(2));
                p.setColor(value == 10 ? Ui.DOWN : Ui.GOLD);
                c.drawRoundRect(r, dp(3), dp(3), p);
                p.setStyle(Paint.Style.FILL);
            }
            if (value == 10 || value % 50 == 0) {
                p.setColor(Ui.MUTED);
                p.setTextSize(Math.min(dp(12), h * 0.17f));
                p.setTextAlign(Paint.Align.CENTER);
                c.drawText(String.valueOf(value), (x0 + x1) / 2, cBot + dp(14), p);
                p.setTextAlign(Paint.Align.LEFT);
            }
        }

        // alter Kurs (Ring) und aktueller Kurs (Marker)
        float radius = Math.min(cellH * 0.75f, cellW * 0.95f);
        if (last[i] != prices[i]) {
            float lx = tl + (last[i] / 10f - 0.5f) * cellW;
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(dp(2));
            p.setColor(Ui.MUTED);
            c.drawCircle(lx, cy, radius * 0.7f, p);
            p.setStyle(Paint.Style.FILL);
        }
        float mx = tl + (shown[i] / 10f - 0.5f) * cellW;
        p.setColor(Color.WHITE);
        c.drawCircle(mx, cy, radius, p);
        p.setColor(col);
        c.drawCircle(mx, cy, radius - dp(3), p);
        p.setColor(txt);
        p.setTypeface(Typeface.DEFAULT_BOLD);
        p.setTextAlign(Paint.Align.CENTER);
        p.setTextSize(radius * 0.8f);
        c.drawText(String.valueOf(Math.round(shown[i] / 10f) * 10), mx, cy + radius * 0.28f, p);
        p.setTextAlign(Paint.Align.LEFT);
        p.setTypeface(Typeface.DEFAULT);
    }

    private String ellipsize(String s, float max) {
        if (p.measureText(s) <= max) return s;
        while (s.length() > 1 && p.measureText(s + "…") > max) s = s.substring(0, s.length() - 1);
        return s + "…";
    }

    private static int blend(int a, int b, float t) {
        return Color.rgb(
                (int) (Color.red(a) * (1 - t) + Color.red(b) * t),
                (int) (Color.green(a) * (1 - t) + Color.green(b) * t),
                (int) (Color.blue(a) * (1 - t) + Color.blue(b) * t));
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        if (e.getAction() == MotionEvent.ACTION_DOWN) return true;
        if (e.getAction() == MotionEvent.ACTION_UP && click != null) {
            float gap = dp(6);
            float rowH = (getHeight() - gap * 3) / 4f;
            int row = (int) (e.getY() / (rowH + gap));
            if (row >= 0 && row < 4) {
                performClick();
                click.onCompany(row);
            }
            return true;
        }
        return super.onTouchEvent(e);
    }

    @Override
    public boolean performClick() {
        return super.performClick();
    }
}
