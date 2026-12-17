package de.bb6.spielesammlung;

import android.content.Context;
import android.os.Build;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.InetAddress;
import java.net.Socket;
import java.net.URL;
import java.util.HashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import javax.net.ssl.HttpsURLConnection;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;

/** Fragt bei GitHub nach, welche Versionen es gibt, und lädt die neue Sammlung herunter. */
public final class Updater {
    public static final String REPO = "kangoala/kindle-apps";
    public static final String RELEASE_TAG = "spielesammlung-latest";
    public static final String APK_NAME = "Spielesammlung.apk";
    public static final String RELEASE_PAGE = "https://github.com/" + REPO + "/releases/tag/" + RELEASE_TAG;
    private static final String DOWNLOAD = "https://github.com/" + REPO + "/releases/download/" + RELEASE_TAG + "/";
    private static final String RAW = "https://raw.githubusercontent.com/" + REPO + "/";

    /** Was GitHub über ein Spiel weiß. -1 = unbekannt. */
    public static final class Remote {
        public int sourceCode = -1, releaseCode = -1;
        public String sourceName, releaseName;
    }

    /** Ergebnis einer Prüfung. */
    public static final class Result {
        public boolean ok;
        public String error;
        public int collectionCode = -1;
        public String collectionName;
        public long time;
        public final Map<String, Remote> games = new HashMap<>();

        public String toJson() {
            try {
                JSONObject o = new JSONObject();
                o.put("ok", ok).put("error", error).put("cc", collectionCode).put("cn", collectionName).put("t", time);
                JSONObject g = new JSONObject();
                for (Map.Entry<String, Remote> e : games.entrySet()) {
                    Remote r = e.getValue();
                    g.put(e.getKey(), new JSONObject().put("sc", r.sourceCode).put("sn", r.sourceName)
                            .put("rc", r.releaseCode).put("rn", r.releaseName));
                }
                o.put("g", g);
                return o.toString();
            } catch (Exception e) {
                return null;
            }
        }

        public static Result fromJson(String s) {
            if (s == null) return null;
            try {
                JSONObject o = new JSONObject(s);
                Result r = new Result();
                r.ok = o.optBoolean("ok");
                r.error = o.optString("error", null);
                r.collectionCode = o.optInt("cc", -1);
                r.collectionName = o.optString("cn", null);
                r.time = o.optLong("t");
                JSONObject g = o.getJSONObject("g");
                for (java.util.Iterator<String> it = g.keys(); it.hasNext(); ) {
                    String k = it.next();
                    JSONObject x = g.getJSONObject(k);
                    Remote m = new Remote();
                    m.sourceCode = x.optInt("sc", -1);
                    m.sourceName = x.optString("sn", null);
                    m.releaseCode = x.optInt("rc", -1);
                    m.releaseName = x.optString("rn", null);
                    r.games.put(k, m);
                }
                return r;
            } catch (Exception e) {
                return null;
            }
        }
    }

    private Updater() {}

    public static File apkFile(Context c) {
        File dir = c.getExternalFilesDir(null);
        if (dir == null) dir = c.getFilesDir();
        return new File(dir, APK_NAME);
    }

    /** Läuft im Hintergrund. */
    public static Result check() {
        Result r = new Result();
        r.time = System.currentTimeMillis();
        try {
            JSONObject v = new JSONObject(new String(get(DOWNLOAD + "versions.json"), "UTF-8"));
            JSONObject s = v.getJSONObject("sammlung");
            r.collectionCode = s.getInt("versionCode");
            r.collectionName = s.getString("versionName");
            JSONObject games = v.getJSONObject("spiele");
            for (GameInfo g : GameCatalog.GAMES) {
                Remote m = new Remote();
                JSONObject x = games.optJSONObject(g.id);
                if (x != null) {
                    m.releaseCode = x.optInt("versionCode", -1);
                    m.releaseName = x.optString("versionName", null);
                }
                r.games.put(g.id, m);
            }
            r.ok = true;
        } catch (Exception e) {
            r.error = "GitHub ist nicht erreichbar. Gibt es Internet? Ist das Lager auf GitHub öffentlich?";
            return r;
        }
        // Zusätzlich: Stand des Spiele-Codes (zeigt, ob gerade eine neue Version entsteht)
        for (GameInfo g : GameCatalog.GAMES) {
            Remote m = r.games.get(g.id);
            String[] branches = g.branch.equals("main") ? new String[]{"main"} : new String[]{g.branch, "main"};
            for (String b : branches) {
                try {
                    String text = new String(get(RAW + b + "/" + g.id + "/app/build.gradle"), "UTF-8");
                    Matcher c = Pattern.compile("versionCode\\s+(\\d+)").matcher(text);
                    Matcher n = Pattern.compile("versionName\\s+['\"]([^'\"]+)").matcher(text);
                    if (c.find()) {
                        m.sourceCode = Integer.parseInt(c.group(1));
                        m.sourceName = n.find() ? n.group(1) : String.valueOf(m.sourceCode);
                        break;
                    }
                } catch (Exception ignored) {
                    // nächsten Branch versuchen
                }
            }
        }
        return r;
    }

