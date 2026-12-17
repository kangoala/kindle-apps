package de.bb6.trainingsbuch;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Base64;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.Charset;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Abgleich mit einem Netzwerkspeicher über WebDAV (z. B. WD My Cloud im Heimnetz).
 * <p>
 * Im eingestellten Ordner liegen:
 * <ul>
 * <li>{@code trainingsbuch-index.json}: welche Trainings es gibt (mit Änderungszeit), gelöschte Trainings,
 * Teilnehmer und Programme</li>
 * <li>{@code tb-<id>.json}: je Training eine Datei</li>
 * </ul>
 * Es werden nur GET und PUT benutzt, das klappt mit jedem WebDAV-Server.
 */
public final class Sync {
    private Sync() {
    }

    /** Ein Speicherort, an dem Dateien gelesen und geschrieben werden. */
    interface Remote {
        /** null, wenn die Datei nicht existiert. */
        byte[] get(String name) throws IOException;

        void put(String name, byte[] data) throws IOException;
    }

    static Remote open(Context c) throws IOException {
        String u = url(c);
        if (SmbStore.isSmb(u)) {
            if (android.os.Build.VERSION.SDK_INT < 24) throw new IOException("Windows-Freigaben gehen erst ab Android 7.");
            return new SmbStore(u, user(c), pass(c));
        }
        return new Dav(u, user(c), pass(c));
    }

    public static boolean isSmb(Context c) {
        return SmbStore.isSmb(url(c));
    }

    private static final Charset UTF8 = Charset.forName("UTF-8");
    private static final String INDEX = "trainingsbuch-index.json";

    public static final class Result {
        public boolean ok;
        public String error;
        public int up, down, deleted;
        public boolean settingsUp, settingsDown;

        public String text() {
            if (!ok) return error;
            StringBuilder sb = new StringBuilder();
            sb.append(down).append(down == 1 ? " Training geholt, " : " Trainings geholt, ").append(up).append(" hochgeladen");
            if (deleted > 0) sb.append(", ").append(deleted).append(" gelöscht");
            if (settingsDown) sb.append(", Teilnehmer/Programme übernommen");
            if (settingsUp) sb.append(", Teilnehmer/Programme hochgeladen");
            return sb.toString();
        }
    }

    // ---------- Einstellungen ----------

    private static SharedPreferences prefs(Context c) {
        return AutoExport.prefs(c);
    }

    public static String url(Context c) {
        return prefs(c).getString("davUrl", "");
    }

    public static String user(Context c) {
        return prefs(c).getString("davUser", "");
    }

    static String pass(Context c) {
        return prefs(c).getString("davPass", "");
    }

    public static boolean configured(Context c) {
        return !url(c).isEmpty();
    }

    public static void configure(Context c, String url, String user, String pass) {
        url = url.trim();
        if (SmbStore.isSmb(url)) {
            url = SmbStore.toSmbUrl(url);
        } else {
            if (!url.isEmpty() && !url.matches("(?i)https?://.*")) url = "http://" + url;
            if (!url.isEmpty() && !url.endsWith("/")) url += "/";
        }
        prefs(c).edit().putString("davUrl", url).putString("davUser", user.trim()).putString("davPass", pass).apply();
    }

    public static String lastText(Context c) {
        return prefs(c).getString("davLetzter", "");
    }

    public static long lastTime(Context c) {
        return prefs(c).getLong("davZeit", 0);
    }

    // ---------- gelöschte Trainings merken ----------

    static synchronized void markDeleted(Context c, long id) {
        Set<String> s = new HashSet<>(prefs(c).getStringSet("geloescht", new HashSet<>()));
        s.add(String.valueOf(id));
        prefs(c).edit().putStringSet("geloescht", s).apply();
    }

    private static Set<String> localDeleted(Context c) {
        return new HashSet<>(prefs(c).getStringSet("geloescht", new HashSet<>()));
    }

    // ---------- Abgleich ----------

    private static final Object LOCK = new Object();
    public static volatile boolean running;

    /** Im Hintergrund abgleichen, falls eingerichtet (z. B. nach einem Training). */
    public static void runLater(Context c) {
        if (!configured(c) || running) return;
        Context app = c.getApplicationContext();
        Thread t = new Thread(() -> run(app), "Abgleich");
        t.setDaemon(true);
        t.start();
    }

