package de.bb6.kegeln.net;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import de.bb6.kegeln.game.Game;

/**
 * Ein Spiel über WLAN. Der Gastgeber hat den echten Zettel, die anderen Geräte schicken ihm ihre Eintragungen.
 * Jedes verbundene Gerät darf für alle eintragen (z. B. zwei Bahnen mit je einem Schreiber).
 * Bricht die Verbindung ab, geht das Eintragen in Spielen mit freier Reihenfolge weiter und wird später nachgeschickt.
 * Diese Klasse kennt kein Android, damit sie auch am PC getestet werden kann.
 */
public class Session {
    public interface Listener {
        void onChanged();

        void onMessage(String text);
    }

    public interface Poster {
        void post(Runnable r);
    }

    public final boolean isHost;
    private final String device;
    private final Poster poster;
    private volatile Listener listener;
    private volatile boolean closed;
    private Game game; // Gastgeber: der echte Zettel. Mitspieler: letzter Stand vom Gastgeber (null = noch keiner)

    // ---- Gastgeber
    private final List<Connection> clients = new ArrayList<>();
    private ServerSocket server;
    /** Spieler, die während eines Reihum-Spiels dazukamen: Sie sind ab dem nächsten Spiel dabei. */
    private final Map<String, List<String>> waiting = new LinkedHashMap<>();

    // ---- Mitspieler
    private Connection conn;
    private boolean connecting;
    private final String address;
    private final List<String> names;
    private final Map<Long, JSONObject> pending = new LinkedHashMap<>();
    private long nr = System.currentTimeMillis();
    private volatile String status = "";
    private volatile boolean rejected;

    private Session(boolean isHost, String device, Poster poster, String address, List<String> names) {
        this.isHost = isHost;
        this.device = device;
        this.poster = poster;
        this.address = address;
        this.names = names;
    }

    // ================================================================ Gastgeber

    public static Session host(Game game, String device, Poster poster, int port) throws IOException {
        final Session s = new Session(true, device, poster, null, null);
        s.game = game;
        s.server = new ServerSocket();
        s.server.setReuseAddress(true);
        s.server.bind(new InetSocketAddress(port));
        Thread t = new Thread(() -> {
            while (!s.closed) {
                try {
                    Connection c = new Connection(s.server.accept());
                    synchronized (s) {
                        s.clients.add(c);
                    }
                    c.start(s.hostListener);
                } catch (IOException e) {
                    if (s.closed) return;
                }
            }
        }, "server-accept");
        t.setDaemon(true);
        t.start();
        return s;
    }

    public int port() {
        return server.getLocalPort();
    }

    private final Connection.Listener hostListener = new Connection.Listener() {
        @Override
        public void onMessage(Connection c, JSONObject m) {
            String t = m.optString("t");
            if ("hello".equals(t)) {
                String no = hello(c, m);
                if (no != null) {
                    c.send(text("reject", no));
                    c.closeAfterSend();
                    return;
                }
                broadcast();
            } else if ("op".equals(t) && c.tag != null) {
                String err;
                synchronized (Session.this) {
                    JSONObject op = m.optJSONObject("op");
                    err = op == null || m.optLong("game") != game.id ? "Das Spiel ist schon vorbei." : game.apply(op);
                }
                broadcast(); // erst der neue Stand, dann die Quittung: So blinkt der Eintrag beim Absender nicht
                try {
                    c.send(new JSONObject().put("t", "ack").put("nr", m.optLong("nr")).put("err", err == null ? "" : err));
                } catch (JSONException ignored) {
                }
            }
        }

        @Override
        public void onClosed(Connection c) {
            synchronized (Session.this) {
                clients.remove(c);
            }
            notifyChanged();
        }
    };

    /** Nimmt ein Gerät auf. Rückgabe: Grund der Ablehnung oder null. */
    private synchronized String hello(Connection c, JSONObject m) {
        String dev = m.optString("dev");
        if (dev.isEmpty() || dev.equals(device)) return "Das ist das Gastgeber-Gerät selbst.";
        if (m.optLong("game") != game.id) {
            List<String> l = new ArrayList<>();
            JSONArray a = m.optJSONArray("names");
            for (int i = 0; a != null && i < a.length(); i++) l.add(a.optString(i));
            String info = enter(dev, l);
            if (info != null) c.send(text("info", info));
        }
        for (Connection o : new ArrayList<>(clients)) {
            if (o != c && dev.equals(o.tag)) {
                o.tag = null;
                o.close();
            }
        }
        c.tag = dev;
        return null;
    }

