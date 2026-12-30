package de.bb6.kegeln.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.view.View;

import de.bb6.kegeln.game.Rules;
import de.bb6.kegeln.game.TurnRules;

/** Zeichnet Sarg, Tannenbaum oder Bingo-Karte einer Seite. */
public class SideView extends View {
    private final Rules r;
    private final int s;
    private final float d;
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);

    public SideView(Context c, Rules r, Rules.Side side) {
        super(c);
        this.r = r;
        s = side.index;
        d = Ui.dp(c, 100) / 100f;
        p.setTextAlign(Paint.Align.CENTER);
        p.setTypeface(Typeface.DEFAULT_BOLD);
    }

    public static boolean has(Rules r) {
        return r instanceof TurnRules.Coffin || r instanceof TurnRules.Tree || r instanceof TurnRules.Bingo;
    }

    private int treeRows() {
        return ((TurnRules.Tree) r).cells.length > 15 ? 6 : 5;
    }

    @Override
    protected void onMeasure(int w, int h) {
        float ww = 60, hh = 84;
        if (r instanceof TurnRules.Tree) {
            ww = treeRows() * 25;
            hh = treeRows() * 23 + 10;
        } else if (r instanceof TurnRules.Bingo) {
            ww = hh = 96;
        }
        setMeasuredDimension(Math.round(ww * d), Math.round(hh * d));
    }

    @Override
    protected void onDraw(Canvas c) {
        c.scale(d, d);
        if (r instanceof TurnRules.Coffin) coffin(c, (TurnRules.Coffin) r);
        else if (r instanceof TurnRules.Tree) tree(c, (TurnRules.Tree) r);
        else if (r instanceof TurnRules.Bingo) bingo(c, (TurnRules.Bingo) r);
    }

    /** Sechs Striche Umriss, dann das Kreuz; bei 4 Strichen ein einfacher Kasten. Noch fehlende Striche sind blass. */
    private void coffin(Canvas c, TurnRules.Coffin k) {
        float[][] six = {{20, 80, 40, 80}, {40, 80, 54, 26}, {54, 26, 42, 4}, {42, 4, 18, 4}, {18, 4, 6, 26}, {6, 26, 20, 80}, {30, 14, 30, 60}, {20, 28, 40, 28}};
        float[][] four = {{12, 80, 48, 80}, {48, 80, 48, 4}, {48, 4, 12, 4}, {12, 4, 12, 80}};
        float[][] l = k.max == 4 ? four : six;
        p.setStrokeCap(Paint.Cap.ROUND);
        for (int i = k.max - 1; i >= 0; i--) {
            boolean on = i < k.strokes[s];
            p.setStrokeWidth(on ? 5 : 2);
            p.setColor(on ? Ui.RED : Ui.PANEL_LIGHT);
            c.drawLine(l[i][0], l[i][1], l[i][2], l[i][3], p);
        }
    }

    private void tree(Canvas c, TurnRules.Tree t) {
        int rows = treeRows(), i = 0;
        float mid = rows * 12.5f;
        p.setColor(Color.parseColor("#7A5230"));
        c.drawRect(mid - 6, rows * 23, mid + 6, rows * 23 + 10, p);
        for (int row = 0; row < rows; row++) {
            for (int k = 0; k <= row; k++, i++) {
                boolean gone = t.gone[s][i];
                float x = mid + (k - row / 2f) * 25, y = row * 23 + 12;
                p.setColor(gone ? Ui.PANEL_LIGHT : Ui.GREEN);
                c.drawCircle(x, y, 11, p);
                p.setColor(gone ? Ui.MUTED : Color.WHITE);
                p.setTextSize(15);
                c.drawText("" + t.cells[i], x, y + 5.5f, p);
                if (gone) {
                    p.setStrokeWidth(2);
                    c.drawLine(x - 8, y + 8, x + 8, y - 8, p);
                }
            }
        }
    }

    private void bingo(Canvas c, TurnRules.Bingo b) {
        for (int i = 0; i < 9; i++) {
            float x = i % 3 * 32, y = i / 3 * 32;
            boolean on = b.marked[s][i];
            p.setColor(on ? Ui.GREEN : Ui.PANEL_LIGHT);
            c.drawRect(x + 1, y + 1, x + 31, y + 31, p);
            p.setColor(on ? Color.WHITE : Ui.TEXT);
            p.setTextSize(19);
            c.drawText("" + b.card[s][i], x + 16, y + 23, p);
        }
    }
}
