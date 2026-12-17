package de.bb6.staedtereise.ui;

import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.text.InputType;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Farben und kleine Helfer, damit alle Bildschirme gleich aussehen. */
public final class Ui {
    private Ui() {
    }

    public static final int BG = Color.parseColor("#14213A");
    public static final int PANEL = Color.parseColor("#1F3152");
    public static final int PANEL_LIGHT = Color.parseColor("#2E4670");
    public static final int GOLD = Color.parseColor("#F2C14E");
    public static final int TEXT = Color.parseColor("#F5F3EC");
    public static final int MUTED = Color.parseColor("#AFBCD4");
    public static final int GREEN = Color.parseColor("#3E9B58");
    public static final int RED = Color.parseColor("#C8483B");
    public static final int PURPLE = Color.parseColor("#7B5CC8");
    public static final int SKY = Color.parseColor("#3A8FD6");

    /** Farben der sechs Gebiete (Kartenfarben). */
    public static final int[] REGION = {
            Color.parseColor("#3A7BD5"), // Nord – blau
            Color.parseColor("#D2453A"), // Nordost – rot
            Color.parseColor("#3E9B58"), // West – grün
            Color.parseColor("#E3AC12"), // Mitte – gelb
            Color.parseColor("#9B59C6"), // Südwest – lila
            Color.parseColor("#EE8A2A"), // Süd – orange
    };

    /** Figurenfarben der Spieler (anders als die Gebietsfarben). */
    public static final int[] PLAYER = {
            Color.parseColor("#FF4FA3"), // pink
            Color.parseColor("#17C6D8"), // türkis
            Color.parseColor("#2B2B2B"), // schwarz
            Color.parseColor("#FAFAFA"), // weiß
            Color.parseColor("#9BE01F"), // hellgrün
            Color.parseColor("#8B5A2B"), // braun
    };
    public static final String[] PLAYER_COLOR_NAME = {"Pink", "Türkis", "Schwarz", "Weiß", "Hellgrün", "Braun"};

    public static int dp(Context c, float v) {
        return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, c.getResources().getDisplayMetrics()));
    }

    public static GradientDrawable round(int color, float radiusPx) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(radiusPx);
        return g;
    }

    public static GradientDrawable roundStroke(int color, float radiusPx, int strokePx, int strokeColor) {
        GradientDrawable g = round(color, radiusPx);
        g.setStroke(strokePx, strokeColor);
        return g;
    }

    public static TextView text(Context c, String s, float sp, int color, boolean bold) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTextColor(color);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }

    public static Button button(Context c, String s, int color) {
        Button b = new Button(c);
        b.setText(s);
        b.setAllCaps(false);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17);
        b.setTypeface(Typeface.DEFAULT_BOLD);
        boolean light = isLight(color);
        b.setTextColor(light ? Color.parseColor("#1A1A1A") : Color.WHITE);
        float r = dp(c, 10);
        StateListDrawable sl = new StateListDrawable();
        sl.addState(new int[]{-android.R.attr.state_enabled}, round(Color.parseColor("#3C4A66"), r));
        sl.addState(new int[]{android.R.attr.state_pressed}, round(darker(color), r));
        sl.addState(new int[]{}, round(color, r));
        b.setBackground(sl);
        int ph = dp(c, 16), pv = dp(c, 10);
        b.setPadding(ph, pv, ph, pv);
        b.setMinHeight(dp(c, 52));
        b.setMinimumHeight(dp(c, 52));
        return b;
    }

    public static Button smallButton(Context c, String s, int color) {
        Button b = button(c, s, color);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        int p = dp(c, 6);
        b.setPadding(p, p, p, p);
        b.setMinHeight(dp(c, 44));
        b.setMinimumHeight(dp(c, 44));
        b.setMinWidth(dp(c, 48));
        b.setMinimumWidth(dp(c, 48));
        return b;
    }

    public static EditText edit(Context c, String value, String hint) {
        EditText e = new EditText(c);
        e.setText(value);
        e.setHint(hint);
        e.setSingleLine(true);
        e.setTextColor(TEXT);
        e.setHintTextColor(MUTED);
        e.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
        e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_WORDS);
        e.setBackground(roundStroke(PANEL_LIGHT, dp(c, 8), dp(c, 1), MUTED));
        int p = dp(c, 10);
        e.setPadding(p, p, p, p);
        return e;
    }

    public static LinearLayout vbox(Context c) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }

    public static LinearLayout hbox(Context c) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.HORIZONTAL);
        l.setGravity(Gravity.CENTER_VERTICAL);
        return l;
    }

    public static LinearLayout panel(Context c) {
        LinearLayout l = vbox(c);
        l.setBackground(round(PANEL, dp(c, 14)));
        int p = dp(c, 14);
        l.setPadding(p, p, p, p);
        return l;
    }

    public static LinearLayout.LayoutParams lp(int w, int h) {
        return new LinearLayout.LayoutParams(w, h);
    }

    public static LinearLayout.LayoutParams lpw(float weight) {
        return new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, weight);
    }

    public static LinearLayout.LayoutParams margins(LinearLayout.LayoutParams p, int l, int t, int r, int b) {
        p.setMargins(l, t, r, b);
        return p;
    }

    public static View spacer(Context c, int heightDp) {
        View v = new View(c);
        v.setLayoutParams(new LinearLayout.LayoutParams(1, dp(c, heightDp)));
        return v;
    }

    public static boolean isLight(int color) {
        double l = 0.299 * Color.red(color) + 0.587 * Color.green(color) + 0.114 * Color.blue(color);
        return l > 170;
    }

    public static int darker(int color) {
        return Color.rgb((int) (Color.red(color) * 0.75), (int) (Color.green(color) * 0.75), (int) (Color.blue(color) * 0.75));
    }
}
