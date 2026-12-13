package de.bb6.budenbummel.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.View;

import de.bb6.budenbummel.game.Board;
import de.bb6.budenbummel.game.Game;

/** Zeichnet das Spielbrett mit allen Buden und Figuren. Figuren laufen Feld für Feld. */
public class BoardView extends View {

    public interface Listener {
        void onField(int field);
    }

    private Game game;
    private Listener listener;
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF r = new RectF();

    /** Angezeigte Position je Spieler (läuft der echten hinterher). */
    private int[] shown = new int[0];
    private long nextStep;
    private static final long STEP_MS = 170;

    public BoardView(Context c) {
        super(c);
        setContentDescription("Spielbrett");
    }

    public void setGame(Game g, Listener l) {
        boolean fresh = game == null || g == null || shown.length != g.players();
        game = g;
        listener = l;
        if (fresh && g != null) shown = g.pos.clone();
        invalidate();
    }

    /** Figuren sofort an ihre Plätze setzen (ohne Laufen). */
    public void jump() {
        if (game != null) shown = game.pos.clone();
        invalidate();
    }

    public boolean animating() {
        if (game == null) return false;
        for (int i = 0; i < shown.length; i++) if (shown[i] != game.pos[i]) return true;
        return false;
    }

    private float cellSize() {
        return Math.min(getWidth(), getHeight()) / 8f;
    }

    private float left() {
        return (getWidth() - cellSize() * 8) / 2f;
    }

    private float top() {
        return (getHeight() - cellSize() * 8) / 2f;
    }

    public float[] fieldCenter(int f) {
        int[] c = Board.cell(f);
        float s = cellSize();
        return new float[]{left() + (c[0] + 0.5f) * s, top() + (c[1] + 0.5f) * s};
    }

    @Override
    protected void onDraw(Canvas c) {
        if (game == null) return;
        float s = cellSize();
        float L = left(), T = top();

        // Hintergrund der Mitte: Marktplatz
        p.setStyle(Paint.Style.FILL);
        p.setColor(Color.parseColor("#BFE3B4"));
        r.set(L, T, L + 8 * s, T + 8 * s);
        c.drawRoundRect(r, s * 0.2f, s * 0.2f, p);
        p.setColor(Color.parseColor("#E9D7A8"));
        float m = s * 1.35f;
        r.set(L + m, T + m, L + 8 * s - m, T + 8 * s - m);
        c.drawRoundRect(r, s * 0.6f, s * 0.6f, p);

        drawCenter(c, L, T, s);

        for (int f = 0; f < Board.SIZE; f++) drawField(c, f, s);

        // Figuren
        boolean moving = stepAnimation();
        for (int i = 0; i < game.players(); i++) {
            int f = shown[i];
            int same = 0, idx = 0;
            for (int j = 0; j < game.players(); j++) {
                if (shown[j] == f) {
                    if (j < i) idx++;
                    same++;
                }
            }
            float[] ctr = fieldCenter(f);
            float tr = s * (same > 2 ? 0.17f : 0.21f);
            float ox = 0, oy = 0;
            if (same > 1) {
                double ang = Math.PI * 2 * idx / same - Math.PI / 2;
                ox = (float) Math.cos(ang) * s * 0.2f;
                oy = (float) Math.sin(ang) * s * 0.2f;
            }
            float x = ctr[0] + ox, y = ctr[1] + oy + s * 0.08f;
            p.setStyle(Paint.Style.FILL);
            p.setColor(Color.argb(90, 0, 0, 0));
            c.drawCircle(x + tr * 0.12f, y + tr * 0.15f, tr * 1.08f, p);
            p.setColor(Ui.PLAYER[i]);
            c.drawCircle(x, y, tr, p);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(tr * (i == game.current && game.phase != Game.OVER ? 0.28f : 0.14f));
            p.setColor(i == game.current && game.phase != Game.OVER ? Color.WHITE : Color.parseColor("#222222"));
            c.drawCircle(x, y, tr, p);
            p.setStyle(Paint.Style.FILL);
            p.setColor(Color.BLACK);
            p.setTextAlign(Paint.Align.CENTER);
            p.setTextSize(tr * 1.25f);
            c.drawText(Game.TOKEN[i % Game.TOKEN.length], x, y + tr * 0.43f, p);
        }
        if (moving) postInvalidateDelayed(STEP_MS / 2);
    }

