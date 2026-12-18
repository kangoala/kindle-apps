package de.bb6.viehmarkt.net;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import de.bb6.viehmarkt.game.Ai;
import de.bb6.viehmarkt.game.Game;

/**
 * Ein Spiel über WLAN – als Gastgeber (hat den echten Spielstand und den Server)
 * oder als Mitspieler-Tablet (zeigt nur an, was der Gastgeber schickt).
 * Jedes Tablet kann mehrere Spieler haben (gemischt: ein Tablet herumreichen + WLAN),
 * der Gastgeber zusätzlich Computer-Spieler.
 * Jedes Tablet bekommt nur das Geld seiner eigenen (menschlichen) Spieler zu sehen.
 * Diese Klasse kennt kein Android, damit sie auch am PC getestet werden kann.
 */
public class Session {

    public static final int MAX_PLAYERS = 6;

    public interface Listener {
        void onChanged();

        void onMessage(String text);
    }

    public interface Poster {
        void post(Runnable r);
    }

    private static final class Entry {
        final String name, device;
        final int level; // 0 = Mensch, 1 = Computer gemütlich, 2 = Computer schlau
        final boolean cpu;

        Entry(String name, String device, int level) {
            this.name = name;
            this.device = device;
            this.level = level;
            this.cpu = level > 0;
        }
    }

    public final boolean isHost;
    public final String myDevice;
    private final Poster poster;
    private volatile Listener listener;
    private volatile boolean closed;

    // ---- Gastgeber
    private final List<Entry> lobbyList = new ArrayList<>();
    private int length;
    private boolean openMoney;
    private long seed;
    private Game game;
    private String[] devices;
    private final List<Connection> clients = new ArrayList<>();
    private ServerSocket server;

    // ---- Mitspieler
    private Connection hostConn;
    private String hostAddress;
    private List<String> myNames;
    private volatile String status = "";
    private volatile boolean rejected;

    // ---- Anzeige (bei beiden)
    private Game view;
    private boolean[] mine = new boolean[0];
    private boolean[] connected = new boolean[0];
    private JSONObject lobby;

    private Session(boolean isHost, String device, Poster poster) {
        this.isHost = isHost;
        this.myDevice = device;
        this.poster = poster;
    }

    // ================================================================ Gastgeber

    /** names/levels: die Spieler am Gastgeber-Tablet (0 = Mensch, 1/2 = Computer gemütlich/schlau). */
    public static Session host(List<String> names, List<Integer> levels, int length, boolean openMoney, long seed,
                               String device, Poster poster, int port) throws IOException {
        Session s = new Session(true, device, poster);
        s.length = length;
        s.openMoney = openMoney;
        s.seed = seed;
        for (int i = 0; i < names.size(); i++) s.lobbyList.add(new Entry(s.unique(names.get(i)), device, levels.get(i)));
        s.startServer(port);
        s.rebuildLobby();
        return s;
    }

    private void startServer(int port) throws IOException {
        server = new ServerSocket();
        server.setReuseAddress(true);
        server.bind(new InetSocketAddress(port));
        Thread t = new Thread(new Runnable() {
            @Override
            public void run() {
                while (!closed) {
                    try {
                        Socket sock = server.accept();
                        Connection c = new Connection(sock);
                        synchronized (Session.this) {
                            clients.add(c);
                        }
                        c.start(hostListener);
                    } catch (IOException e) {
                        if (closed) return;
                    }
                }
            }
        }, "server-accept");
        t.setDaemon(true);
        t.start();
    }

    private final Connection.Listener hostListener = new Connection.Listener() {
        @Override
        public void onMessage(Connection c, JSONObject msg) {
            String t = msg.optString("t");
            if ("hello".equals(t)) {
                List<String> names = new ArrayList<>();
                JSONArray a = msg.optJSONArray("names");
                for (int i = 0; a != null && i < a.length(); i++) {
                    String nm = a.optString(i).trim();
                    names.add(nm.isEmpty() ? "Spieler" : nm);
                }
                if (names.isEmpty()) names.add(msg.optString("name", "Spieler"));
                hello(c, msg.optString("dev"), names);
            } else if ("act".equals(t)) {
                String dev = (String) c.tag;
                if (dev == null) return;
                String err = apply(dev, msg.optInt("pid", -1), msg.optString("a"), msg.optInt("v", -1), msg.optString("c", ""));
                if (err != null) c.send(simple("err", err));
            } else if ("leave".equals(t)) {
                c.close();
            }
        }

        @Override
        public void onClosed(Connection c) {
            synchronized (Session.this) {
                clients.remove(c);
                String dev = (String) c.tag;
                if (dev != null && game == null && !hasOther(dev, c)) {
                    removeDevice(dev);
                    rebuildLobby();
                }
            }
            broadcast();
        }
    };

