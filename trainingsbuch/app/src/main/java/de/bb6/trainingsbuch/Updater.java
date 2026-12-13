package de.bb6.trainingsbuch;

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

import javax.net.ssl.HttpsURLConnection;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;

/** Fragt bei GitHub nach, ob es ein neueres Trainingsbuch gibt, und lädt es herunter (wie bei der Spielesammlung). */
public final class Updater {
    public static final String REPO = "kangoala/kindle-apps";
    public static final String RELEASE_TAG = "trainingsbuch-latest";
    public static final String APK_NAME = "Trainingsbuch.apk";
    public static final String RELEASE_PAGE = "https://github.com/" + REPO + "/releases/tag/" + RELEASE_TAG;
    private static final String DOWNLOAD = "https://github.com/" + REPO + "/releases/download/" + RELEASE_TAG + "/";

    public static final class Result {
        public boolean ok;
        public String error;
        public int code = -1;
        public String name;
        public long time;
    }

    private Updater() {
    }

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
            JSONObject v = new JSONObject(new String(get(DOWNLOAD + "version.json"), "UTF-8"));
            r.code = v.getInt("versionCode");
            r.name = v.optString("versionName", String.valueOf(r.code));
            r.ok = true;
        } catch (Exception e) {
            r.error = "GitHub ist nicht erreichbar. Ist das Tablet mit dem Internet verbunden? (" + e.getMessage() + ")";
        }
        return r;
    }

    /** Ergebnis der letzten Prüfung merken, damit die Startseite einen Hinweis zeigen kann. */
    public static void remember(Context c, Result r) {
        if (r.ok) {
            AutoExport.prefs(c).edit().putInt("updateCode", r.code).putString("updateName", r.name)
                    .putLong("updateZeit", r.time).apply();
        }
    }

    public static boolean shouldCheck(Context c) {
        return System.currentTimeMillis() - AutoExport.prefs(c).getLong("updateZeit", 0) > 12L * 3600 * 1000;
    }

    /** Bekannte neuere Version oder null. */
    public static String newerVersion(Context c) {
        int code = AutoExport.prefs(c).getInt("updateCode", -1);
        return code > BuildConfig.VERSION_CODE ? AutoExport.prefs(c).getString("updateName", String.valueOf(code)) : null;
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
            con.setRequestProperty("User-Agent", "Trainingsbuch-App");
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