    /** Nimmt die Spieler eines Geräts auf, soweit möglich. Rückgabe: Hinweis fürs Gerät oder null. */
    private String enter(String dev, List<String> l) {
        // Gerät war schon dabei (z. B. App neu gestartet): dieselben Spieler nicht doppelt aufnehmen
        int have = 0;
        for (Game.Player p : game.players) if (p.dev.equals(dev)) have++;
        waiting.remove(dev);
        if (have >= l.size()) return null;
        if (have == 0 && (game.done || game.rosterFixed())) {
            waiting.put(dev, l);
            return "Dieses Spiel läuft schon reihum. Deine Spieler sind beim nächsten Spiel dabei, mitschreiben kannst du sofort.";
        }
        for (int i = have; i < l.size(); i++) {
            if (game.add(l.get(i), dev, -1) == null) return "Es konnten nicht alle Spieler aufgenommen werden.";
        }
        return null;
    }

    /** Schickt allen den aktuellen Zettel. */
    private void broadcast() {
        synchronized (this) {
            try {
                JSONObject m = new JSONObject().put("t", "view").put("game", game.toJson());
                for (Connection c : clients) if (c.tag != null) c.send(m);
            } catch (JSONException ignored) {
            }
        }
        notifyChanged();
    }

    /** Nur Gastgeber: ändert den Zettel (Spieler, Ende …) und schickt ihn an alle. */
    public void change(Runnable r) {
        synchronized (this) {
            r.run();
        }
        broadcast();
    }

    /** Nur Gastgeber: nächstes Spiel auf allen Geräten. */
    public void next(Game g) {
        synchronized (this) {
            game = g;
            for (Map.Entry<String, List<String>> e : new ArrayList<>(waiting.entrySet())) enter(e.getKey(), e.getValue());
        }
        broadcast();
    }

    /** Zahl der verbundenen anderen Geräte. */
    public synchronized int connected() {
        int n = 0;
        for (Connection c : clients) if (c.tag != null && !c.isClosed()) n++;
        return n;
    }

    // ================================================================ Mitspieler

    public static Session join(String address, List<String> names, String device, Poster poster) {
        Session s = new Session(false, device, poster, address, new ArrayList<>(names));
        s.connect();
        return s;
    }

    /** Verbindet (neu). Läuft schon ein Versuch oder steht die Verbindung, passiert nichts. */
    public void connect() {
        synchronized (this) {
            if (isHost || closed || rejected || connecting || (conn != null && !conn.isClosed())) return;
            connecting = true;
        }
        Thread t = new Thread(() -> {
            try {
                String host = address;
                int port = Connection.PORT;
                int colon = host.lastIndexOf(':');
                if (colon > 0) {
                    port = Integer.parseInt(host.substring(colon + 1).trim());
                    host = host.substring(0, colon).trim();
                }
                Socket sock = new Socket();
                sock.connect(new InetSocketAddress(host, port), 6000);
                Connection c = new Connection(sock);
                JSONObject hello = new JSONObject().put("t", "hello").put("dev", device).put("names", new JSONArray(names));
                synchronized (Session.this) {
                    if (closed) {
                        c.close();
                        return;
                    }
                    conn = c;
                    if (game != null) hello.put("game", game.id);
                    status = "";
                    c.start(clientListener);
                    c.send(hello);
                    for (Map.Entry<Long, JSONObject> e : pending.entrySet()) sendOp(e.getKey(), e.getValue()); // was ohne Verbindung eingetragen wurde
                }
            } catch (Exception e) {
                status = "Keine Verbindung zu " + address + ". Sind beide Geräte im selben WLAN und ist das Spiel beim Gastgeber geöffnet?";
            } finally {
                synchronized (Session.this) {
                    connecting = false;
                }
                notifyChanged();
            }
        }, "client-connect");
        t.setDaemon(true);
        t.start();
    }

