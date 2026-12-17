package de.bb6.staedtereise.ui;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.view.GestureDetector;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.View;

import java.util.HashSet;
import java.util.Set;

import de.bb6.staedtereise.R;
import de.bb6.staedtereise.game.Board;

/** Die Deutschlandkarte mit Strecken, Städten und Figuren. Mit zwei Fingern zoomen, mit einem verschieben. */
public class BoardView extends View {

    public interface Listener {
        /** Ein auswählbares Feld (grün markiert oder Flughafen im Flugmodus) wurde angetippt. */
        void onNodeChosen(int node);

        /** Eine Stadt wurde angetippt, die gerade nicht auswählbar ist. */
        void onCityInfo(int city);
    }

    private static final int SEA = Color.parseColor("#9CC9E0");
    private static final int LAND = Color.parseColor("#EFE8CF");
    private static final int RIVER = Color.parseColor("#5A9BD0");
    private static final int ROAD = Color.parseColor("#8A7A5A");
    private static final int REACH = Color.parseColor("#22B14C");
    private static final int TARGET = Color.parseColor("#FFD400");

    private final Board b = Board.INSTANCE;
    private Listener listener;
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint label = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint halo = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path land = new Path();
    private final Path[] rivers;
    private final Path roads = new Path();
    private final Matrix m = new Matrix();
    private final float[] pt = new float[2];

    // Zoom
    private float zoom = 1f, ox, oy, base = 1f;
    private boolean placed = false;
    private final ScaleGestureDetector scaleDet;
    private final GestureDetector gestDet;

    // Spielzustand
    private int[] pawnPos = new int[0];
    private int[] pawnColor = new int[0];
    private int[] homes = new int[0];
    private int current = -1;
    private final Set<Integer> selectable = new HashSet<>();
    private boolean flyMode = false;
    private int[] targets = new int[0];
    private boolean[] visited = new boolean[0];
    private int targetColor = TARGET;

    // Bewegung
    private int animPid = -1;
    private int[] animPath;
    private boolean animFly;
    private long animStart;
    private int lastSeq = -1;

    public BoardView(Context c) {
        super(c);
        setLayerType(LAYER_TYPE_HARDWARE, null);
        float[] bd = b.border();
        land.moveTo(bd[0], bd[1]);
        for (int i = 2; i < bd.length; i += 2) land.lineTo(bd[i], bd[i + 1]);
        land.close();
        float[][] rv = b.rivers();
        rivers = new Path[rv.length];
        for (int r = 0; r < rv.length; r++) {
            rivers[r] = new Path();
            rivers[r].moveTo(rv[r][0], rv[r][1]);
            for (int i = 2; i < rv[r].length; i += 2) rivers[r].lineTo(rv[r][i], rv[r][i + 1]);
        }
        for (int[] l : b.links) {
            roads.moveTo(b.x[l[0]], b.y[l[0]]);
            roads.lineTo(b.x[l[1]], b.y[l[1]]);
        }
        label.setTypeface(Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD));
        label.setColor(Color.parseColor("#1B1B1B"));
        halo.setTypeface(label.getTypeface());
        halo.setColor(Color.argb(220, 255, 252, 240));
        halo.setStyle(Paint.Style.STROKE);
        halo.setStrokeJoin(Paint.Join.ROUND);
        stroke.setStyle(Paint.Style.STROKE);
        stroke.setStrokeCap(Paint.Cap.ROUND);
        stroke.setStrokeJoin(Paint.Join.ROUND);