    /** Bewegt die angezeigten Figuren ein Feld weiter, wenn es Zeit ist. */
    private boolean stepAnimation() {
        if (shown.length != game.players()) shown = game.pos.clone();
        boolean any = false;
        long now = SystemClock.uptimeMillis();
        for (int i = 0; i < shown.length; i++) {
            if (shown[i] == game.pos[i]) continue;
            any = true;
            int fwd = (game.pos[i] - shown[i] + Board.SIZE) % Board.SIZE;
            if (now >= nextStep) {
                if (fwd >= Board.SIZE - 3) shown[i] = (shown[i] - 1 + Board.SIZE) % Board.SIZE; // zurückgehen
                else shown[i] = (shown[i] + 1) % Board.SIZE;
                // Sprung zur Brunnenbank: nicht über das halbe Brett laufen
                if (game.pos[i] == Board.BENCH_FIELD && game.onBench[i] && fwd > 6) shown[i] = game.pos[i];
            }
        }
        if (any && now >= nextStep) {
            int far = 0;
            for (int i = 0; i < shown.length; i++) far = Math.max(far, (game.pos[i] - shown[i] + Board.SIZE) % Board.SIZE);
            nextStep = now + (far > 8 && far < Board.SIZE - 3 ? STEP_MS / 2 : STEP_MS);
        }
        return any;
    }

    private void drawCenter(Canvas c, float L, float T, float s) {
        float cx = L + 4 * s, cy = T + 4 * s;
        p.setStyle(Paint.Style.FILL);
        p.setTextAlign(Paint.Align.CENTER);
        p.setColor(Color.parseColor("#7A3E12"));
        p.setFakeBoldText(true);
        p.setTextSize(s * 0.62f);
        c.drawText("Budenbummel", cx, cy - s * 1.25f, p);
        p.setFakeBoldText(false);
        p.setTextSize(s * 0.28f);
        p.setColor(Color.parseColor("#5C3A1A"));
        c.drawText("Kauf Buden, kassiere Taler!", cx, cy - s * 0.85f, p);

        // Fundkiste
        r.set(cx - s * 2.2f, cy - s * 0.45f, cx - s * 0.2f, cy + s * 1.25f);
        p.setColor(Color.parseColor("#FFF4D6"));
        c.drawRoundRect(r, s * 0.2f, s * 0.2f, p);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(s * 0.04f);
        p.setColor(Color.parseColor("#B07A2A"));
        c.drawRoundRect(r, s * 0.2f, s * 0.2f, p);
        p.setStyle(Paint.Style.FILL);
        p.setTextSize(s * 0.55f);
        p.setColor(Color.BLACK);
        c.drawText("🎁", r.centerX(), r.top + s * 0.62f, p);
        p.setTextSize(s * 0.24f);
        p.setColor(Color.parseColor("#5C3A1A"));
        c.drawText("Fundkiste", r.centerX(), r.top + s * 0.95f, p);
        p.setFakeBoldText(true);
        p.setTextSize(s * 0.3f);
        c.drawText(Game.taler(game.pot), r.centerX(), r.top + s * 1.35f, p);
        p.setFakeBoldText(false);

        // Überraschungsstapel
        r.set(cx + s * 0.2f, cy - s * 0.45f, cx + s * 2.2f, cy + s * 1.25f);
        p.setColor(Color.parseColor("#7B5CC8"));
        c.drawRoundRect(r, s * 0.2f, s * 0.2f, p);
        p.setStyle(Paint.Style.STROKE);
        p.setColor(Color.WHITE);
        RectF in = new RectF(r.left + s * 0.1f, r.top + s * 0.1f, r.right - s * 0.1f, r.bottom - s * 0.1f);
        c.drawRoundRect(in, s * 0.15f, s * 0.15f, p);
        p.setStyle(Paint.Style.FILL);
        p.setTextSize(s * 0.6f);
        c.drawText("❓", r.centerX(), r.top + s * 0.8f, p);
        p.setTextSize(s * 0.24f);
        p.setColor(Color.WHITE);
        c.drawText("Überraschung", r.centerX(), r.top + s * 1.25f, p);

        // Würfel
        if (game.die > 0) {
            float ds = s * 0.8f;
            float dx = cx - ds / 2, dy = cy + s * 1.55f;
            DiceView.drawDie(c, p, dx, dy, ds, game.die);
        }
    }

