package de.bb6.viehmarkt.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.view.View;

import de.bb6.viehmarkt.game.Game;

/** Selbst gezeichnete Tier- und Geldkarten. */
public final class Cards {
    private Cards() {
    }

    /** Hintergrundfarbe je Tierart. */
    public static final int[] ANIMAL_COLOR = {
            Color.parseColor("#FFF1A8"), // Küken
            Color.parseColor("#E9DCCB"), // Hase
            Color.parseColor("#F7C9A0"), // Katze
            Color.parseColor("#D8B48A"), // Hund
            Color.parseColor("#E6EEF5"), // Schaf
            Color.parseColor("#C9D9A5"), // Ziege
            Color.parseColor("#F9C4CF"), // Schwein
            Color.parseColor("#BFE3C0"), // Kuh
            Color.parseColor("#C8B6E2"), // Pferd
            Color.parseColor("#F2D48B"), // Kamel
    };

    /** Farbe je Geldwert (0, 10, 20, 50, 100, 200, 500). */
    public static int moneyColor(int v) {
        switch (v) {
            case 0:
                return Color.parseColor("#BDB6AC");
            case 10:
                return Color.parseColor("#9FD3E8");
            case 20:
                return Color.parseColor("#A8DDA0");
            case 50:
                return Color.parseColor("#F5E08A");
            case 100:
                return Color.parseColor("#F5B27A");
            case 200:
                return Color.parseColor("#E79AC0");
            case 500:
                return Color.parseColor("#C4A6F0");
            default:
                return Color.parseColor("#8A7C6E");
        }
    }

    /** Eine große Tierkarte. type = -1 zeigt die Rückseite (Stapel). */
    public static class AnimalCard extends View {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF r = new RectF();
        private int type;
        private String sub;

        public AnimalCard(Context c, int type) {
            super(c);
            this.type = type;
        }

        public void setSub(String s) {
            sub = s;
            invalidate();
        }

        @Override
        protected void onDraw(Canvas c) {
            float w = getWidth(), h = getHeight();
            float pad = w * 0.04f, rad = w * 0.09f;
            r.set(pad, pad, w - pad, h - pad);
            p.setStyle(Paint.Style.FILL);
            if (type < 0) {
                p.setColor(Color.parseColor("#7A4A2A"));
                c.drawRoundRect(r, rad, rad, p);
                p.setColor(Color.parseColor("#94603A"));
                float step = w * 0.12f;
                p.setStrokeWidth(w * 0.03f);
                c.save();
                c.clipRect(r);
                for (float x = -h; x < w; x += step) c.drawLine(x, h, x + h, 0, p);
                c.restore();
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(w * 0.035f);
                p.setColor(Ui.GOLD);
                c.drawRoundRect(r, rad, rad, p);
                p.setStyle(Paint.Style.FILL);
                p.setTextAlign(Paint.Align.CENTER);
                p.setColor(Ui.GOLD);
                p.setTypeface(Typeface.DEFAULT_BOLD);
                p.setTextSize(w * 0.16f);
                c.drawText("Vieh-", w / 2, h * 0.47f, p);
                c.drawText("markt", w / 2, h * 0.47f + w * 0.18f, p);
                if (sub != null) {
                    p.setTextSize(w * 0.11f);
                    p.setColor(Color.WHITE);
                    c.drawText(sub, w / 2, h * 0.85f, p);
                }
                return;
            }
            p.setColor(ANIMAL_COLOR[type]);
            c.drawRoundRect(r, rad, rad, p);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(w * 0.03f);
            p.setColor(Color.parseColor("#5A3A22"));
            c.drawRoundRect(r, rad, rad, p);
            p.setStyle(Paint.Style.FILL);
            // Wert oben links im Kreis
            float cr = w * 0.15f;
            p.setColor(Color.parseColor("#5A3A22"));
            c.drawCircle(pad + cr * 1.2f, pad + cr * 1.2f, cr, p);
            p.setColor(Color.WHITE);
            p.setTypeface(Typeface.DEFAULT_BOLD);
            p.setTextAlign(Paint.Align.CENTER);
            String v = String.valueOf(Game.VALUE[type]);
            p.setTextSize(cr * (v.length() >= 4 ? 0.72f : 0.9f));
            c.drawText(v, pad + cr * 1.2f, pad + cr * 1.2f + p.getTextSize() * 0.35f, p);
            // Tier
            p.setTextSize(w * 0.46f);
            p.setColor(Color.BLACK);
            c.drawText(Game.EMOJI[type], w / 2, h * 0.62f, p);
            // Name
            p.setTextSize(w * 0.14f);
            p.setColor(Color.parseColor("#3A2614"));
            c.drawText(Game.NAME[type], w / 2, h * 0.86f, p);
            if (type == Game.PIG) {
                p.setTextSize(w * 0.075f);
                c.drawText("Glücksschwein", w / 2, h * 0.935f, p);
            }
        }
    }

    /** Eine kleine Geldkarte. value = -1 zeigt die Rückseite. */
    public static class MoneyCard extends View {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF r = new RectF();
        private final int value;
        private boolean selected;

        public MoneyCard(Context c, int value) {
            super(c);
            this.value = value;
            setContentDescription(value < 0 ? "verdeckte Geldkarte" : "Geldkarte " + value + " Taler");
        }

        public int value() {
            return value;
        }

        public void setSelectedCard(boolean s) {
            selected = s;
            invalidate();
        }

        public boolean isSelectedCard() {
            return selected;
        }

        @Override
        protected void onDraw(Canvas c) {
            float w = getWidth(), h = getHeight();
            float pad = w * 0.05f, rad = w * 0.14f, lift = h * 0.12f;
            if (selected) r.set(pad, pad, w - pad, h - pad - lift);
            else r.set(pad, pad + lift, w - pad, h - pad);
            p.setStyle(Paint.Style.FILL);
            p.setColor(value < 0 ? Color.parseColor("#7A4A2A") : moneyColor(value));
            c.drawRoundRect(r, rad, rad, p);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(selected ? w * 0.07f : w * 0.03f);
            p.setColor(selected ? Ui.GOLD : Color.parseColor("#3A2614"));
            c.drawRoundRect(r, rad, rad, p);
            p.setStyle(Paint.Style.FILL);
            p.setTextAlign(Paint.Align.CENTER);
            p.setTypeface(Typeface.DEFAULT_BOLD);
            float cy = (r.top + r.bottom) / 2;
            if (value < 0) {
                p.setColor(Ui.GOLD);
                p.setTextSize(w * 0.45f);
                c.drawText("?", w / 2, cy + p.getTextSize() * 0.35f, p);
                return;
            }
            p.setColor(Color.parseColor("#2A1A0C"));
            String s = String.valueOf(value);
            p.setTextSize(w * (s.length() >= 3 ? 0.36f : 0.46f));
            c.drawText(s, w / 2, cy + p.getTextSize() * 0.3f, p);
            p.setTextSize(w * 0.15f);
            c.drawText("Taler", w / 2, r.bottom - (r.bottom - r.top) * 0.1f, p);
        }
    }
}