    private final Connection.Listener clientListener = new Connection.Listener() {
        @Override
        public void onMessage(Connection c, JSONObject m) {
            String t = m.optString("t");
            try {
                if ("view".equals(t)) {
                    Game g = Game.fromJson(m.getJSONObject("game"));
                    synchronized (Session.this) {
                        if (game != null && game.id != g.id) pending.clear();
                        game = g;
                    }
                } else if ("ack".equals(t)) {
                    synchronized (Session.this) {
                        pending.remove(m.getLong("nr"));
                    }
                    if (!m.optString("err").isEmpty()) notifyMessage(m.optString("err"));
                } else if ("info".equals(t)) {
                    notifyMessage(m.optString("msg"));
                } else if ("reject".equals(t)) {
                    rejected = true;
                    status = m.optString("msg");
                    notifyMessage(status);
                }
            } catch (JSONException e) {
                status = "" + e.getMessage();
            }
            notifyChanged();
        }

        @Override
        public void onClosed(Connection c) {
            synchronized (Session.this) {
                if (c != conn) return;
                conn = null;
                if (!rejected) status = "Verbindung zum Gastgeber unterbrochen.";
            }
            notifyChanged();
        }
    };

    private void sendOp(long n, JSONObject op) {
        if (conn == null || game == null) return;
        try {
            conn.send(new JSONObject().put("t", "op").put("game", game.id).put("nr", n).put("op", op));
        } catch (JSONException ignored) {
        }
    }

    public synchronized boolean isConnected() {
        return isHost || (conn != null && !conn.isClosed());
    }

    public boolean wasRejected() {
        return rejected;
    }

    public String status() {
        return status;
    }

    // ================================================================ Gemeinsam

    public void setListener(Listener l) {
        listener = l;
    }

    /** Der Zettel, wie ihn dieses Gerät zeigen soll (Kopie; null = noch nichts vom Gastgeber bekommen). */
    public synchronized Game view() {
        if (game == null) return null;
        Game g = game.copy();
        for (JSONObject op : pending.values()) g.apply(op);
        return g;
    }

    /** Führt eine Eintragung aus. Rückgabe: Grund der Ablehnung oder null. */
    public String op(JSONObject op) {
        String err;
        synchronized (this) {
            if (isHost) {
                err = game.apply(op);
            } else {
                if (game == null) return "Noch keine Verbindung.";
                if (game.variant.ordered && !isConnected()) {
                    return "Ohne Verbindung geht das hier nicht, weil reihum geworfen wird. Der Gastgeber kann weiter eintragen.";
                }
                err = view().apply(op);
                if (err == null) {
                    long n = ++nr;
                    pending.put(n, op);
                    sendOp(n, op);
                }
            }
        }
        if (err != null) return err;
        if (isHost) broadcast();
        else notifyChanged();
        return null;
    }

    public synchronized Game hostGame() {
        return game;
    }

    /** Stand eines Mitspieler-Geräts zum Speichern, damit es nach einem Neustart der App weitergeht. */
    public synchronized JSONObject save() throws JSONException {
        JSONArray p = new JSONArray();
        for (JSONObject op : pending.values()) p.put(op);
        return new JSONObject().put("address", address).put("names", new JSONArray(names)).put("game", game.toJson()).put("pending", p);
    }

    public static Session resume(JSONObject o, String device, Poster poster) throws JSONException {
        List<String> names = new ArrayList<>();
        JSONArray a = o.getJSONArray("names");
        for (int i = 0; i < a.length(); i++) names.add(a.getString(i));
        Session s = new Session(false, device, poster, o.getString("address"), names);
        s.game = Game.fromJson(o.getJSONObject("game"));
        JSONArray p = o.getJSONArray("pending");
        for (int i = 0; i < p.length(); i++) s.pending.put(++s.nr, p.getJSONObject(i));
        s.connect();
        return s;
    }

    private static JSONObject text(String t, String msg) {
        try {
            return new JSONObject().put("t", t).put("msg", msg);
        } catch (JSONException e) {
            return new JSONObject();
        }
    }

    private void notifyChanged() {
        poster.post(() -> {
            Listener l = listener;
            if (l != null && !closed) l.onChanged();
        });
    }

    private void notifyMessage(final String s) {
        poster.post(() -> {
            Listener l = listener;
            if (l != null && !closed) l.onMessage(s);
        });
    }

    public void close() {
        closed = true;
        listener = null;
        List<Connection> all;
        synchronized (this) {
            all = new ArrayList<>(clients);
            if (conn != null) all.add(conn);
        }
        for (Connection c : all) c.closeAfterSend();
        try {
            if (server != null) server.close();
        } catch (IOException ignored) {
        }
    }
}