    private void removeDevice(String dev) {
        for (int i = lobbyList.size() - 1; i >= 0; i--) if (lobbyList.get(i).device.equals(dev)) lobbyList.remove(i);
    }

    private boolean hasOther(String dev, Connection except) {
        for (Connection o : clients) if (o != except && dev.equals(o.tag)) return true;
        return false;
    }

    private void hello(Connection c, String dev, List<String> names) {
        synchronized (this) {
            if (dev.isEmpty() || dev.equals(myDevice)) {
                c.send(simple("reject", "Das ist das Gastgeber-Tablet selbst."));
                c.closeAfterSend();
                return;
            }
            for (Connection o : new ArrayList<>(clients)) {
                if (o != c && dev.equals(o.tag)) {
                    o.tag = null;
                    o.close();
                }
            }
            if (game == null) {
                removeDevice(dev);
                int free = MAX_PLAYERS - lobbyList.size();
                if (free <= 0) {
                    c.send(simple("reject", "Es können höchstens " + MAX_PLAYERS + " Spieler mitspielen."));
                    c.closeAfterSend();
                    return;
                }
                for (int i = 0; i < names.size() && i < free; i++) lobbyList.add(new Entry(unique(names.get(i)), dev, 0));
                rebuildLobby();
            } else if (!knows(dev)) {
                c.send(simple("reject", "Das Spiel läuft schon. Neue Spieler können erst in der nächsten Runde mitmachen."));
                c.closeAfterSend();
                return;
            }
            c.tag = dev;
        }
        broadcast();
    }

    private boolean knows(String dev) {
        if (devices == null) return false;
        for (String d : devices) if (d.equals(dev)) return true;
        return false;
    }

    private String unique(String name) {
        String n = name;
        int k = 2;
        while (true) {
            boolean taken = false;
            for (Entry e : lobbyList) if (e.name.equalsIgnoreCase(n)) taken = true;
            if (!taken) return n;
            n = name + " " + k++;
        }
    }

    private void rebuildLobby() {
        try {
            JSONObject o = new JSONObject();
            JSONArray ps = new JSONArray();
            for (Entry e : lobbyList) {
                JSONObject p = new JSONObject();
                p.put("name", e.name);
                p.put("cpu", e.cpu);
                p.put("level", e.level);
                p.put("host", e.device.equals(myDevice));
                p.put("dev", Integer.toHexString(e.device.hashCode() & 0xffff));
                ps.put(p);
            }
            o.put("players", ps);
            o.put("length", length);
            o.put("open", openMoney);
            lobby = o;
        } catch (JSONException ignored) {
        }
    }

    public synchronized boolean canStart() {
        if (lobbyList.size() < 2) return false;
        if (game != null && game.phase != Game.OVER) return false;
        for (Entry e : lobbyList) if (!e.device.equals(myDevice)) return true;
        return false; // ohne weiteres Tablet bitte „An einem Tablet“ spielen
    }

    /** Startet das Spiel (auch eine neue Runde mit denselben Spielern). */
    public void startGame() {
        synchronized (this) {
            if (lobbyList.size() < 2) return;
            if (game != null && game.phase != Game.OVER) return;
            String[] names = new String[lobbyList.size()];
            boolean[] cpu = new boolean[names.length];
            int[] levels = new int[names.length];
            devices = new String[names.length];
            for (int i = 0; i < names.length; i++) {
                names[i] = lobbyList.get(i).name;
                cpu[i] = lobbyList.get(i).cpu;
                levels[i] = lobbyList.get(i).level;
                devices[i] = lobbyList.get(i).device;
            }
            game = new Game(names, cpu, length, openMoney, seed);
            game.setLevels(levels);
            seed = System.nanoTime();
        }
        broadcast();
    }

    private String apply(String dev, int pid, String a, int v, String cards) {
        synchronized (this) {
            if (game == null) return "Das Spiel hat noch nicht begonnen.";
            if (pid < 0 || pid >= devices.length || !devices[pid].equals(dev) || game.cpu[pid])
                return "Dieser Spieler gehört nicht zu deinem Tablet.";
            if ("hammer".equals(a)) return "Der Zuschlag kommt automatisch nach dem Countdown.";
            String err = game.act(pid, a, v, cards);
            if (err != null) return err;
            if ("countdown".equals(a)) scheduleHammer();
        }
        broadcast();
        return null;
    }

