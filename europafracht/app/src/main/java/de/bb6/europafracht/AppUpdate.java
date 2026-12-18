package de.bb6.europafracht;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.ProgressDialog;
import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.Build;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;
import android.widget.Button;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileNotFoundException;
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

import de.bb6.europafracht.ui.Ui;

/** „Nach Update suchen“ (unter den Spielregeln): fragt GitHub nach der neuesten Version und installiert sie. */
public final class AppUpdate {
    private static final String REPO = "kangoala/kindle-apps";
    private static final String TAG = "europafracht-latest";
    private static final String APK = "EuropaFracht.apk";
    private static final String OWN_PACKAGE = "de.bb6.europafracht";
    private static final String AUTHORITY = "de.bb6.europafracht.update";
    private static final String DOWNLOAD = "https://github.com/" + REPO + "/releases/download/" + TAG + "/";
    public static final String PAGE = "https://github.com/" + REPO + "/releases/tag/" + TAG;

    private AppUpdate() {
    }

    /** Knopf für die Spielregeln-Seite. */
    public static Button button(final Activity a) {
        Button b = Ui.button(a, "🔄 Nach Update suchen  (installiert: " + versionName(a) + ")", Ui.PANEL_LIGHT);
        b.setOnClickListener(v -> check(a));
        return b;
    }

    public static void check(final Activity a) {
        if (!OWN_PACKAGE.equals(a.getPackageName())) {
            new AlertDialog.Builder(a).setTitle("Update")
                    .setMessage("Dieses Spiel ist Teil der Spielesammlung. Updates kommen dort über „Nach Updates suchen“.")
                    .setPositiveButton("OK", null).show();
            return;
        }
        @SuppressWarnings("deprecation")
        final ProgressDialog pd = ProgressDialog.show(a, "Bitte warten", "Frage bei GitHub nach …", true);
        new Thread(() -> {
            int code = -1;
            String name = null, error = null;
            try {
                JSONObject v = new JSONObject(new String(get(DOWNLOAD + "version.json"), "UTF-8"));
                code = v.getInt("versionCode");
                name = v.optString("versionName", String.valueOf(code));
            } catch (Exception e) {
                error = "GitHub ist nicht erreichbar. Ist das Tablet mit dem Internet verbunden?";
            }
            final int c = code;
            final String n = name, err = error;
            a.runOnUiThread(() -> {
                try {
                    pd.dismiss();
                } catch (Exception ignored) {
                }
                if (a.isFinishing()) return;
                if (err != null) {
                    new AlertDialog.Builder(a).setTitle("Update").setMessage(err).setPositiveButton("OK", null).show();
                } else if (c > versionCode(a)) {
                    new AlertDialog.Builder(a).setTitle("⬆ Neue Version " + n)
                            .setMessage("Installiert ist " + versionName(a) + ". Jetzt herunterladen und installieren? "
                                    + "Gespeicherte Spiele bleiben erhalten.")
                            .setPositiveButton("Jetzt installieren", (d, w) -> download(a))
                            .setNegativeButton("Später", null).show();
                } else {
                    new AlertDialog.Builder(a).setTitle("Alles aktuell")
                            .setMessage("Version " + versionName(a) + " ist die neueste.")
                            .setPositiveButton("OK", null).show();
                }
            });
        }, "Update-Pruefung").start();
    }

    @SuppressWarnings("deprecation")
    private static void download(final Activity a) {
        final ProgressDialog pd = new ProgressDialog(a);
        pd.setTitle("Lade die neue Version …");
        pd.setProgressStyle(ProgressDialog.STYLE_HORIZONTAL);
        pd.setMax(100);
        pd.setCancelable(false);
        pd.show();
        new Thread(() -> {
            try {
                File f = file(a);
                File tmp = new File(f.getPath() + ".teil");
                HttpURLConnection con = open(DOWNLOAD + APK);
                try {
                    int total = con.getContentLength(), done = 0, n;
                    InputStream in = con.getInputStream();
                    OutputStream out = new FileOutputStream(tmp);
                    byte[] buf = new byte[16384];
                    while ((n = in.read(buf)) > 0) {
                        out.write(buf, 0, n);
                        done += n;
                        final int pct = total > 0 ? (int) (100L * done / total) : 0;
                        a.runOnUiThread(() -> pd.setProgress(pct));
                    }
                    out.close();
                    in.close();
                } finally {
                    con.disconnect();
                }
                if (f.exists()) f.delete();
                if (!tmp.renameTo(f)) throw new IOException("Datei konnte nicht gespeichert werden");
                f.setReadable(true, false);
                a.runOnUiThread(() -> {
                    pd.dismiss();
                    install(a, f);
                });
            } catch (Exception e) {
                a.runOnUiThread(() -> {
                    pd.dismiss();
                    new AlertDialog.Builder(a).setTitle("Download hat nicht geklappt")
                            .setMessage("Bitte Internet prüfen und nochmal versuchen, oder die Datei hier laden:\n" + PAGE)
                            .setPositiveButton("Browser öffnen", (d, w) -> openPage(a))
                            .setNegativeButton("Schließen", null).show();
                });
            }
        }, "Update-Download").start();
    }