    public interface Progress {
        void onProgress(int percent);
    }

    /** Lädt die neueste Sammlung herunter. Läuft im Hintergrund. */
    public static File download(Context c, Progress p) throws IOException {
        File f = apkFile(c);
        File tmp = new File(f.getPath() + ".teil");
        HttpURLConnection con = open(DOWNLOAD + APK_NAME);
        try {
            int total = con.getContentLength();
            InputStream in = con.getInputStream();
            OutputStream out = new FileOutputStream(tmp);
            byte[] buf = new byte[16384];
            int n, done = 0, last = -1;
            while ((n = in.read(buf)) > 0) {
                out.write(buf, 0, n);
                done += n;
                int pct = total > 0 ? (int) (100L * done / total) : -1;
                if (pct != last) p.onProgress(last = pct);
            }
            out.close();
            in.close();
        } finally {
            con.disconnect();
        }
        if (f.exists()) f.delete();
        if (!tmp.renameTo(f)) throw new IOException("Datei konnte nicht gespeichert werden");
        f.setReadable(true, false); // Android 4.4/6: Installer liest die Datei direkt
        return f;
    }

    private static byte[] get(String url) throws IOException {
        HttpURLConnection con = open(url);
        try {
            InputStream in = con.getInputStream();
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            return out.toByteArray();
        } finally {
            con.disconnect();
        }
    }

    private static HttpURLConnection open(String url) throws IOException {
        // GitHub leitet Downloads auf einen anderen Server um; das folgen wir selbst (max. 5×).
        for (int i = 0; i < 5; i++) {
            HttpURLConnection con = (HttpURLConnection) new URL(url).openConnection();
            if (con instanceof HttpsURLConnection && Build.VERSION.SDK_INT < 21) {
                ((HttpsURLConnection) con).setSSLSocketFactory(Tls12Factory.get());
            }
            con.setConnectTimeout(15000);
            con.setReadTimeout(30000);
            con.setInstanceFollowRedirects(false);
            con.setRequestProperty("User-Agent", "Spielesammlung-App");
            con.setRequestProperty("Cache-Control", "no-cache");
            int code = con.getResponseCode();
            if (code >= 300 && code < 400) {
                String loc = con.getHeaderField("Location");
                con.disconnect();
                if (loc == null) break;
                url = new URL(new URL(url), loc).toString();
                continue;
            }
            if (code != 200) {
                con.disconnect();
                throw new IOException("HTTP " + code);
            }
            return con;
        }
        throw new IOException("Zu viele Umleitungen");
    }

    /** Android 4.4 kann TLS 1.2, schaltet es aber nicht von selbst ein – GitHub verlangt es. */
    static final class Tls12Factory extends SSLSocketFactory {
        private static SSLSocketFactory instance;
        private final SSLSocketFactory base;

        static synchronized SSLSocketFactory get() throws IOException {
            if (instance == null) {
                try {
                    SSLContext ctx = SSLContext.getInstance("TLSv1.2");
                    ctx.init(null, null, null);
                    instance = new Tls12Factory(ctx.getSocketFactory());
                } catch (Exception e) {
                    throw new IOException(e);
                }
            }
            return instance;
        }

        Tls12Factory(SSLSocketFactory base) { this.base = base; }

        private Socket fix(Socket s) {
            if (s instanceof SSLSocket) ((SSLSocket) s).setEnabledProtocols(new String[]{"TLSv1.1", "TLSv1.2"});
            return s;
        }

        @Override public String[] getDefaultCipherSuites() { return base.getDefaultCipherSuites(); }
        @Override public String[] getSupportedCipherSuites() { return base.getSupportedCipherSuites(); }
        @Override public Socket createSocket(Socket s, String h, int p, boolean a) throws IOException { return fix(base.createSocket(s, h, p, a)); }
        @Override public Socket createSocket(String h, int p) throws IOException { return fix(base.createSocket(h, p)); }
        @Override public Socket createSocket(String h, int p, InetAddress l, int lp) throws IOException { return fix(base.createSocket(h, p, l, lp)); }
        @Override public Socket createSocket(InetAddress h, int p) throws IOException { return fix(base.createSocket(h, p)); }
        @Override public Socket createSocket(InetAddress h, int p, InetAddress l, int lp) throws IOException { return fix(base.createSocket(h, p, l, lp)); }
    }
}
