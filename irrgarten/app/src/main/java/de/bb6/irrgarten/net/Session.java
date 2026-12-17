package de.bb6.irrgarten.net;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.ArrayList;
import java.util.List;

import de.bb6.irrgarten.game.Game;

/**
 * Ein Spiel über WLAN – als Gastgeber (hat den echten Spielstand und den Server)
 * oder als Mitspieler (zeigt nur an, was der Gastgeber schickt).
 * An jedem Tablet können ein oder mehrere Spieler sitzen (gemischtes Spiel);
 * beim Gastgeber auch Computer-Spieler.
 * Jedes Tablet bekommt nur die Zielkarten seiner eigenen Spieler.
 * Diese Klasse kennt kein Android, damit sie auch am PC getestet werden kann.
 */
public class Session {

    public static final int MAX_PLAYERS = 4;

    public interface Listener {
        void onChanged();

        void onMessage(String text);
    }

    public interface Poster {
        void post(Runnable r);
    }

    public final boolean isHost;
    public final String myDevice;
    private final Poster poster;
    private volatile Listener listener;
    private volatile boolean closed;

    // ---- Gastgeber
    private final List<String> lobbyNames = new ArrayList<>();
    private final List<String> lobbyDevices = new ArrayList<>();
    private final List<Boolean> lobbyComp = new ArrayList<>();
    private int cardsEach;
    private boolean returnHome;
    private long seed;
    private Game game;
    private String[] devices;
    private final List<Connection> clients = new ArrayList<>();
    private ServerSocket server;

    // ---- Mitspieler
    private Connection hostConn;
    private String hostAddress;
    private String[] myNames;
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