    private static void install(Activity a, File f) {
        if (Build.VERSION.SDK_INT >= 26 && !a.getPackageManager().canRequestPackageInstalls()) {
            new AlertDialog.Builder(a).setTitle("Einmal erlauben")
                    .setMessage("Android fragt jetzt, ob dieses Spiel Updates installieren darf. Bitte „Zulassen“ "
                            + "einschalten, zurückkommen und nochmal „Nach Update suchen“ tippen.")
                    .setPositiveButton("Weiter", (d, w) -> {
                        try {
                            a.startActivity(new Intent(android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                                    Uri.parse("package:" + a.getPackageName())));
                        } catch (Exception e) {
                            openPage(a);
                        }
                    }).setNegativeButton("Abbrechen", null).show();
            return;
        }
        Intent i;
        if (Build.VERSION.SDK_INT >= 24) {
            i = new Intent(Intent.ACTION_INSTALL_PACKAGE);
            i.setData(Uri.parse("content://" + AUTHORITY + "/" + APK));
            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        } else {
            i = new Intent(Intent.ACTION_VIEW);
            i.setDataAndType(Uri.fromFile(f), "application/vnd.android.package-archive");
        }
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            a.startActivity(i);
        } catch (Exception e) {
            openPage(a);
        }
    }

    private static void openPage(Activity a) {
        try {
            a.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(PAGE)));
        } catch (Exception ignored) {
        }
    }

    static File file(Context c) {
        File dir = c.getExternalFilesDir(null);
        if (dir == null) dir = c.getFilesDir();
        return new File(dir, APK);
    }

    @SuppressWarnings("deprecation")
    private static int versionCode(Context c) {
        try {
            return c.getPackageManager().getPackageInfo(c.getPackageName(), 0).versionCode;
        } catch (Exception e) {
            return 0;
        }
    }

    private static String versionName(Context c) {
        try {
            return c.getPackageManager().getPackageInfo(c.getPackageName(), 0).versionName;
        } catch (Exception e) {
            return "?";
        }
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
        for (int i = 0; i < 5; i++) {
            HttpURLConnection con = (HttpURLConnection) new URL(url).openConnection();
            if (con instanceof HttpsURLConnection && Build.VERSION.SDK_INT < 21) {
                ((HttpsURLConnection) con).setSSLSocketFactory(Tls12.get());
            }
            con.setConnectTimeout(15000);
            con.setReadTimeout(30000);
            con.setInstanceFollowRedirects(false);
            con.setRequestProperty("User-Agent", "BB6-Spiel");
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

    /** Android 4.4 kann TLS 1.2, schaltet es aber nicht von selbst ein. */
    static final class Tls12 extends SSLSocketFactory {
        private static SSLSocketFactory instance;
        private final SSLSocketFactory base;

        static synchronized SSLSocketFactory get() throws IOException {
            if (instance == null) {
                try {
                    SSLContext ctx = SSLContext.getInstance("TLSv1.2");
                    ctx.init(null, null, null);
                    instance = new Tls12(ctx.getSocketFactory());
                } catch (Exception e) {
                    throw new IOException(e);
                }
            }
            return instance;
        }

        Tls12(SSLSocketFactory base) {
            this.base = base;
        }

        private Socket fix(Socket s) {
            if (s instanceof SSLSocket) ((SSLSocket) s).setEnabledProtocols(new String[]{"TLSv1.1", "TLSv1.2"});
            return s;
        }

        @Override public String[] getDefaultCipherSuites() { return base.getDefaultCipherSuites(); }
        @Override public String[] getSupportedCipherSuites() { return base.getSupportedCipherSuites(); }
        @Override public Socket createSocket(Socket s, String h, int p, boolean x) throws IOException { return fix(base.createSocket(s, h, p, x)); }
        @Override public Socket createSocket(String h, int p) throws IOException { return fix(base.createSocket(h, p)); }
        @Override public Socket createSocket(String h, int p, InetAddress l, int lp) throws IOException { return fix(base.createSocket(h, p, l, lp)); }
        @Override public Socket createSocket(InetAddress h, int p) throws IOException { return fix(base.createSocket(h, p)); }
        @Override public Socket createSocket(InetAddress h, int p, InetAddress l, int lp) throws IOException { return fix(base.createSocket(h, p, l, lp)); }
    }

    /** Gibt die heruntergeladene Datei an den Paket-Installer weiter (ab Android 7). */
    public static final class Provider extends ContentProvider {
        @Override public boolean onCreate() { return true; }

        @Override public String getType(Uri uri) { return "application/vnd.android.package-archive"; }

        @Override
        public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
            return ParcelFileDescriptor.open(file(getContext()), ParcelFileDescriptor.MODE_READ_ONLY);
        }

        @Override
        public Cursor query(Uri uri, String[] projection, String selection, String[] args, String sort) {
            MatrixCursor c = new MatrixCursor(new String[]{OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE});
            c.addRow(new Object[]{APK, file(getContext()).length()});
            return c;
        }

        @Override public Uri insert(Uri uri, ContentValues values) { return null; }
        @Override public int delete(Uri uri, String s, String[] a) { return 0; }
        @Override public int update(Uri uri, ContentValues v, String s, String[] a) { return 0; }
    }
}