    /** Beim Öffnen der App höchstens alle 10 Minuten automatisch abgleichen. */
    public static boolean due(Context c) {
        return configured(c) && !running && System.currentTimeMillis() - prefs(c).getLong("davVersuch", 0) > 10 * 60 * 1000L;
    }

    /** Läuft im Hintergrund. */
    public static Result run(Context c) {
        prefs(c).edit().putLong("davVersuch", System.currentTimeMillis()).apply();
        synchronized (LOCK) {
            running = true;
            Result r = new Result();
            try {
                doRun(c, r);
                r.ok = true;
            } catch (Exception e) {
                r.error = explain(e);
                Link.get().log("! Abgleich fehlgeschlagen: " + e);
            } finally {
                running = false;
            }
            String stamp = new java.text.SimpleDateFormat("dd.MM. HH:mm", Locale.GERMANY).format(new java.util.Date());
            prefs(c).edit().putString("davLetzter", stamp + ": " + r.text())
                    .putLong("davZeit", r.ok ? System.currentTimeMillis() : lastTime(c)).apply();
            Link.get().log("Abgleich: " + r.text());
            return r;
        }
    }

    private static String explain(Exception e) {
        android.util.Log.w("Trainingsbuch", "Abgleich", e);
        // jcifs verpackt die eigentliche Ursache, deshalb alle Ursachen zusammen betrachten
        StringBuilder all = new StringBuilder();
        for (Throwable t = e; t != null && all.length() < 2000; t = t.getCause())
            all.append(t.getMessage() == null ? t.toString() : t.getMessage()).append(" | ");
        String m = all.toString();
        String first = e.getMessage() == null ? e.toString() : e.getMessage();
        if (m.contains("Logon failure") || m.contains("LOGON_FAILURE")) return "Benutzername oder Passwort stimmt nicht.";
        if (m.contains("BAD_NETWORK_NAME") || m.contains("network name cannot be found"))
            return "Die Freigabe gibt es nicht. Stimmt der Name nach der Adresse (z. B. \\\\192.168.178.20\\Training)?";
        if (m.contains("ACCESS_DENIED") || m.contains("Access is denied")) return "Kein Schreibrecht auf dieser Freigabe.";
        if (m.contains("Failed to connect") && (m.contains("refused") || m.contains("timed out") || m.contains("Unreachable")))
            return "Der Speicher antwortet nicht. Ist er eingeschaltet und das Tablet im selben WLAN?";
        if (m.contains("401")) return "Benutzername oder Passwort stimmt nicht (HTTP 401).";
        if (m.contains("403")) return "Kein Schreibrecht in diesem Ordner (HTTP 403).";
        if (m.contains("404") || m.contains("409")) return "Den Ordner gibt es auf dem Speicher nicht. Bitte erst anlegen (" + first + ").";
        if (m.contains("405")) return "Der Speicher kann hier kein WebDAV. Ist WebDAV eingeschaltet und die Adresse richtig? (" + first + ")";
        if (e instanceof java.net.UnknownHostException) return "Adresse nicht gefunden. Stimmt sie, und ist das Tablet im Heimnetz?";
        if (e instanceof java.net.SocketTimeoutException || e instanceof java.net.ConnectException)
            return "Der Speicher antwortet nicht. Ist er eingeschaltet und das Tablet im selben WLAN?";
        Throwable root = e;
        while (root.getCause() != null && root.getCause() != root) root = root.getCause();
        return "Abgleich nicht möglich: " + first + (root != e ? " (" + root + ")" : "");
    }

