package de.bb6.minigolf.net;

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

import de.bb6.minigolf.game.Round;

/**
 * Eine Runde über WLAN. Der Gastgeber hat den echten Zettel, die anderen Tablets tragen für ihre eigenen Spieler ein.
 * Bricht die Verbindung ab, kann man weiter eintragen: Offene Einträge werden nach dem Wiederverbinden nachgeschickt.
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

    private static final class Entry {
        final int pid, hole, value;
        final long nr;

        Entry(int pid, int hole, int value, long nr) {
            this.pid = pid;
            this.hole = hole;
            this.value = value;
            this.nr = nr;
        }
    }

    public final boolean isHost;
    private final String device;
    private final Poster poster;
    private volatile Listener listener;
    private volatile boolean closed;
    private Round round; // Gastgeber: der echte Zettel. Mitspieler: letzter Stand vom Gastgeber (null = noch keiner)

    // ---- Gastgeber
    private final List<Connection> clients = new ArrayList<>();
    private ServerSocket server;

    // ---- Mitspieler
    private Connection conn;
    private boolean connecting;
    private final String address;
    private final List<String> names;
    private final Map<String, Entry> pending = new LinkedHashMap<>();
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

    public static Session host(Round round, String device, Poster poster, int port) throws IOException {
        final Session s = new Session(true, device, poster, null, null);
        s.round = round;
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
            } else if ("set".equals(t) && c.tag != null) {
                synchronized (Session.this) {
                    Round.Player p = round.player(m.optInt("pid"));
                    if (p != null && p.dev.equals(c.tag) && m.optLong("round") == round.id) {
                        round.set(p.id, m.optInt("h", -1), m.optInt("v", -1));
                    }
                }
                broadcast();
                try {
                    c.send(new JSONObject().put("t", "ack").put("nr", m.optLong("nr")));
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

    /** Nimmt ein Tablet auf. Rückgabe: Grund der Ablehnung oder null. */
    private synchronized String hello(Connection c, JSONObject m) {
        String dev = m.optString("dev");
        if (dev.isEmpty() || dev.equals(device)) return "Das ist das Gastgeber-Tablet selbst.";
        boolean reconnect = m.optLong("round") == round.id;
        List<String> mine = new ArrayList<>();
        for (Round.Player p : round.players) if (p.dev.equals(dev)) mine.add(p.name);
        if (reconnect && mine.isEmpty()) return "Der Gastgeber hat deine Spieler von diesem Zettel entfernt.";
        if (!reconnect) {
            JSONArray a = m.optJSONArray("names");
            // Tablet war schon dabei (z. B. App neu gestartet): dieselben Spieler nicht doppelt aufnehmen
            for (int i = mine.size(); a != null && i < a.length(); i++) {
                if (round.done) return "Diese Runde ist schon beendet.";
                if (round.add(a.optString(i), dev) != null) mine.add("");
            }
            if (mine.isEmpty()) return "Der Zettel ist voll (höchstens " + Round.MAX_PLAYERS + " Spieler).";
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

    /** Schickt allen den aktuellen Zettel. */
    private void broadcast() {
        synchronized (this) {
            try {
                JSONObject m = new JSONObject().put("t", "view").put("round", round.toJson());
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

    /** Nur Gastgeber: neue Runde mit denselben Spielern auf allen Tablets. */
    public void restart(long id) {
        synchronized (this) {
            round = round.again(id);
        }
        broadcast();
    }

    /** Ist das Tablet dieses Spielers gerade verbunden? */
    public synchronized boolean online(Round.Player p) {
        if (!isHost || p.dev.equals(device)) return true;
        for (Connection c : clients) if (p.dev.equals(c.tag) && !c.isClosed()) return true;
        return false;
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
                    if (round != null) hello.put("round", round.id);
                    status = "";
                }
                c.start(clientListener);
                c.send(hello);
                synchronized (Session.this) {
                    for (Entry e : pending.values()) sendEntry(e); // was ohne Verbindung eingetragen wurde
                }
            } catch (Exception e) {
                status = "Keine Verbindung zu " + address + ". Sind beide Tablets im selben WLAN und ist der Zettel beim Gastgeber geöffnet?";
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
                    Round r = Round.fromJson(m.getJSONObject("round"));
                    synchronized (Session.this) {
                        if (round != null && round.id != r.id) pending.clear();
                        round = r;
                    }
                } else if ("ack".equals(t)) {
                    synchronized (Session.this) {
                        for (String k : new ArrayList<>(pending.keySet())) {
                            if (pending.get(k).nr == m.getLong("nr")) pending.remove(k);
                        }
                    }
                } else if ("reject".equals(t)) {
                    rejected = true;
                    status = m.optString("msg");
                    notifyMessage(status);
                }
            } catch (JSONException ignored) {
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

    private void sendEntry(Entry e) {
        if (conn == null || round == null) return;
        try {
            conn.send(new JSONObject().put("t", "set").put("round", round.id).put("pid", e.pid).put("h", e.hole).put("v", e.value).put("nr", e.nr));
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

    /** Der Zettel, wie ihn dieses Tablet zeigen soll (Kopie; null = noch nichts vom Gastgeber bekommen). */
    public synchronized Round view() {
        if (round == null) return null;
        try {
            Round r = Round.fromJson(round.toJson());
            for (Entry e : pending.values()) r.set(e.pid, e.hole, e.value);
            return r;
        } catch (JSONException e) {
            return null;
        }
    }

    /** Darf dieses Tablet für den Spieler eintragen? Der Gastgeber darf notfalls für alle. */
    public boolean mayEdit(Round.Player p) {
        return isHost || p.dev.equals(device);
    }

    public void set(int pid, int hole, int v) {
        if (isHost) {
            change(() -> round.set(pid, hole, v));
            return;
        }
        synchronized (this) {
            Entry e = new Entry(pid, hole, v, ++nr);
            pending.put(pid + "/" + hole, e);
            sendEntry(e);
        }
        notifyChanged();
    }

    public synchronized Round hostRound() {
        return round;
    }

    /** Stand eines Mitspieler-Tablets zum Speichern, damit es nach einem Neustart der App weitergeht. */
    public synchronized JSONObject save() throws JSONException {
        JSONArray p = new JSONArray();
        for (Entry e : pending.values()) p.put(new JSONArray().put(e.pid).put(e.hole).put(e.value));
        return new JSONObject().put("address", address).put("names", new JSONArray(names)).put("round", round.toJson()).put("pending", p);
    }

    public static Session resume(JSONObject o, String device, Poster poster) throws JSONException {
        List<String> names = new ArrayList<>();
        JSONArray a = o.getJSONArray("names");
        for (int i = 0; i < a.length(); i++) names.add(a.getString(i));
        Session s = new Session(false, device, poster, o.getString("address"), names);
        s.round = Round.fromJson(o.getJSONObject("round"));
        JSONArray p = o.getJSONArray("pending");
        for (int i = 0; i < p.length(); i++) {
            JSONArray e = p.getJSONArray(i);
            s.pending.put(e.getInt(0) + "/" + e.getInt(1), new Entry(e.getInt(0), e.getInt(1), e.getInt(2), ++s.nr));
        }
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
