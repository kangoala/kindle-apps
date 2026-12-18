package de.bb6.europafracht.ui;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.DashPathEffect;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.View;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import de.bb6.europafracht.R;
import de.bb6.europafracht.game.MapData;

/** Zeichnet die Europakarte mit Straßen, Feldern, Lkws und Auftrags-Markierungen. */
public class MapView extends View {

    public interface Listener {
        void onNodeTapped(int node);
    }

    private final MapData map = MapData.get();
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint halo = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint emoji = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float d;
    private float scale = 1, ox = 0, oy = 0;
    private Listener listener;

    // Zustand aus der Spielansicht
    private JSONObject view;
    private final Set<Integer> reach = new HashSet<>();
    private boolean canMove = false;
    private final List<int[]> markers = new ArrayList<>(); // {node, art(0=abholen,1=abliefern), contractId}
    private final Map<Integer, String> markerEmoji = new HashMap<>();
    private int hiFrom = -1, hiTo = -1;
    private String hiEmoji = "";

    // Animation des letzten Zuges
    private int animSeq = -1, animPid = -1;
    private int[] animPath;
    private long animStart;
    private static final long STEP_MS = 160;

    private static Bitmap reliefBmp;
    private static boolean reliefFailed;
    private boolean relief = true;
    private Paint rl, rh;
    private final Paint bmpPaint = new Paint(Paint.FILTER_BITMAP_FLAG);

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
                reliefBmp = BitmapFactory.decodeResource(getResources(), R.drawable.relief, o);
            } catch (Throwable t) {
                reliefBmp = null;
            }
            if (reliefBmp == null) reliefFailed = true;
        }
        return reliefBmp;
    }

    public MapView(Context c) {
        super(c);
        d = getResources().getDisplayMetrics().density;
        text.setTypeface(Typeface.DEFAULT_BOLD);
        text.setColor(Color.parseColor("#1E1E1E"));
        halo.setTypeface(Typeface.DEFAULT_BOLD);
        halo.setColor(Color.argb(210, 255, 255, 255));
        halo.setStyle(Paint.Style.STROKE);
        halo.setStrokeJoin(Paint.Join.ROUND);
        emoji.setTextAlign(Paint.Align.CENTER);
    }

    public void setListener(Listener l) {
        listener = l;
    }

    /**
     * @param v        Spielansicht
     * @param focusPid Spieler, dessen Aufträge eingezeichnet werden (-1 = keiner)
     * @param myMove   darf dieses Tablet gerade fahren?
     */
    public void setState(JSONObject v, int focusPid, boolean myMove) {
        view = v;
        reach.clear();
        canMove = myMove;
        JSONArray r = v.optJSONArray("reach");
        for (int i = 0; r != null && i < r.length(); i++) reach.add(r.optInt(i));
        markers.clear();
        markerEmoji.clear();
        JSONObject fp = player(focusPid);
        if (fp != null) {
            JSONArray cs = fp.optJSONArray("contracts");
            for (int i = 0; cs != null && i < cs.length(); i++) {
                JSONObject c = cs.optJSONObject(i);
                boolean loaded = c.optInt("state") == 2;
                markers.add(new int[]{loaded ? c.optInt("to") : c.optInt("from"), loaded ? 1 : 0, c.optInt("id")});
                markerEmoji.put(c.optInt("id"), c.optString("emoji"));
            }
        }
        JSONObject mv = v.optJSONObject("move");
        if (mv != null && mv.optInt("seq") != animSeq) {
            boolean first = animSeq == -1;
            animSeq = mv.optInt("seq");
            JSONArray p = mv.optJSONArray("path");
            if (!first && p != null && p.length() > 1) {
                animPid = mv.optInt("pid");
                animPath = new int[p.length()];
                for (int i = 0; i < p.length(); i++) animPath[i] = p.optInt(i);
                animStart = SystemClock.uptimeMillis();
            }
        }
        updateZoomTarget();
        invalidate();
    }

    /** Hebt eine Strecke hervor (z. B. angetippter Auftrag). from = -1 löscht. */
    public void highlight(int from, int to, String em) {
        hiFrom = from;
        hiTo = to;
        hiEmoji = em == null ? "" : em;
        invalidate();
    }

    private JSONObject player(int id) {
        if (view == null || id < 0) return null;
        JSONArray ps = view.optJSONArray("players");
        for (int i = 0; ps != null && i < ps.length(); i++) {
            if (ps.optJSONObject(i).optInt("id") == id) return ps.optJSONObject(i);
        }
        return null;
    }

    private float sx(float mx) {
        return ox + mx * scale;
    }

    private float sy(float my) {
        return oy + my * scale;
    }

    @Override
    protected void onSizeChanged(int w, int h, int ow, int oh) {
        baseScale = Math.min(w / map.width, h / map.height);
        baseOx = (w - map.width * baseScale) / 2;
        baseOy = (h - map.height * baseScale) / 2;
        scale = fromScale = toScale = baseScale;
        ox = fromOx = toOx = baseOx;
        oy = fromOy = toOy = baseOy;
        zoomKey = "";
        updateZoomTarget();
    }

    // ---------------------------------------------------------------- Zoom auf die erreichbaren Felder

    private float baseScale = 1, baseOx, baseOy;
    private float fromScale = 1, fromOx, fromOy, toScale = 1, toOx, toOy;
    private long zoomStart = 0;
    private static final long ZOOM_MS = 450;
    private boolean autoZoom = true;
    private String zoomKey = "";

    public void setAutoZoom(boolean on) {
        autoZoom = on;
        zoomKey = "";
        updateZoomTarget();
    }

    public boolean autoZoom() {
        return autoZoom;
    }

    /** Neues Ziel für den Bildausschnitt: beim Fahren so nah wie möglich an alle erreichbaren Felder. */
    private void updateZoomTarget() {
        int w = getWidth(), h = getHeight();
        if (w == 0 || h == 0) return;
        float ns = baseScale, nox = baseOx, noy = baseOy;
        String key = "full";
        if (autoZoom && canMove && !reach.isEmpty()) {
            float x0 = Float.MAX_VALUE, y0 = Float.MAX_VALUE, x1 = -Float.MAX_VALUE, y1 = -Float.MAX_VALUE;
            StringBuilder k = new StringBuilder("z");
            for (int n : reach) {
                x0 = Math.min(x0, map.x[n]);
                x1 = Math.max(x1, map.x[n]);
                y0 = Math.min(y0, map.y[n]);
                y1 = Math.max(y1, map.y[n]);
                k.append(',').append(n);
            }
            key = k.toString();
            float pad = 0.9f;
            x0 -= pad;
            x1 += pad;
            y0 -= pad;
            y1 += pad * 1.3f; // unten Platz für Auftrags-Markierungen
            float minW = 4.5f;
            if (x1 - x0 < minW) {
                float cx = (x0 + x1) / 2;
                x0 = cx - minW / 2;
                x1 = cx + minW / 2;
            }
            if (y1 - y0 < minW) {
                float cy = (y0 + y1) / 2;
                y0 = cy - minW / 2;
                y1 = cy + minW / 2;
            }
            ns = Math.min(w / (x1 - x0), h / (y1 - y0));
            ns = Math.max(baseScale, Math.min(ns, baseScale * 6));
            float cx = (x0 + x1) / 2, cy = (y0 + y1) / 2;
            nox = w / 2f - cx * ns;
            noy = h / 2f - cy * ns;
            // nicht über den Kartenrand hinaus schieben
            float mw = map.width * ns, mh = map.height * ns;
            nox = mw > w ? Math.max(w - mw, Math.min(0, nox)) : (w - mw) / 2;
            noy = mh > h ? Math.max(h - mh, Math.min(0, noy)) : (h - mh) / 2;
        }
        if (key.equals(zoomKey)) return;
        zoomKey = key;
        fromScale = scale;
        fromOx = ox;
        fromOy = oy;
        toScale = ns;
        toOx = nox;
        toOy = noy;
        zoomStart = SystemClock.uptimeMillis();
        invalidate();
    }

    /** Berechnet den aktuellen Ausschnitt (sanfter Übergang). Gibt true zurück, solange er sich noch bewegt. */
    private boolean stepZoom() {
        float t = (SystemClock.uptimeMillis() - zoomStart) / (float) ZOOM_MS;
        if (t >= 1) {
            scale = toScale;
            ox = toOx;
            oy = toOy;
            return false;
        }
        float e = t * t * (3 - 2 * t);
        // in Kartenkoordinaten des Bildmittelpunkts interpolieren, damit es ruhig wirkt
        scale = fromScale + (toScale - fromScale) * e;
        float w2 = getWidth() / 2f, h2 = getHeight() / 2f;
        float fcx = (w2 - fromOx) / fromScale, fcy = (h2 - fromOy) / fromScale;
        float tcx = (w2 - toOx) / toScale, tcy = (h2 - toOy) / toScale;
        float cx = fcx + (tcx - fcx) * e, cy = fcy + (tcy - fcy) * e;
        ox = w2 - cx * scale;
        oy = h2 - cy * scale;
        return true;
    }

    @Override
    protected void onDraw(Canvas c) {
        boolean zooming = stepZoom();
        Bitmap bg = relief ? reliefBitmap() : null;
        fill.setStyle(Paint.Style.FILL);
        if (bg != null) {
            c.drawColor(Color.rgb(140, 190, 222));
            c.drawBitmap(bg, null, new RectF(ox, oy, ox + map.width * scale, oy + map.height * scale), bmpPaint);
        } else {
            c.drawColor(Ui.SEA);
        }
        // Land (nur ohne Relief)
        for (double[] poly : bg != null ? new double[0][] : MapData.LAND) {
            Path p = new Path();
            for (int i = 0; i < poly.length; i += 2) {
                float x = sx(MapData.px(poly[i])), y = sy(MapData.py(poly[i + 1]));
                if (i == 0) p.moveTo(x, y);
                else p.lineTo(x, y);
            }
            p.close();
            fill.setColor(Ui.LAND);
            c.drawPath(p, fill);
            stroke.setStyle(Paint.Style.STROKE);
            stroke.setStrokeWidth(1.2f * d);
            stroke.setColor(Color.parseColor("#8FAE86"));
            stroke.setPathEffect(null);
            c.drawPath(p, stroke);
        }
        // Flüsse
        stroke.setStyle(Paint.Style.STROKE);
        stroke.setPathEffect(null);
        stroke.setStrokeCap(Paint.Cap.ROUND);
        stroke.setStrokeJoin(Paint.Join.ROUND);
        rl = new Paint(Paint.ANTI_ALIAS_FLAG);
        rl.setTextSize(12 * d);
        rl.setColor(Color.parseColor("#1F5E9E"));
        rl.setTypeface(Typeface.create(Typeface.DEFAULT, Typeface.BOLD_ITALIC));
        rh = new Paint(rl);
        rh.setStyle(Paint.Style.STROKE);
        rh.setStrokeWidth(3 * d);
        rh.setColor(Color.argb(190, 255, 255, 255));
        for (int r = 0; r < MapData.RIVER.length; r++) {
            double[] pts = MapData.RIVER[r];
            Path p = new Path();
            for (int i = 0; i < pts.length; i += 2) {
                float x = sx(MapData.px(pts[i])), y = sy(MapData.py(pts[i + 1]));
                if (i == 0) p.moveTo(x, y);
                else p.lineTo(x, y);
            }
            stroke.setColor(Color.argb(170, 255, 255, 255));
            stroke.setStrokeWidth(4.5f * d);
            c.drawPath(p, stroke);
            stroke.setColor(Color.parseColor("#2F7FD0"));
            stroke.setStrokeWidth(2.6f * d);
            c.drawPath(p, stroke);
        }

        // Straßen
        stroke.setStrokeCap(Paint.Cap.ROUND);
        for (int r = 0; r < map.roads.size(); r++) {
            int[] rd = map.roads.get(r);
            boolean ferry = map.roadFerry.get(r);
            stroke.setColor(ferry ? Color.parseColor("#2F6DB5") : Ui.ROAD);
            stroke.setStrokeWidth((ferry ? 2.2f : 3f) * d);
            stroke.setPathEffect(ferry ? new DashPathEffect(new float[]{6 * d, 4 * d}, 0) : null);
            Path p = new Path();
            p.moveTo(sx(map.x[rd[0]]), sy(map.y[rd[0]]));
            for (int i = 1; i < rd.length; i++) p.lineTo(sx(map.x[rd[i]]), sy(map.y[rd[i]]));
            c.drawPath(p, stroke);
        }
        stroke.setPathEffect(null);

        // hervorgehobene Strecke
        if (hiFrom >= 0 && hiTo >= 0) {
            int[] path = map.path(hiFrom, hiTo);
            stroke.setColor(Color.argb(200, 242, 177, 52));
            stroke.setStrokeWidth(7 * d);
            Path p = new Path();
            p.moveTo(sx(map.x[path[0]]), sy(map.y[path[0]]));
            for (int i = 1; i < path.length; i++) p.lineTo(sx(map.x[path[i]]), sy(map.y[path[i]]));
            c.drawPath(p, stroke);
        }

        // Felder
        float rField = 3.6f * d, rCity = 6.5f * d;
        for (int n = map.nodeCount - 1; n >= 0; n--) {
            float x = sx(map.x[n]), y = sy(map.y[n]);
            if (map.isCity(n)) {
                fill.setColor(Color.WHITE);
                c.drawCircle(x, y, rCity, fill);
                stroke.setColor(Color.parseColor("#B23A2B"));
                stroke.setStrokeWidth(2.6f * d);
                c.drawCircle(x, y, rCity, stroke);
            } else {
                fill.setColor(map.event[n] ? Color.parseColor("#F2A900") : Color.WHITE);
                if (map.ferry[n]) fill.setColor(Color.parseColor("#D6E9F7"));
                c.drawCircle(x, y, map.event[n] ? rField * 1.25f : rField, fill);
                stroke.setColor(Color.parseColor("#555555"));
                stroke.setStrokeWidth(1.2f * d);
                c.drawCircle(x, y, map.event[n] ? rField * 1.25f : rField, stroke);
            }
        }
        // Städtenamen
        float ts = 11.5f * d;
        text.setTextSize(ts);
        halo.setTextSize(ts);
        halo.setStrokeWidth(3 * d);
        for (int n = 0; n < MapData.CITY.length; n++) {
            float x = sx(map.x[n]) + rCity + 2 * d, y = sy(map.y[n]) - rCity * 0.4f;
            String name = MapData.CITY[n];
            boolean left = "Mailand".equals(name) || "Brüssel".equals(name) || "Lissabon".equals(name);
            if (left || x + text.measureText(name) > getWidth() - 2 * d) x = sx(map.x[n]) - rCity - 2 * d - text.measureText(name);
            c.drawText(name, x, y, halo);
            c.drawText(name, x, y, text);
        }

        // Flussnamen (über den Straßen)
        for (int r = 0; r < MapData.RIVER.length; r++) {
            float lx = sx(MapData.px(MapData.RIVER_LABEL[r][0])), ly = sy(MapData.py(MapData.RIVER_LABEL[r][1]));
            c.drawText(MapData.RIVER_NAME[r], lx, ly, rh);
            c.drawText(MapData.RIVER_NAME[r], lx, ly, rl);
        }

        // erreichbare Felder
        if (canMove) {
            stroke.setColor(Color.parseColor("#13A05A"));
            stroke.setStrokeWidth(3 * d);
            fill.setColor(Color.argb(90, 19, 160, 90));
            for (int n : reach) {
                float x = sx(map.x[n]), y = sy(map.y[n]);
                float r = map.isCity(n) ? rCity + 5 * d : rField + 5 * d;
                c.drawCircle(x, y, r, fill);
                c.drawCircle(x, y, r, stroke);
            }
        }

        // Auftrags-Markierungen
        emoji.setTextSize(15 * d);
        Map<Integer, Integer> stack = new HashMap<>();
        for (int[] m : markers) drawMarker(c, m[0], m[1] == 1, markerEmoji.get(m[2]), stack);
        if (hiFrom >= 0 && hiTo >= 0) {
            drawMarker(c, hiFrom, false, hiEmoji, stack);
            drawMarker(c, hiTo, true, hiEmoji, stack);
        }

        // Lkws
        boolean animating = false;
        if (view != null) {
            JSONArray ps = view.optJSONArray("players");
            Map<Integer, Integer> at = new HashMap<>();
            int cur = view.optInt("current", -1);
            for (int i = 0; ps != null && i < ps.length(); i++) {
                JSONObject p = ps.optJSONObject(i);
                int id = p.optInt("id");
                float x = sx(map.x[p.optInt("pos")]), y = sy(map.y[p.optInt("pos")]);
                if (animPath != null && id == animPid) {
                    float t = (SystemClock.uptimeMillis() - animStart) / (float) STEP_MS;
                    if (t < animPath.length - 1) {
                        int k = (int) t;
                        float f = t - k;
                        int a = animPath[k], b = animPath[k + 1];
                        x = sx(map.x[a] + (map.x[b] - map.x[a]) * f);
                        y = sy(map.y[a] + (map.y[b] - map.y[a]) * f);
                        animating = true;
                    } else {
                        animPath = null;
                    }
                }
                int pos = p.optInt("pos");
                int k = at.containsKey(pos) ? at.get(pos) : 0;
                at.put(pos, k + 1);
                drawTruck(c, x + k * 9 * d, y - k * 7 * d, Ui.playerColor(id), p.optString("name"), id == cur);
            }
        }
        if (animating || zooming) postInvalidateOnAnimation();
    }

    private void drawMarker(Canvas c, int node, boolean dest, String em, Map<Integer, Integer> stack) {
        int k = stack.containsKey(node) ? stack.get(node) : 0;
        stack.put(node, k + 1);
        float x = sx(map.x[node]) - 14 * d - k * 26 * d, y = sy(map.y[node]) + 16 * d;
        RectF r = new RectF(x - 12 * d, y - 12 * d, x + 12 * d, y + 12 * d);
        fill.setColor(dest ? Color.parseColor("#2E9E5B") : Color.parseColor("#F2B134"));
        c.drawRoundRect(r, 5 * d, 5 * d, fill);
        stroke.setColor(Color.parseColor("#1E1E1E"));
        stroke.setStrokeWidth(1.5f * d);
        c.drawRoundRect(r, 5 * d, 5 * d, stroke);
        if (em != null) c.drawText(em, x, y + 5.5f * d, emoji);
        // kleines Fähnchen für Ziel / Pfeil für Abholen
        text.setTextSize(10 * d);
        halo.setTextSize(10 * d);
        String tag = dest ? "Ziel" : "holen";
        float tw = text.measureText(tag);
        c.drawText(tag, x - tw / 2, y + 22 * d, halo);
        c.drawText(tag, x - tw / 2, y + 22 * d, text);
        text.setTextSize(11.5f * d);
        halo.setTextSize(11.5f * d);
    }

    private void drawTruck(Canvas c, float x, float y, int color, String name, boolean current) {
        float w = 26 * d, h = 14 * d;
        float left = x - w / 2, top = y - h - 6 * d;
        if (current) {
            fill.setColor(Color.argb(110, 255, 255, 255));
            c.drawCircle(x, y - h / 2 - 3 * d, 21 * d, fill);
        }
        // Auflieger
        fill.setColor(color);
        RectF box = new RectF(left, top, left + w * 0.68f, top + h);
        c.drawRoundRect(box, 2 * d, 2 * d, fill);
        // Führerhaus
        RectF cab = new RectF(left + w * 0.7f, top + h * 0.3f, left + w, top + h);
        fill.setColor(Ui.darker(color));
        c.drawRoundRect(cab, 2 * d, 2 * d, fill);
        fill.setColor(Color.parseColor("#BFE3F5"));
        c.drawRect(left + w * 0.76f, top + h * 0.38f, left + w * 0.95f, top + h * 0.62f, fill);
        stroke.setColor(Color.parseColor("#1E1E1E"));
        stroke.setStrokeWidth(1.4f * d);
        c.drawRoundRect(box, 2 * d, 2 * d, stroke);
        c.drawRoundRect(cab, 2 * d, 2 * d, stroke);
        fill.setColor(Color.parseColor("#1E1E1E"));
        c.drawCircle(left + w * 0.18f, top + h + 1 * d, 3 * d, fill);
        c.drawCircle(left + w * 0.5f, top + h + 1 * d, 3 * d, fill);
        c.drawCircle(left + w * 0.86f, top + h + 1 * d, 3 * d, fill);
        // Anfangsbuchstabe
        String plain = name.replace("🤖", "").trim();
        String ini = plain.isEmpty() ? "?" : plain.substring(0, Character.charCount(plain.codePointAt(0))).toUpperCase();
        text.setTextSize(10.5f * d);
        int old = text.getColor();
        text.setColor(Ui.isLight(color) ? Color.parseColor("#1E1E1E") : Color.WHITE);
        float tw = text.measureText(ini);
        c.drawText(ini, left + w * 0.34f - tw / 2, top + h * 0.78f, text);
        text.setColor(old);
        text.setTextSize(11.5f * d);
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        if (e.getAction() == MotionEvent.ACTION_DOWN) return canMove;
        if (e.getAction() != MotionEvent.ACTION_UP || !canMove || listener == null) return canMove;
        float best = 30 * d;
        int bestNode = -1;
        for (int n : reach) {
            float dx = sx(map.x[n]) - e.getX(), dy = sy(map.y[n]) - e.getY();
            float dist = (float) Math.sqrt(dx * dx + dy * dy);
            if (map.isCity(n)) dist -= 6 * d; // Städte etwas bevorzugen
            if (dist < best) {
                best = dist;
                bestNode = n;
            }
        }
        if (bestNode >= 0) listener.onNodeTapped(bestNode);
        return true;
    }
}