        scaleDet = new ScaleGestureDetector(c, new ScaleGestureDetector.SimpleOnScaleGestureListener() {
            @Override
            public boolean onScale(ScaleGestureDetector d) {
                zoomAt(zoom * d.getScaleFactor(), d.getFocusX(), d.getFocusY());
                return true;
            }
        });
        gestDet = new GestureDetector(c, new GestureDetector.SimpleOnGestureListener() {
            @Override
            public boolean onDown(MotionEvent e) {
                return true;
            }

            @Override
            public boolean onScroll(MotionEvent e1, MotionEvent e2, float dx, float dy) {
                ox -= dx;
                oy -= dy;
                clamp();
                invalidate();
                return true;
            }

            @Override
            public boolean onDoubleTap(MotionEvent e) {
                zoomAt(zoom < 1.6f ? 2.2f : 1f, e.getX(), e.getY());
                return true;
            }

            @Override
            public boolean onSingleTapConfirmed(MotionEvent e) {
                tap(e.getX(), e.getY());
                return true;
            }
        });
        setContentDescription("Spielkarte");
    }

    // Hintergrund mit Höhenstufen (Relief)
    private static Bitmap reliefBmp;
    private static boolean reliefFailed;
    private boolean relief = true;
    private final Paint bmpPaint = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG);
    private final RectF mapRect = new RectF();

    public void setRelief(boolean on) {
        relief = on;
        invalidate();
    }

    public boolean relief() {
        return relief;
    }

    private Bitmap reliefBitmap() {
        if (reliefBmp == null && !reliefFailed) {
            try {
                BitmapFactory.Options o = new BitmapFactory.Options();
                o.inPreferredConfig = Bitmap.Config.RGB_565;
                o.inScaled = false;
                reliefBmp = BitmapFactory.decodeResource(getResources(), R.drawable.relief, o);
            } catch (Throwable t) {
                reliefBmp = null;
            }
            if (reliefBmp == null) reliefFailed = true;
        }
        mapRect.set(0, 0, b.width, b.height);
        return reliefBmp;
    }

    public void setListener(Listener l) {
        listener = l;
    }

    // ------------------------------------------------------------ Zustand setzen

    public void setPlayers(int[] pos, int[] colors, int[] homes, int current) {
        this.pawnPos = pos;
        this.pawnColor = colors;
        this.homes = homes;
        this.current = current;
        invalidate();
    }

    public void setSelectable(Set<Integer> nodes, boolean flyMode) {
        selectable.clear();
        if (nodes != null) selectable.addAll(nodes);
        this.flyMode = flyMode;
        invalidate();
    }

    /** Zielstädte, die hervorgehoben werden (die eigenen). */
    public void setTargets(int[] t, boolean[] v, int color) {
        targets = t != null ? t : new int[0];
        visited = v != null ? v : new boolean[0];
        targetColor = color;
        invalidate();
    }

    /** Startet die Bewegung einer Figur, falls sie neu ist. */
    public void animate(int seq, int pid, int[] path, boolean fly) {
        if (seq == lastSeq) return;
        boolean first = lastSeq < 0;
        lastSeq = seq;
        if (first || path == null || path.length < 2) return; // beim Öffnen nicht nachspielen
        animPid = pid;
        animPath = path;
        animFly = fly;
        animStart = System.currentTimeMillis();
        invalidate();
    }

    public boolean animating() {
        return animPath != null;
    }

    public void showWhole() {
        zoom = 1f;
        placed = false;
        invalidate();
    }

    public void zoomIn() {
        zoomAt(zoom * 1.5f, getWidth() / 2f, getHeight() / 2f);
    }

    public void zoomOut() {
        zoomAt(zoom / 1.5f, getWidth() / 2f, getHeight() / 2f);
    }

    /** Zoomt so, dass das Feld in der Mitte liegt (z. B. die eigene Figur). */
    public void centerOn(int node) {
        if (getWidth() == 0) return;
        if (zoom < 1.8f) zoom = 1.8f;
        ox = getWidth() / 2f - b.x[node] * base * zoom;
        oy = getHeight() / 2f - b.y[node] * base * zoom;
        clamp();
        invalidate();
    }

    // ------------------------------------------------------------ Zoom

    private void place() {
        base = Math.min(getWidth() / b.width, getHeight() / b.height);
        if (!placed) {
            ox = (getWidth() - b.width * base * zoom) / 2f;
            oy = (getHeight() - b.height * base * zoom) / 2f;
            placed = true;
        }
        clamp();
    }

    private void zoomAt(float nz, float fx, float fy) {
        nz = Math.max(1f, Math.min(4f, nz));
        float mx = (fx - ox) / (base * zoom), my = (fy - oy) / (base * zoom);
        zoom = nz;
        ox = fx - mx * base * zoom;
        oy = fy - my * base * zoom;
        clamp();
        invalidate();
    }

    private void clamp() {
        float w = b.width * base * zoom, h = b.height * base * zoom;
        if (w <= getWidth()) ox = (getWidth() - w) / 2f;
        else ox = Math.max(getWidth() - w, Math.min(0, ox));
        if (h <= getHeight()) oy = (getHeight() - h) / 2f;
        else oy = Math.max(getHeight() - h, Math.min(0, oy));
    }

    private float sx(float x) {
        return x * base * zoom + ox;
    }

    private float sy(float y) {
        return y * base * zoom + oy;
    }

    @Override
    protected void onSizeChanged(int w, int h, int ow, int oh) {
        placed = false;
        place();
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        scaleDet.onTouchEvent(e);
        if (!scaleDet.isInProgress()) gestDet.onTouchEvent(e);
        return true;
    }

    private void tap(float x, float y) {
        if (listener == null) return;
        float max = getResources().getDisplayMetrics().density * 34;
        int best = -1;
        float bd = max * max;
        for (int n : selectable) {
            float dx = sx(b.x[n]) - x, dy = sy(b.y[n]) - y, d = dx * dx + dy * dy;
            if (d < bd) {
                bd = d;
                best = n;
            }
        }
        if (best >= 0) {
            listener.onNodeChosen(best);
            return;
        }
        float maxC = getResources().getDisplayMetrics().density * 22;
        bd = maxC * maxC;
        for (int c = 0; c < b.cityCount; c++) {
            float dx = sx(b.x[c]) - x, dy = sy(b.y[c]) - y, d = dx * dx + dy * dy;
            if (d < bd) {
                bd = d;
                best = c;
            }
        }
        if (best >= 0) listener.onCityInfo(best);
    }

    // ------------------------------------------------------------ Zeichnen

    @Override
    protected void onDraw(Canvas c) {
        place();
        long now = System.currentTimeMillis();
        boolean again = false;
        // Größen: 1150 px Kartenhöhe = Maßstab 1, beim Zoomen wachsen Punkte und Schrift etwas mit
        float u = b.height * base / 1150f * (1f + (zoom - 1f) * 0.45f);
        float mapScale = base * zoom;

        c.drawColor(SEA);
        c.save();
        m.reset();
        m.setScale(mapScale, mapScale);
        m.postTranslate(ox, oy);
        c.concat(m);
        fill.setStyle(Paint.Style.FILL);
        Bitmap bg = relief ? reliefBitmap() : null;
        if (bg != null) {
            c.drawBitmap(bg, null, mapRect, bmpPaint);
            stroke.setColor(Color.argb(200, 255, 255, 255));
            stroke.setStrokeWidth(5f * u / mapScale);
            c.drawPath(land, stroke);
            stroke.setColor(Color.parseColor("#5A5048"));
            stroke.setStrokeWidth(1.8f * u / mapScale);
            c.drawPath(land, stroke);
        } else {
            fill.setColor(LAND);
            c.drawPath(land, fill);
            stroke.setColor(Color.parseColor("#7C7C70"));
            stroke.setStrokeWidth(1.6f * u / mapScale);
            c.drawPath(land, stroke);
        }
        stroke.setColor(RIVER);
        stroke.setStrokeWidth(3.2f * u / mapScale);
        for (Path r : rivers) c.drawPath(r, stroke);
        if (bg != null) {
            stroke.setColor(Color.argb(150, 255, 250, 235));
            stroke.setStrokeWidth(5.6f * u / mapScale);
            c.drawPath(roads, stroke);
            stroke.setColor(Color.parseColor("#4A3A28"));
        } else {
            stroke.setColor(ROAD);
        }
        stroke.setStrokeWidth(3.4f * u / mapScale);
        c.drawPath(roads, stroke);
        c.restore();

        float pulse = (float) (0.5 + 0.5 * Math.sin(now / 180.0));

        // Zwischenfelder
        float dotR = 6f * u;
        stroke.setStrokeWidth(1.6f * u);
        for (int n = b.cityCount; n < b.nodeCount; n++) {
            float x = sx(b.x[n]), y = sy(b.y[n]);
            if (x < -20 || y < -20 || x > getWidth() + 20 || y > getHeight() + 20) continue;
            fill.setColor(Color.WHITE);
            c.drawCircle(x, y, dotR, fill);
            stroke.setColor(Color.parseColor("#55554A"));
            c.drawCircle(x, y, dotR, stroke);
        }

        // Auswahl (grün blinkend)
        if (!selectable.isEmpty() && animPath == null) {
            for (int n : selectable) {
                float x = sx(b.x[n]), y = sy(b.y[n]);
                float r = (b.isCity(n) ? 17f : 11f) * u + pulse * 5f * u;
                fill.setColor(flyMode ? Color.argb(170, 58, 143, 214) : Color.argb(170, 34, 177, 76));
                c.drawCircle(x, y, r, fill);
            }
            again = true;
        }

        // Städte
        float cityR = 11f * u;
        for (int i = 0; i < b.cityCount; i++) {
            float x = sx(b.x[i]), y = sy(b.y[i]);
            fill.setColor(Ui.REGION[b.region(i)]);
            c.drawCircle(x, y, cityR, fill);
            stroke.setColor(Color.parseColor("#222222"));
            stroke.setStrokeWidth(2f * u);
            c.drawCircle(x, y, cityR, stroke);
            if (b.airport[i]) {
                label.setTextSize(13f * u);
                label.setColor(Color.WHITE);
                label.setTextAlign(Paint.Align.CENTER);
                c.drawText("✈", x, y + 4.6f * u, label);
                label.setTextAlign(Paint.Align.LEFT);
                label.setColor(Color.parseColor("#1B1B1B"));
            }
        }

        // Eigene Ziele
        for (int k = 0; k < targets.length; k++) {
            int t = targets[k];
            float x = sx(b.x[t]), y = sy(b.y[t]);
            if (k < visited.length && visited[k]) {
                stroke.setColor(Color.parseColor("#1E7F3A"));
                stroke.setStrokeWidth(4f * u);
                c.drawCircle(x, y, cityR + 4f * u, stroke);
                stroke.setColor(Color.WHITE);
                stroke.setStrokeWidth(3f * u);
                Path ck = new Path();
                ck.moveTo(x - 5f * u, y);
                ck.lineTo(x - 1.5f * u, y + 4f * u);
                ck.lineTo(x + 6f * u, y - 5f * u);
                c.drawPath(ck, stroke);
            } else {
                stroke.setColor(Color.parseColor("#222222"));
                stroke.setStrokeWidth(8f * u);
                c.drawCircle(x, y, cityR + 5f * u, stroke);
                stroke.setColor(targetColor);
                stroke.setStrokeWidth(5f * u);
                c.drawCircle(x, y, cityR + 5f * u, stroke);
            }
        }

        // Heimatstädte: kleines Haus in Spielerfarbe
        for (int p = 0; p < homes.length; p++) {
            int h = homes[p];
            float x = sx(b.x[h]) - cityR * 1.15f, y = sy(b.y[h]) - cityR * 1.15f;
            drawHouse(c, x, y, 8f * u, pawnColor[p]);
        }

        // Namen
        label.setTextSize(19f * u);
        halo.setTextSize(19f * u);
        halo.setStrokeWidth(4f * u);
        for (int i = 0; i < b.cityCount; i++) {
            String name = b.name(i);
            float w = label.measureText(name), h = 19f * u, g = cityR + 2f * u;
            int side = b.label(i);
            float[] dx = {g, -g - w, -w / 2, -w / 2, g * 0.7f, g * 0.7f, -g * 0.7f - w, -g * 0.7f - w};
            float[] dy = {-h / 2, -h / 2, -g - h, g, -g * 0.7f - h, g * 0.7f, -g * 0.7f - h, g * 0.7f};
            float x = sx(b.x[i]) + dx[side], y = sy(b.y[i]) + dy[side] + h * 0.8f;
            c.drawText(name, x, y, halo);
            c.drawText(name, x, y, label);
        }

        // Figuren
        for (int p = 0; p < pawnPos.length; p++) {
            float x, y;
            if (p == animPid && animPath != null) {
                float[] xy = animPoint(now);
                if (xy == null) {
                    animPath = null;
                    animPid = -1;
                    x = sx(b.x[pawnPos[p]]);
                    y = sy(b.y[pawnPos[p]]);
                } else {
                    x = xy[0];
                    y = xy[1];
                    again = true;
                }
            } else {
                x = sx(b.x[pawnPos[p]]);
                y = sy(b.y[pawnPos[p]]);
            }
            // mehrere Figuren auf einem Feld nebeneinander
            int same = 0, idx = 0;
            for (int q = 0; q < pawnPos.length; q++) {
                if (pawnPos[q] == pawnPos[p] && !(q == animPid && animPath != null)) {
                    if (q < p) idx++;
                    same++;
                }
            }
            if (!(p == animPid && animPath != null) && same > 1) x += (idx - (same - 1) / 2f) * 13f * u;
            drawPawn(c, x, y, u, pawnColor[p], p == current, pulse);
            if (p == current) again = true;
        }
        if (animFly && animPath != null && animPid >= 0) {
            float[] xy = animPoint(now);
            if (xy != null) {
                label.setTextSize(30f * u);
                label.setTextAlign(Paint.Align.CENTER);
                c.drawText("✈", xy[0], xy[1] - 34f * u, label);
                label.setTextAlign(Paint.Align.LEFT);
            }
        }
        if (again) postInvalidateDelayed(40);
    }

    /** Aktuelle Position der laufenden Bewegung, oder null wenn fertig. */
    private float[] animPoint(long now) {
        if (animPath == null) return null;
        float t = now - animStart;
        if (animFly) {
            float d = 1300f;
            if (t >= d) return null;
            float f = t / d;
            f = f * f * (3 - 2 * f);
            int a = animPath[0], z = animPath[animPath.length - 1];
            float x = b.x[a] + (b.x[z] - b.x[a]) * f, y = b.y[a] + (b.y[z] - b.y[a]) * f;
            return new float[]{sx(x), sy(y) - (float) Math.sin(f * Math.PI) * 40f};
        }
        float per = 230f;
        int seg = (int) (t / per);
        if (seg >= animPath.length - 1) return null;
        float f = (t - seg * per) / per;
        int a = animPath[seg], z = animPath[seg + 1];
        float x = b.x[a] + (b.x[z] - b.x[a]) * f, y = b.y[a] + (b.y[z] - b.y[a]) * f;
        return new float[]{sx(x), sy(y) - (float) Math.sin(f * Math.PI) * 10f};
    }

    private void drawPawn(Canvas c, float x, float y, float u, int color, boolean cur, float pulse) {
        float s = 1.5f * u;
        if (cur) {
            fill.setColor(Color.argb((int) (90 + 90 * pulse), 255, 255, 255));
            c.drawCircle(x, y - 10 * s, 13 * s, fill);
        }
        Path body = new Path();
        body.moveTo(x - 7 * s, y + 2 * s);
        body.quadTo(x - 6 * s, y - 8 * s, x - 2.5f * s, y - 12 * s);
        body.lineTo(x + 2.5f * s, y - 12 * s);
        body.quadTo(x + 6 * s, y - 8 * s, x + 7 * s, y + 2 * s);
        body.close();
        fill.setColor(color);
        c.drawPath(body, fill);
        c.drawCircle(x, y - 15 * s, 4.6f * s, fill);
        int edge = Ui.isLight(color) ? Color.parseColor("#222222") : Color.WHITE;
        stroke.setColor(edge);
        stroke.setStrokeWidth(1.6f * s);
        c.drawPath(body, stroke);
        c.drawCircle(x, y - 15 * s, 4.6f * s, stroke);
    }

    private void drawHouse(Canvas c, float x, float y, float r, int color) {
        Path h = new Path();
        h.moveTo(x - r, y - r * 0.1f);
        h.lineTo(x, y - r);
        h.lineTo(x + r, y - r * 0.1f);
        h.lineTo(x + r * 0.75f, y - r * 0.1f);
        h.lineTo(x + r * 0.75f, y + r * 0.8f);
        h.lineTo(x - r * 0.75f, y + r * 0.8f);
        h.lineTo(x - r * 0.75f, y - r * 0.1f);
        h.close();
        fill.setColor(color);
        c.drawPath(h, fill);
        stroke.setColor(Ui.isLight(color) ? Color.parseColor("#222222") : Color.WHITE);
        stroke.setStrokeWidth(r * 0.22f);
        c.drawPath(h, stroke);
    }
}