    /** Nur Gastgeber: Nach 3 Sekunden ohne neues Gebot den Zuschlag erteilen. */
    private void scheduleHammer() {
        final Game g = game;
        final int id = g.cdId;
        Thread t = new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    Thread.sleep(Game.COUNTDOWN_MS);
                } catch (InterruptedException e) {
                    return;
                }
                boolean done;
                synchronized (Session.this) {
                    done = !closed && game == g && g.cdActive && g.cdId == id
                            && g.act(g.current, "hammer", id, null) == null;
                }
                if (done) broadcast();
            }
        }, "countdown");
        t.setDaemon(true);
        t.start();
    }

    /**
     * Nur Gastgeber: lässt einen Computer-Spieler einen Schritt machen.
     *
     * @return true, wenn ein Computer noch wartet oder gehandelt hat (also gleich wieder nachsehen).
     */
    public boolean cpuStep(Random r, long msSinceBid) {
        boolean acted = false, wait = false;
        synchronized (this) {
            if (!isHost || game == null) return false;
            Ai.Step s = Ai.next(game, r, msSinceBid);
            if (s == null) return false;
            if (s.isWait()) wait = true;
            else {
                acted = game.act(s.p, s.m.a, s.m.v, s.m.cards) == null;
                if (acted && "countdown".equals(s.m.a)) scheduleHammer();
            }
        }
        if (acted) broadcast();
        return acted || wait;
    }

    private void broadcast() {
        List<Connection> targets;
        synchronized (this) {
            targets = new ArrayList<>(clients);
            try {
                if (game != null) {
                    boolean[] conn = new boolean[devices.length];
                    for (int i = 0; i < devices.length; i++) {
                        conn[i] = devices[i].equals(myDevice);
                        for (Connection c : targets) if (devices[i].equals(c.tag) && !c.isClosed()) conn[i] = true;
                    }
                    setView(viewMessage(myDevice, conn));
                    for (Connection c : targets) {
                        if (c.tag == null) continue;
                        c.send(viewMessage((String) c.tag, conn));
                    }
                } else if (lobby != null) {
                    JSONObject m = new JSONObject();
                    m.put("t", "lobby");
                    m.put("lobby", lobby);
                    for (Connection c : targets) if (c.tag != null) c.send(m);
                }
            } catch (JSONException ignored) {
            }
        }
        notifyChanged();
    }

    private JSONObject viewMessage(String dev, boolean[] conn) throws JSONException {
        boolean[] vis = new boolean[devices.length];
        JSONArray mineA = new JSONArray();
        for (int i = 0; i < devices.length; i++) {
            vis[i] = devices[i].equals(dev) && !game.cpu[i];
            mineA.put(vis[i]);
        }
        JSONObject m = new JSONObject();
        m.put("t", "view");
        m.put("game", game.toJsonFor(vis));
        m.put("mine", mineA);
        JSONArray c = new JSONArray();
        for (boolean b : conn) c.put(b);
        m.put("conn", c);
        return m;
    }

    private synchronized void setView(JSONObject m) throws JSONException {
        view = Game.fromJson(m.getJSONObject("game"));
        JSONArray mi = m.getJSONArray("mine");
        mine = new boolean[mi.length()];
        for (int i = 0; i < mine.length; i++) mine[i] = mi.getBoolean(i);
        JSONArray c = m.getJSONArray("conn");
        connected = new boolean[c.length()];
        for (int i = 0; i < connected.length; i++) connected[i] = c.getBoolean(i);
    }

    public int port() {
        return server != null ? server.getLocalPort() : Connection.PORT;
    }

    // ================================================================ Mitspieler

    public static Session join(String address, List<String> names, String device, Poster poster) {
        Session s = new Session(false, device, poster);
        s.hostAddress = address;
        s.myNames = new ArrayList<>(names);
        s.connect();
        return s;
    }

    public String hostAddress() {
        return hostAddress;
    }

    public void connect() {
        if (isHost) return;
        status = "Verbinde mit " + hostAddress + " …";
        rejected = false;
        notifyChanged();
        Thread t = new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    String addr = hostAddress;
                    int port = Connection.PORT;
                    int colon = addr.lastIndexOf(':');
                    if (colon > 0 && addr.indexOf(':') == colon) {
                        port = Integer.parseInt(addr.substring(colon + 1).trim());
                        addr = addr.substring(0, colon).trim();
                    }
                    Socket sock = new Socket();
                    sock.connect(new InetSocketAddress(addr, port), 6000);
                    Connection c = new Connection(sock);
                    synchronized (Session.this) {
                        if (hostConn != null) hostConn.close();
                        hostConn = c;
                    }
                    c.start(clientListener);
                    JSONObject hello = new JSONObject();
                    hello.put("t", "hello");
                    hello.put("dev", myDevice);
                    hello.put("names", new JSONArray(myNames));
                    c.send(hello);
                    status = "";
                    notifyChanged();
                } catch (Exception e) {
                    status = "Keine Verbindung zu " + hostAddress
                            + ". Ist das Gastgeber-Tablet im selben WLAN und das Spiel dort geöffnet?";
                    notifyChanged();
                }
            }
        }, "client-connect");
        t.setDaemon(true);
        t.start();
    }

    private final Connection.Listener clientListener = new Connection.Listener() {
        @Override
        public void onMessage(Connection c, JSONObject msg) {
            String t = msg.optString("t");
            try {
                if ("lobby".equals(t)) {
                    synchronized (Session.this) {
                        lobby = msg.getJSONObject("lobby");
                    }
                    notifyChanged();
                } else if ("view".equals(t)) {
                    setView(msg);
                    notifyChanged();
                } else if ("err".equals(t)) {
                    notifyMessage(msg.optString("msg"));
                } else if ("reject".equals(t)) {
                    rejected = true;
                    status = msg.optString("msg");
                    notifyChanged();
                }
            } catch (JSONException ignored) {
            }
        }

        @Override
        public void onClosed(Connection c) {
            synchronized (Session.this) {
                if (c != hostConn) return;
                hostConn = null;
            }
            if (!closed && !rejected) status = "Verbindung zum Gastgeber verloren.";
            notifyChanged();
        }
    };

    public synchronized boolean isConnected() {
        return isHost || (hostConn != null && !hostConn.isClosed());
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

    /** Spielansicht für dieses Tablet (null = noch in der Lobby). */
    public synchronized Game view() {
        return view;
    }

    /** Welche Spieler an diesem Tablet sitzen (Menschen). */
    public synchronized boolean isMine(int player) {
        return player >= 0 && player < mine.length && mine[player];
    }

    public synchronized boolean isConnected(int player) {
        return player < 0 || player >= connected.length || connected[player];
    }

    /** Lobby-Einträge als Text: Name + Zusatz. */
    public synchronized List<String[]> lobbyPlayers() {
        List<String[]> r = new ArrayList<>();
        if (lobby != null) {
            JSONArray a = lobby.optJSONArray("players");
            for (int i = 0; a != null && i < a.length(); i++) {
                JSONObject p = a.optJSONObject(i);
                if (p == null) continue;
                r.add(new String[]{p.optString("name"), p.optBoolean("cpu") ? "Computer, " + Game.levelName(p.optInt("level", 2))
                        : p.optBoolean("host") ? "Gastgeber-Tablet" : "Tablet " + p.optString("dev")});
            }
        }
        return r;
    }

    public synchronized String lobbyRules() {
        if (lobby == null) return "";
        int l = lobby.optInt("length");
        return "Spieldauer: " + Game.LENGTH_NAME[Math.max(0, Math.min(2, l))]
                + " · Geld " + (lobby.optBoolean("open") ? "offen (alle sehen alles)" : "geheim");
    }

    /** Aktion eines Spielers an diesem Tablet. */
    public void act(int pid, String a, int v, String cards) {
        if (isHost) {
            String err = apply(myDevice, pid, a, v, cards);
            if (err != null) notifyMessage(err);
            return;
        }
        Connection c;
        synchronized (this) {
            c = hostConn;
        }
        if (c == null) {
            notifyMessage("Keine Verbindung zum Gastgeber.");
            return;
        }
        JSONObject m = new JSONObject();
        try {
            m.put("t", "act");
            m.put("pid", pid);
            m.put("a", a);
            m.put("v", v);
            m.put("c", cards == null ? "" : cards);
        } catch (JSONException ignored) {
        }
        c.send(m);
    }

    public void close() {
        closed = true;
        synchronized (this) {
            if (hostConn != null) {
                hostConn.send(simple("leave", ""));
                final Connection hc = hostConn;
                new Thread(new Runnable() {
                    @Override
                    public void run() {
                        try {
                            Thread.sleep(300);
                        } catch (InterruptedException ignored) {
                        }
                        hc.close();
                    }
                }).start();
            }
            for (Connection c : clients) c.close();
            clients.clear();
            if (server != null) {
                try {
                    server.close();
                } catch (IOException ignored) {
                }
            }
        }
    }

    private void notifyChanged() {
        poster.post(new Runnable() {
            @Override
            public void run() {
                Listener l = listener;
                if (l != null) l.onChanged();
            }
        });
    }

    private void notifyMessage(final String text) {
        poster.post(new Runnable() {
            @Override
            public void run() {
                Listener l = listener;
                if (l != null) l.onMessage(text);
            }
        });
    }

    static JSONObject simple(String t, String msg) {
        JSONObject o = new JSONObject();
        try {
            o.put("t", t);
            o.put("msg", msg);
        } catch (JSONException ignored) {
        }
        return o;
    }
}
