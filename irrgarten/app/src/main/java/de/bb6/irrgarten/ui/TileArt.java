package de.bb6.irrgarten.ui;

import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;

import de.bb6.irrgarten.game.Game;

/** Zeichnet eine Gangplatte: grüne Hecke mit sandigem Weg. */
public final class TileArt {
    public static final int HEDGE = Color.parseColor("#2F6B3A");
    public static final int HEDGE_DARK = Color.parseColor("#1F4D29");
    public static final int PATH = Color.parseColor("#EBD9A6");
    public static final int PATH_EDGE = Color.parseColor("#C9B27A");

    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF r = new RectF();

    public TileArt() {
        text.setTextAlign(Paint.Align.CENTER);
    }

    /**
     * @param home Spielerfarbe der Startecke oder 0
     */
    public void draw(Canvas c, float x, float y, float s, int open, int treasure, boolean fixed, int home) {
        float g = s * 0.03f;
        // Hecke
        fill.setStyle(Paint.Style.FILL);
        fill.setColor(HEDGE_DARK);
        r.set(x + g, y + g, x + s - g, y + s - g);
        c.drawRoundRect(r, s * 0.1f, s * 0.1f, fill);
        fill.setColor(HEDGE);
        r.set(x + g * 2, y + g * 2, x + s - g * 2, y + s - g * 3);
        c.drawRoundRect(r, s * 0.09f, s * 0.09f, fill);
        // Weg
        float pw = s * 0.36f;
        float cx = x + s / 2, cy = y + s / 2;
        float a = cx - pw / 2, b = cx + pw / 2, t = cy - pw / 2, u = cy + pw / 2;
        fill.setColor(PATH_EDGE);
        float e = s * 0.025f;
        drawPath(c, x, y, s, open, a - e, b + e, t - e, u + e);
        fill.setColor(PATH);
        drawPath(c, x, y, s, open, a, b, t, u);
        // Startecke
        if (home != 0) {
            fill.setColor(home);
            c.drawCircle(cx, cy, s * 0.2f, fill);
            fill.setColor(Color.argb(120, 0, 0, 0));
            fill.setStyle(Paint.Style.STROKE);
            fill.setStrokeWidth(s * 0.025f);
            c.drawCircle(cx, cy, s * 0.2f, fill);
            fill.setStyle(Paint.Style.FILL);
        }
        // feste Platte: vier kleine Steine in den Ecken
        if (fixed) {
            fill.setColor(Color.parseColor("#9AA39A"));
            float d = s * 0.13f, rr = s * 0.045f;
            c.drawCircle(x + d, y + d, rr, fill);
            c.drawCircle(x + s - d, y + d, rr, fill);
            c.drawCircle(x + d, y + s - d, rr, fill);
            c.drawCircle(x + s - d, y + s - d, rr, fill);
        }
        // Schatz
        if (treasure >= 0) {
            fill.setColor(Color.WHITE);
            c.drawCircle(cx, cy, s * 0.24f, fill);
            fill.setColor(Color.argb(90, 0, 0, 0));
            fill.setStyle(Paint.Style.STROKE);
            fill.setStrokeWidth(s * 0.02f);
            c.drawCircle(cx, cy, s * 0.24f, fill);
            fill.setStyle(Paint.Style.FILL);
            text.setTextSize(s * 0.3f);
            text.setColor(Color.BLACK);
            Paint.FontMetrics fm = text.getFontMetrics();
            c.drawText(Game.SYMBOL[treasure], cx, cy - (fm.ascent + fm.descent) / 2, text);
        }
    }

    private void drawPath(Canvas c, float x, float y, float s, int open, float a, float b, float t, float u) {
        c.drawRect(a, t, b, u, fill);
        if ((open & Game.UP) != 0) c.drawRect(a, y, b, u, fill);
        if ((open & Game.DOWN) != 0) c.drawRect(a, t, b, y + s, fill);
        if ((open & Game.LEFT) != 0) c.drawRect(x, t, b, u, fill);
        if ((open & Game.RIGHT) != 0) c.drawRect(a, t, x + s, u, fill);
    }
}
