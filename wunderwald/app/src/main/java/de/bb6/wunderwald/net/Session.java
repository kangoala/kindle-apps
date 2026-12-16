package de.bb6.wunderwald.net;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.ArrayList;
import java.util.List;

import de.bb6.wunderwald.game.Game;

/**
 * Ein Spiel über WLAN – als Gastgeber (hat den echten Spielstand und den Server)
 * oder als Mitspieler (zeigt nur an, was der Gastgeber schickt).
 * Jedes Tablet bekommt nur die Schätze zu sehen, die es sehen darf.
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
    public final String myDevice;
    private final Poster poster;
    private volatile Listener listener;
    private volatile boolean closed;

    // ---- Gastgeber
    private final List<String> lobbyNames = new ArrayList<>();
    private final List<String> lobbyDevices = new ArrayList<>();
    private int goal;
    private boolean knockOut, split;
    private int paschMode;
    private long seed;
    private int cpuCount, cpuLevel;
    private volatile boolean aiPending;
    public static final String CPU = "cpu";
    public static final String[] CPU_NAMES = {"Kobold", "Fee", "Zwerg", "Hexe", "Riese"};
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
    private int[] mine = new int[0];
    private boolean[] connected = new boolean[0];
    private JSONObject lobby;

    private Session(boolean isHost, String device, Poster poster) {
        this.isHost = isHost;
        this.myDevice = device;
        this.poster = poster;
    }

    // ================================================================ Gastgeber

    public static Session host(List<String> myNames, int cpuCount, int cpuLevel, int goal, boolean knockOut,
                               int paschMode, boolean split, long seed, String device, Poster poster, int port) throws IOException {
        Session s = new Session(true, device, poster);
        s.cpuCount = cpuCount;
        s.cpuLevel = cpuLevel;
        s.goal = goal;
        s.knockOut = knockOut;
        s.paschMode = paschMode;
        s.split = split;
        s.seed = seed;
        for (String n : myNames) {
            s.lobbyNames.add(s.unique(n));
            s.lobbyDevices.add(device);
        }
        for (int i = 0; i < cpuCount; i++) {
            s.lobbyNames.add(s.unique(CPU_NAMES[i % CPU_NAMES.length]));
            s.lobbyDevices.add(CPU);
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
                JSONArray na = msg.optJSONArray("names");
                for (int i = 0; na != null && i < na.length(); i++) names.add(na.optString(i).trim());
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
                    for (int i = lobbyDevices.size() - 1; i >= 0; i--) {
                        if (lobbyDevices.get(i).equals(dev)) {
                            lobbyDevices.remove(i);
                            lobbyNames.remove(i);
                        }
                    }
                    rebuildLobby();
                }
            }
            broadcast();
        }
    };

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
                for (int i = lobbyDevices.size() - 1; i >= 0; i--) {
                    if (lobbyDevices.get(i).equals(dev)) {
                        lobbyDevices.remove(i);
                        lobbyNames.remove(i);
                    }
                }
                if (lobbyNames.size() + names.size() > 6) {
                    c.send(simple("reject", "Zu viele Spieler: Es können höchstens 6 mitspielen (schon dabei: "
                            + lobbyNames.size() + ")."));
                    c.closeAfterSend();
                    rebuildLobby();
                    return;
                }
                int at = lobbyDevices.indexOf(CPU);
                if (at < 0) at = lobbyDevices.size();
                for (String name : names) {
                    lobbyNames.add(at, unique(name.isEmpty() ? "Spieler" : name));
                    lobbyDevices.add(at, dev);
                    at++;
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
            // Tablet-Nummer je Spieler: 0 = Gastgeber, dann in Reihenfolge des Beitritts
            List<String> tablets = new ArrayList<>();
            tablets.add(myDevice);
            JSONArray tab = new JSONArray();
            for (String d : lobbyDevices) {
                if (CPU.equals(d)) {
                    tab.put(-2);
                    continue;
                }
                if (!tablets.contains(d)) tablets.add(d);
                tab.put(tablets.indexOf(d));
            }
            o.put("tab", tab);
            o.put("goal", goal);
            o.put("knock", knockOut);
            o.put("pasch", paschMode);
            o.put("split", split);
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
            boolean[] cp = new boolean[lobbyNames.size()];
            for (int i = 0; i < cp.length; i++) cp[i] = CPU.equals(lobbyDevices.get(i));
            game = new Game(lobbyNames.toArray(new String[0]), cp, cpuLevel, goal, knockOut, paschMode, split, seed);
            seed = System.nanoTime();
            devices = lobbyDevices.toArray(new String[0]);
        }
        broadcast();
    }

    private String apply(String dev, String a, int v) {
        synchronized (this) {
            if (game == null) return "Das Spiel hat noch nicht begonnen.";
            if (!devices[game.current].equals(dev)) return "Du bist gerade nicht dran.";
            boolean ok;
            switch (a) {
                case "roll":
                    ok = game.phase == Game.ROLL;
                    game.roll();
                    break;
                case "move":
                    ok = game.moveTo(v);
                    break;
                case "pasch":
                    ok = game.usePasch();
                    break;
                case "cancel":
                    ok = game.phase == Game.PEEK_ANY || game.phase == Game.JUMP;
                    game.cancelPasch();
                    break;
                case "swap":
                    ok = game.swapCard();
                    break;
                case "jump":
                    ok = game.useJump();
                    break;
                case "die":
                    ok = game.selectDie(v);
                    break;
                case "skip":
                    ok = game.skipRest();
                    break;
                case "tree":
                    ok = game.chooseTree(v);
                    break;
                case "done":
                    ok = game.phase == Game.PEEK || game.phase == Game.REVEAL;
                    game.done();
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
                        conn[i] = devices[i].equals(myDevice) || CPU.equals(devices[i]);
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
        scheduleComputer();
    }

    /** Gastgeber: lässt Computer-Mitspieler nach einer kleinen Pause ziehen. */
    private void scheduleComputer() {
        final long delay;
        synchronized (this) {
            if (!isHost || closed || game == null || aiPending || game.phase == Game.OVER
                    || !game.isComputer(game.current)) return;
            aiPending = true;
            delay = game.phase == Game.REVEAL ? 2600 : game.phase == Game.ROLL ? 900 : 1300;
        }
        Thread t = new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    Thread.sleep(delay);
                } catch (InterruptedException ignored) {
                }
                synchronized (Session.this) {
                    aiPending = false;
                    if (closed || game == null) return;
                    if (game.isComputer(game.current)) game.computerStep();
                }
                broadcast();
            }
        }, "computer");
        t.setDaemon(true);
        t.start();
    }

    private JSONObject viewMessage(String dev, boolean[] conn) throws JSONException {
        JSONObject m = new JSONObject();
        m.put("t", "view");
        // Ein Tablet sieht einen Schatz nur, wenn der Spieler am Zug an diesem Tablet sitzt
        m.put("game", game.toJsonFor(devices[game.current].equals(dev) ? game.current : -1));
        JSONArray mine = new JSONArray();
        for (int i = 0; i < devices.length; i++) if (devices[i].equals(dev)) mine.put(i);
        m.put("mine", mine);
        JSONArray c = new JSONArray();
        for (boolean b : conn) c.put(b);
        m.put("conn", c);
        return m;
    }

    private synchronized void setView(JSONObject m) throws JSONException {
        view = Game.fromJson(m.getJSONObject("game"));
        JSONArray mi = m.getJSONArray("mine");
        mine = new int[mi.length()];
        for (int i = 0; i < mine.length; i++) mine[i] = mi.getInt(i);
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

    /** Erste Spielernummer dieses Tablets (-1 = keine). */
    public synchronized int me() {
        return mine.length > 0 ? mine[0] : -1;
    }

    /** Sitzt dieser Spieler an diesem Tablet? */
    public synchronized boolean isMine(int player) {
        for (int m : mine) if (m == player) return true;
        return false;
    }

    /** Wie viele Spieler sitzen an diesem Tablet? */
    public synchronized int mineCount() {
        return mine.length;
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

    /** Tablet-Nummer je Lobby-Spieler (0 = Gastgeber). */
    public synchronized List<Integer> lobbyTablets() {
        List<Integer> r = new ArrayList<>();
        JSONArray a = lobby == null ? null : lobby.optJSONArray("tab");
        for (int i = 0; a != null && i < a.length(); i++) r.add(a.optInt(i));
        return r;
    }

    public synchronized String lobbyRules() {
        if (lobby == null) return "";
        int g = lobby.optInt("goal");
        return "Sieg: " + (g == 0 ? "meiste Karten, wenn alle vergeben sind" : "zuerst " + g + " Karten")
                + " · Hinauswerfen " + (lobby.optBoolean("knock") ? "an" : "aus")
                + " · Pasch: " + paschText(lobby.optInt("pasch"))
                + " · Würfel " + (lobby.optBoolean("split") ? "einzeln" : "frei wählbar");
    }

    public static String paschText(int m) {
        return m == Game.PASCH_PEEK ? "Baum ansehen" : m == Game.PASCH_SWAP_JUMP ? "Karte tauschen oder springen" : "aus";
    }

    /** Aktion des Spielers an diesem Tablet. */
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