    private void drawField(Canvas c, int f, float s) {
        int[] cell = Board.cell(f);
        float x = left() + cell[0] * s, y = top() + cell[1] * s;
        float g = s * 0.03f;
        r.set(x + g, y + g, x + s - g, y + s - g);
        int type = Board.TYPE[f];
        int bg;
        switch (type) {
            case Board.SURPRISE:
                bg = Color.parseColor("#E5DBFF");
                break;
            case Board.FEE:
                bg = Color.parseColor("#FFE0D0");
                break;
            case Board.STALL:
                bg = Color.parseColor("#FFF9EA");
                break;
            default:
                bg = Color.parseColor("#FFE9A8");
        }
        p.setStyle(Paint.Style.FILL);
        p.setColor(bg);
        c.drawRoundRect(r, s * 0.1f, s * 0.1f, p);

        int own = type == Board.STALL ? game.owner[f] : -1;
        if (type == Board.STALL) {
            // Farbband (Dach der Bude) – zur Brettmitte hin
            p.setColor(Color.parseColor(Board.GROUP_COLOR[Board.GROUP[f]]));
            float band = s * 0.22f;
            RectF b = new RectF(r);
            b.bottom = b.top + band;
            c.drawRoundRect(b, s * 0.08f, s * 0.08f, p);
            // Zacken wie bei einer Markise
            p.setColor(Color.argb(70, 255, 255, 255));
            for (int k = 0; k < 4; k++) {
                float zx = b.left + (k + 0.5f) * b.width() / 4f;
                c.drawCircle(zx, b.bottom, b.width() / 10f, p);
            }
        }

        // Rahmen
        p.setStyle(Paint.Style.STROKE);
        if (own >= 0) {
            p.setStrokeWidth(s * 0.07f);
            p.setColor(Ui.PLAYER[own]);
        } else {
            p.setStrokeWidth(s * 0.025f);
            p.setColor(Color.parseColor("#8A6A3A"));
        }
        c.drawRoundRect(r, s * 0.1f, s * 0.1f, p);

        // Auswahl-Leuchten
        if (game.phase == Game.CHOOSE && game.targets.contains(f)) {
            long t = SystemClock.uptimeMillis() % 1000;
            int a = 150 + (int) (100 * Math.abs(500 - t) / 500f);
            p.setStrokeWidth(s * 0.1f);
            p.setColor(Color.argb(a, 255, 201, 74));
            RectF gl = new RectF(r.left - g * 2, r.top - g * 2, r.right + g * 2, r.bottom + g * 2);
            c.drawRoundRect(gl, s * 0.12f, s * 0.12f, p);
            postInvalidateDelayed(60);
        }

        p.setStyle(Paint.Style.FILL);
        p.setTextAlign(Paint.Align.CENTER);
        p.setColor(Color.BLACK);
        float cx = r.centerX();
        if (type == Board.STALL) {
            p.setTextSize(s * 0.34f);
            c.drawText(Board.ICON[f], cx, r.top + s * 0.58f, p);
            p.setTextSize(s * 0.135f);
            p.setColor(Color.parseColor("#3A2A14"));
            c.drawText(Board.NAME[f], cx, r.top + s * 0.75f, p);
            p.setFakeBoldText(true);
            p.setTextSize(s * 0.15f);
            c.drawText(Game.taler(Board.price(f)), cx, r.top + s * 0.91f, p);
            p.setFakeBoldText(false);
            if (own >= 0) {
                // Besitzer-Fähnchen
                float fx = r.right - s * 0.17f, fy = r.top + s * 0.36f;
                p.setColor(Ui.PLAYER[own]);
                c.drawCircle(fx, fy, s * 0.13f, p);
                p.setColor(Color.BLACK);
                p.setTextSize(s * 0.17f);
                c.drawText(Game.TOKEN[own % Game.TOKEN.length], fx, fy + s * 0.06f, p);
            }
        } else {
            p.setTextSize(s * 0.4f);
            c.drawText(Board.ICON[f], cx, r.top + s * 0.5f, p);
            p.setTextSize(s * 0.135f);
            p.setColor(Color.parseColor("#3A2A14"));
            String label = Board.NAME[f];
            String sub = null;
            switch (type) {
                case Board.START:
                    sub = "+2 Taler";
                    break;
                case Board.FEE:
                    sub = "2 Taler";
                    break;
                case Board.GO_BENCH:
                    label = "Ab zur";
                    sub = "Brunnenbank";
                    break;
                case Board.SURPRISE:
                    label = "Über-";
                    sub = "raschung";
                    break;
                default:
                    break;
            }
            c.drawText(label, cx, r.top + s * 0.72f, p);
            if (sub != null) c.drawText(sub, cx, r.top + s * 0.88f, p);
        }
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        if (game == null) return false;
        if (e.getAction() == MotionEvent.ACTION_DOWN) return true;
        if (e.getAction() != MotionEvent.ACTION_UP) return false;
        float s = cellSize();
        int col = (int) Math.floor((e.getX() - left()) / s);
        int row = (int) Math.floor((e.getY() - top()) / s);
        for (int f = 0; f < Board.SIZE; f++) {
            int[] cell = Board.cell(f);
            if (cell[0] == col && cell[1] == row) {
                if (listener != null) listener.onField(f);
                return true;
            }
        }
        return true;
    }
}