    private static void doRun(Context c, Result r) throws Exception {
        Remote dav = open(c);
        // 1. Inhaltsverzeichnis holen
        byte[] raw = dav.get(INDEX);
        JSONObject idx = raw == null ? new JSONObject() : new JSONObject(new String(raw, UTF8));
        JSONObject remote = idx.optJSONObject("trainings");
        if (remote == null) remote = new JSONObject();
        Set<String> deleted = new HashSet<>();
        JSONArray del = idx.optJSONArray("geloescht");
        if (del != null) for (int i = 0; i < del.length(); i++) deleted.add(del.optString(i));
        Set<String> myDeleted = localDeleted(c);
        deleted.addAll(myDeleted);

        // 2. Gelöschte Trainings überall entfernen
        for (String id : deleted) {
            if (remote.has(id)) remote.remove(id);
            try {
                long l = Long.parseLong(id);
                if (Store.find(c, l) != null) {
                    Store.deleteRaw(c, l);
                    r.deleted++;
                }
            } catch (NumberFormatException ignored) {
            }
        }

        // 3. Trainings vergleichen
        List<Workout> local = Store.all(c);
        Map<String, Workout> byId = new HashMap<>();
        for (Workout w : local) byId.put(String.valueOf(w.id), w);
        Link link = Link.get();
        for (Iterator<String> it = remote.keys(); it.hasNext(); ) {
            String id = it.next();
            long rm = remote.optLong(id);
            Workout w = byId.get(id);
            if (w == null || rm > w.modified) {
                byte[] b = dav.get("tb-" + id + ".json");
                if (b == null) continue;
                Workout got = Workout.fromJson(new JSONObject(new String(b, UTF8)));
                if (got.modified == 0) got.modified = rm;
                Store.saveRaw(c, got);
                byId.put(id, got);
                r.down++;
            }
        }
        for (Workout w : byId.values()) {
            String id = String.valueOf(w.id);
            if (link.isRecording() && link.isCurrent(w.id)) continue; // läuft noch
            long rm = remote.optLong(id, -1);
            if (rm < w.modified || rm < 0) {
                if (w.modified == 0) w.modified = w.id;
                dav.put("tb-" + id + ".json", w.toJson().toString().getBytes(UTF8));
                remote.put(id, w.modified);
                r.up++;
            }
        }

        // 4. Teilnehmer und Programme: die jüngere Fassung gewinnt
        long localSet = prefs(c).getLong("teilnehmerZeit", 0);
        long remoteSet = idx.optLong("teilnehmerZeit", 0);
        if (remoteSet > localSet && idx.has("profile")) {
            prefs(c).edit().putString("profile", idx.optJSONArray("profile").toString())
                    .putString("programme", idx.optJSONArray("programme") == null ? "[]" : idx.optJSONArray("programme").toString())
                    .putLong("teilnehmerZeit", remoteSet).apply();
            r.settingsDown = true;
        } else if (localSet > remoteSet) {
            r.settingsUp = true;
        }
        long setTime = Math.max(localSet, remoteSet);

        // 5. Inhaltsverzeichnis zurückschreiben
        JSONObject out = new JSONObject();
        out.put("version", 1);
        out.put("geaendert", System.currentTimeMillis());
        out.put("trainings", remote);
        JSONArray d = new JSONArray();
        for (String s : deleted) d.put(s);
        out.put("geloescht", d);
        out.put("teilnehmerZeit", setTime);
        out.put("profile", new JSONArray(prefs(c).getString("profile", "[]")));
        out.put("programme", new JSONArray(prefs(c).getString("programme", "[]")));
        if (r.up > 0 || r.deleted > 0 || r.settingsUp || raw == null || !deleted.equals(asSet(del))) {
            dav.put(INDEX, out.toString().getBytes(UTF8));
        }
        // Löschliste ist jetzt auf dem Speicher, lokal nicht mehr nötig
        if (!myDeleted.isEmpty()) prefs(c).edit().remove("geloescht").apply();
    }

    private static Set<String> asSet(JSONArray a) {
        Set<String> s = new HashSet<>();
        if (a != null) for (int i = 0; i < a.length(); i++) s.add(a.optString(i));
        return s;
    }

    /** Verbindung testen: liest das Inhaltsverzeichnis und schreibt eine kleine Probedatei. */
    public static String test(Context c) {
        try {
            Remote dav = open(c);
            dav.put("trainingsbuch-test.txt", ("Verbindungstest vom Trainingsbuch, "
                    + new java.util.Date()).getBytes(UTF8));
            byte[] b = dav.get(INDEX);
            return null == b ? "Verbindung klappt. Der Ordner ist noch leer." : "Verbindung klappt. Im Ordner liegen schon Trainingsdaten.";
        } catch (Exception e) {
            return explain(e);
        }
    }

    // ---------- kleiner WebDAV-Zugriff (GET/PUT, Basic- und Digest-Anmeldung) ----------

    static final class Dav implements Remote {
        private final String base, user, pass;
        private String digestChallenge;
        private int nc;

        Dav(String base, String user, String pass) {
            this.base = base;
            this.user = user;
            this.pass = pass;
        }

