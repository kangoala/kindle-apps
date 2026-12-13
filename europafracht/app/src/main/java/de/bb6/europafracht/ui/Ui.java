package de.bb6.europafracht.ui;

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

    public static final int BG = Color.parseColor("#14231F");
    public static final int PANEL = Color.parseColor("#1F3530");
    public static final int PANEL_LIGHT = Color.parseColor("#2C4A43");
    public static final int GOLD = Color.parseColor("#F2B134");
    public static final int TEXT = Color.parseColor("#F4F6FA");
    public static final int MUTED = Color.parseColor("#A9B4CC");
    public static final int UP = Color.parseColor("#3DDC84");
    public static final int DOWN = Color.parseColor("#FF5A5F");
    public static final int RISK = Color.parseColor("#D7263D");

    public static final int ROAD = Color.parseColor("#6B6B6B");
    public static final int SEA = Color.parseColor("#9CC9E6");
    public static final int LAND = Color.parseColor("#E9E0BD");

    public static final int[] PLAYER = {
            Color.parseColor("#E4572E"), // rot
            Color.parseColor("#3A7BD5"), // blau
            Color.parseColor("#2E9E5B"), // grün
            Color.parseColor("#F2C14E"), // gelb
            Color.parseColor("#9B5DE5"), // lila
            Color.parseColor("#17BEBB"), // türkis
    };

    public static int playerColor(int id) {
        return PLAYER[((id % PLAYER.length) + PLAYER.length) % PLAYER.length];
    }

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

    public static String money(int v) {
        // Tausenderpunkte wie in Deutschland üblich
        String s = String.valueOf(Math.abs(v));
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            if (i > 0 && (s.length() - i) % 3 == 0) b.append('.');
            b.append(s.charAt(i));
        }
        return (v < 0 ? "−" : "") + b + " €";
    }
}
