package de.bb6.trainingsbuch.ui;

import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.text.InputType;
import android.util.TypedValue;
import android.view.Gravity;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Farben und kleine Helfer, damit alle Bildschirme gleich aussehen. */
public final class Ui {
    private Ui() {
    }

    public static final int BG = Color.parseColor("#14202E");
    public static final int PANEL = Color.parseColor("#1F3145");
    public static final int PANEL_LIGHT = Color.parseColor("#2C4560");
    public static final int TEXT = Color.parseColor("#F2F6FA");
    public static final int MUTED = Color.parseColor("#9FB3C8");
    public static final int ACCENT = Color.parseColor("#F28C28");
    public static final int GREEN = Color.parseColor("#3FA65A");
    public static final int RED = Color.parseColor("#E0504A");
    public static final int BLUE = Color.parseColor("#3A8DDE");
    public static final int YELLOW = Color.parseColor("#F2C230");
    public static final int GREY = Color.parseColor("#5B6B7B");

    public static int dp(Context c, float v) {
        return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, c.getResources().getDisplayMetrics()));
    }

    public static GradientDrawable round(int color, float radiusPx) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(radiusPx);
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
        b.setTextColor(color == YELLOW ? Color.parseColor("#1A1A1A") : Color.WHITE);
        float r = dp(c, 10);
        StateListDrawable sl = new StateListDrawable();
        sl.addState(new int[]{-android.R.attr.state_enabled}, round(GREY, r));
        sl.addState(new int[]{android.R.attr.state_pressed}, round(darker(color), r));
        sl.addState(new int[]{}, round(color, r));
        b.setBackground(sl);
        int ph = dp(c, 16), pv = dp(c, 10);
        b.setPadding(ph, pv, ph, pv);
        b.setMinHeight(dp(c, 52));
        b.setMinimumHeight(dp(c, 52));
        return b;
    }

    public static EditText edit(Context c, String value, String hint, boolean number) {
        EditText e = new EditText(c);
        e.setText(value);
        e.setHint(hint);
        e.setSingleLine(true);
        e.setTextColor(TEXT);
        e.setHintTextColor(MUTED);
        e.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
        e.setInputType(number ? InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL
                : InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        GradientDrawable g = round(PANEL_LIGHT, dp(c, 8));
        g.setStroke(dp(c, 1), MUTED);
        e.setBackground(g);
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

    public static LinearLayout.LayoutParams weight(float w) {
        return new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, w);
    }

    public static LinearLayout.LayoutParams fillWidth(Context c, int topMarginDp) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(c, topMarginDp);
        return lp;
    }

    public static int darker(int color) {
        float[] hsv = new float[3];
        Color.colorToHSV(color, hsv);
        hsv[2] *= 0.75f;
        return Color.HSVToColor(hsv);
    }
}