    public static Session host(String[] names, boolean[] computer, int cardsEach, boolean returnHome, long seed,
                               String device, Poster poster, int port) throws IOException {
        Session s = new Session(true, device, poster);
        s.cardsEach = cardsEach;
        s.returnHome = returnHome;
        s.seed = seed;
        for (int i = 0; i < names.length && i < MAX_PLAYERS; i++) {
            s.lobbyNames.add(s.unique(names[i]));
            s.lobbyDevices.add(device);
            s.lobbyComp.add(computer != null && computer[i]);
        }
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
                for (int i = 0; a != null && i < a.length(); i++) names.add(a.optString(i).trim());
                if (names.isEmpty()) names.add(msg.optString("name").trim());
                hello(c, msg.optString("dev"), names);
            } else if ("act".equals(t)) {
                String dev = (String) c.tag;
                if (dev == null) return;
                String err = apply(dev, msg.optString("a"), msg.optInt("v", -1));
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
        for (int i = lobbyDevices.size() - 1; i >= 0; i--) {
            if (lobbyDevices.get(i).equals(dev)) {
                lobbyDevices.remove(i);
                lobbyNames.remove(i);
                lobbyComp.remove(i);
            }
        }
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
                if (lobbyNames.size() + names.size() > MAX_PLAYERS) {
                    int free = MAX_PLAYERS - lobbyNames.size();
                    c.send(simple("reject", "Es können höchstens " + MAX_PLAYERS + " Spieler mitspielen. "
                            + (free <= 0 ? "Alle Plätze sind schon besetzt." : "Es ist nur noch Platz für " + free + ".")));
                    c.closeAfterSend();
                    rebuildLobby();
                    return;
                }
                for (String n : names) {
                    lobbyNames.add(unique(n.isEmpty() ? "Spieler" : n));
                    lobbyDevices.add(dev);
                    lobbyComp.add(false);
                }
                rebuildLobby();
            } else {
                boolean known = false;
                for (String d : devices) if (d.equals(dev)) known = true;
                if (!known) {
                    c.send(simple("reject", "Das Spiel läuft schon. Neue Spieler können erst in der nächsten Runde mitmachen."));
                    c.closeAfterSend();
                    return;
                }
            }
            c.tag = dev;
        }
        broadcast();
    }

    private String unique(String name) {
        String n = name;
        int k = 2;
        while (true) {
            boolean taken = false;
            for (String e : lobbyNames) if (e.equalsIgnoreCase(n)) taken = true;
            if (!taken) return n;
            n = name + " " + k++;
        }
    }

    private void rebuildLobby() {
        try {
            JSONObject o = new JSONObject();
            o.put("names", new JSONArray(lobbyNames));
            JSONArray tab = new JSONArray(), comp = new JSONArray();
            List<String> seen = new ArrayList<>();
            seen.add(myDevice);
            for (int i = 0; i < lobbyDevices.size(); i++) {
                String d = lobbyDevices.get(i);
                if (!seen.contains(d)) seen.add(d);
                tab.put(seen.indexOf(d) + 1);
                comp.put(lobbyComp.get(i));
            }
            o.put("tab", tab);
            o.put("comp", comp);
            o.put("each", cardsEach);
            o.put("home", returnHome);
            lobby = o;
        } catch (JSONException ignored) {
        }
    }

    public synchronized boolean canStart() {
        return lobbyNames.size() >= 2;
    }

    /** Startet das Spiel (auch eine neue Runde mit denselben Spielern). */
    public void startGame() {
        synchronized (this) {
            if (lobbyNames.size() < 2) return;
            if (game != null && game.phase != Game.OVER) return;
            boolean[] comp = new boolean[lobbyComp.size()];
            for (int i = 0; i < comp.length; i++) comp[i] = lobbyComp.get(i);
            game = new Game(lobbyNames.toArray(new String[0]), comp, cardsEach, returnHome, seed);
            seed = System.nanoTime();
            devices = lobbyDevices.toArray(new String[0]);
        }
        broadcast();
    }

    private String apply(String dev, String a, int v) {
        synchronized (this) {
            if (game == null) return "Das Spiel hat noch nicht begonnen.";
            if (!devices[game.current].equals(dev)) return "Dieser Spieler sitzt nicht an deinem Tablet.";
            boolean ok;
            switch (a) {
                case "rot":
                    ok = game.rotateSpare();
                    break;
                case "push":
                    ok = game.push(v);
                    break;
                case "move":
                    ok = game.move(v);
                    break;
                default:
                    ok = false;
            }
            if (!ok) return "Das geht gerade nicht.";
        }
        broadcast();
        return null;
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
        JSONArray mineArr = new JSONArray();
        for (int i = 0; i < devices.length; i++) {
            vis[i] = devices[i].equals(dev);
            mineArr.put(vis[i]);
        }
        JSONObject m = new JSONObject();
        m.put("t", "view");
        m.put("game", game.toJsonFor(vis));
        m.put("mine", mineArr);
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

    public static Session join(String address, String[] names, String device, Poster poster) {
        Session s = new Session(false, device, poster);
        s.hostAddress = address;
        s.myNames = names;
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
                    JSONArray n = new JSONArray();
                    for (String s : myNames) n.put(s);
                    hello.put("names", n);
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

    /** Sitzt dieser Spieler an diesem Tablet? */
    public synchronized boolean isMine(int player) {
        return player >= 0 && player < mine.length && mine[player];
    }

    public synchronized boolean isConnected(int player) {
        return player < 0 || player >= connected.length || connected[player];
    }

    public synchronized List<String> lobbyNames() {
        List<String> r = new ArrayList<>();
        if (lobby != null) {
            JSONArray a = lobby.optJSONArray("names");
            for (int i = 0; a != null && i < a.length(); i++) r.add(a.optString(i));
        }
        return r;
    }

    /** Nummer des Tablets (1 = Gastgeber) für jeden Lobby-Eintrag. */
    public synchronized int lobbyTablet(int i) {
        JSONArray a = lobby != null ? lobby.optJSONArray("tab") : null;
        return a != null ? a.optInt(i, 0) : 0;
    }

    public synchronized boolean lobbyComputer(int i) {
        JSONArray a = lobby != null ? lobby.optJSONArray("comp") : null;
        return a != null && a.optBoolean(i);
    }

    public synchronized String lobbyRules() {
        if (lobby == null) return "";
        int e = lobby.optInt("each");
        return "Karten pro Spieler: " + (e == 0 ? "alle verteilen" : String.valueOf(e))
                + " · Zum Schluss zurück zur Startecke: " + (lobby.optBoolean("home") ? "ja" : "nein");
    }

    /** Aktion eines Spielers an diesem Tablet. */
    public void act(String a, int v) {
        if (isHost) {
            String err = apply(myDevice, a, v);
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
            m.put("a", a);
            m.put("v", v);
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