        @Override
        public byte[] get(String name) throws IOException {
            HttpURLConnection con = request("GET", name, null);
            try {
                int code = con.getResponseCode();
                if (code == 404) return null;
                if (code != 200) throw new IOException("HTTP " + code + " beim Lesen von " + name);
                return readAll(con.getInputStream());
            } finally {
                con.disconnect();
            }
        }

        @Override
        public void put(String name, byte[] data) throws IOException {
            HttpURLConnection con = request("PUT", name, data);
            try {
                int code = con.getResponseCode();
                if (code != 200 && code != 201 && code != 204) throw new IOException("HTTP " + code + " beim Schreiben von " + name);
            } finally {
                con.disconnect();
            }
        }

        private HttpURLConnection request(String method, String name, byte[] body) throws IOException {
            for (int attempt = 0; attempt < 2; attempt++) {
                URL u = new URL(base + name);
                HttpURLConnection con = (HttpURLConnection) u.openConnection();
                con.setConnectTimeout(8000);
                con.setReadTimeout(20000);
                con.setRequestMethod(method);
                con.setUseCaches(false);
                con.setRequestProperty("User-Agent", "Trainingsbuch-App");
                String auth = authHeader(method, u.getPath());
                if (auth != null) con.setRequestProperty("Authorization", auth);
                if (body != null) {
                    con.setDoOutput(true);
                    con.setFixedLengthStreamingMode(body.length);
                    con.setRequestProperty("Content-Type", "application/json; charset=utf-8");
                    OutputStream o = con.getOutputStream();
                    o.write(body);
                    o.close();
                }
                int code = con.getResponseCode();
                if (code == 401 && attempt == 0 && !user.isEmpty()) {
                    String ch = con.getHeaderField("WWW-Authenticate");
                    con.disconnect();
                    if (ch != null && ch.trim().toLowerCase(Locale.ROOT).startsWith("digest")) {
                        digestChallenge = ch;
                        nc = 0;
                        continue;
                    }
                    if (digestChallenge == null) {
                        // Basic wurde schon gesendet und abgelehnt
                        throw new IOException("HTTP 401");
                    }
                    continue;
                }
                return con;
            }
            throw new IOException("HTTP 401");
        }

        private String authHeader(String method, String path) {
            if (user.isEmpty()) return null;
            if (digestChallenge == null) {
                return "Basic " + Base64.encodeToString((user + ":" + pass).getBytes(UTF8), Base64.NO_WRAP);
            }
            String realm = param("realm"), nonce = param("nonce"), qop = param("qop"), opaque = param("opaque");
            String algo = param("algorithm");
            String ha1 = md5(user + ":" + realm + ":" + pass);
            String cnonce = Long.toHexString(new SecureRandom().nextLong());
            nc++;
            String ncs = String.format(Locale.ROOT, "%08x", nc);
            if ("MD5-sess".equalsIgnoreCase(algo)) ha1 = md5(ha1 + ":" + nonce + ":" + cnonce);
            String ha2 = md5(method + ":" + path);
            boolean useQop = qop != null && qop.contains("auth");
            String response = useQop ? md5(ha1 + ":" + nonce + ":" + ncs + ":" + cnonce + ":auth:" + ha2)
                    : md5(ha1 + ":" + nonce + ":" + ha2);
            StringBuilder sb = new StringBuilder("Digest ");
            sb.append("username=\"").append(user).append("\", realm=\"").append(realm)
                    .append("\", nonce=\"").append(nonce).append("\", uri=\"").append(path)
                    .append("\", response=\"").append(response).append('"');
            if (algo != null) sb.append(", algorithm=").append(algo);
            if (opaque != null) sb.append(", opaque=\"").append(opaque).append('"');
            if (useQop) sb.append(", qop=auth, nc=").append(ncs).append(", cnonce=\"").append(cnonce).append('"');
            return sb.toString();
        }

        private String param(String key) {
            Matcher m = Pattern.compile(key + "=\"?([^\",]*)\"?", Pattern.CASE_INSENSITIVE).matcher(digestChallenge);
            return m.find() ? m.group(1) : null;
        }

        private static String md5(String s) {
            try {
                byte[] d = MessageDigest.getInstance("MD5").digest(s.getBytes(UTF8));
                StringBuilder sb = new StringBuilder();
                for (byte b : d) sb.append(String.format(Locale.ROOT, "%02x", b & 0xFF));
                return sb.toString();
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
        }

        private static byte[] readAll(InputStream in) throws IOException {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[16384];
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            in.close();
            return out.toByteArray();
        }
    }
}
