package de.bb6.grips.net;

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
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.Set;

import de.bb6.grips.game.BotBrain;
import de.bb6.grips.game.Game;
import de.bb6.grips.game.Questions;

/**
 * Ein Spiel über WLAN – als Gastgeber (hat den echten Spielstand und den Server)
 * oder als Mitspieler (zeigt nur an, was der Gastgeber schickt).
 * Wer gerade antwortet, bekommt die Lösung erst nach dem Antworten zu sehen.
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
    private final List<Integer> lobbyBots = new ArrayList<>();
    private ScheduledExecutorService botTimer;
    private String botKey = "";
    private final Random botRnd = new Random();
    private int goal;
    private boolean finale, choice, again;
    private Questions bank;
    private Set<String> seen;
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
    private int me = -1;
    private boolean[] mine = new boolean[0];
    private boolean[] connected = new boolean[0];
    private JSONObject lobby;

    private Session(boolean isHost, String device, Poster poster) {
        this.isHost = isHost;
        this.myDevice = device;
        this.poster = poster;
    }

    // ================================================================ Gastgeber

    public static Session host(List<String> myNames, List<Integer> myBots, int goal, boolean finale, boolean choice, boolean again, long seed,
                               Questions bank, Set<String> seen,
                               String device, Poster poster, int port) throws IOException {
        Session s = new Session(true, device, poster);
        s.goal = goal;
        s.finale = finale;
        s.choice = choice;
        s.again = again;
        s.bank = bank;
        s.seen = seen;
        s.seed = seed;
        for (String n : myNames) {
            if (s.lobbyNames.size() >= 6) break;
            s.lobbyBots.add(myBots != null && s.lobbyNames.size() < myBots.size() ? myBots.get(s.lobbyNames.size()) : 0);
            s.lobbyNames.add(s.unique(n.trim().isEmpty() ? "Spieler" : n.trim()));
            s.lobbyDevices.add(device);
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
                            lobbyBots.remove(i);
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
                        lobbyBots.remove(i);
                    }
                }
                if (lobbyNames.size() + names.size() > 6) {
                    int free = 6 - lobbyNames.size();
                    c.send(simple("reject", "Es können höchstens 6 Spieler mitspielen. "
                            + (free <= 0 ? "Es ist kein Platz mehr frei." : "Von diesem Tablet können noch " + free + " mitmachen.")));
                    c.closeAfterSend();
                    rebuildLobby();
                    return;
                }
                for (String name : names) {
                    lobbyNames.add(unique(name.isEmpty() ? "Spieler" : name));
                    lobbyDevices.add(dev);
                    lobbyBots.add(0);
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
            JSONArray tab = new JSONArray();
            List<String> order = new ArrayList<>();
            for (String d : lobbyDevices) {
                if (!order.contains(d)) order.add(d);
                tab.put(order.indexOf(d));
            }
            o.put("tablet", tab);
            JSONArray bots = new JSONArray();
            for (int b : lobbyBots) bots.put(b);
            o.put("bot", bots);
            o.put("goal", goal);
            o.put("finale", finale);
            o.put("choice", choice);
            o.put("again", again);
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
            int[] bots = new int[lobbyBots.size()];
            for (int i = 0; i < bots.length; i++) bots[i] = lobbyBots.get(i);
            game = new Game(lobbyNames.toArray(new String[0]), bots, goal, finale, choice, again, seed, bank, seen);
            seed = System.nanoTime();
            devices = lobbyDevices.toArray(new String[0]);
        }
        broadcast();
    }

    private String apply(String dev, String a, int v) {
        synchronized (this) {
            if (game == null) return "Das Spiel hat noch nicht begonnen.";
            if ("cat".equals(a)) {
                int who = game.chooser >= 0 ? game.chooser : game.current;
                if (!devices[who].equals(dev)) return "Den Themenbereich sucht " + game.names[who] + " aus.";
            } else if (!devices[game.current].equals(dev)) {
                return "Du bist gerade nicht dran.";
            }
            boolean ok;
            switch (a) {
                case "roll":
                    ok = game.roll();
                    break;
                case "move":
                    ok = game.moveTo(v);
                    break;
                case "cat":
                    ok = game.chooseCat(v);
                    break;
                case "answer":
                    ok = game.answer(v);
                    break;
                case "reveal":
                    ok = game.reveal();
                    break;
                case "judge":
                    ok = game.judge(v == 1);
                    break;
                case "done":
                    ok = game.done();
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
        scheduleBot();
    }

    /** Lässt Computer-Mitspieler (auf dem Gastgeber-Tablet) nach einer kurzen Pause handeln. */
    private void scheduleBot() {
        final String key;
        final int delay;
        synchronized (this) {
            if (!isHost || closed || game == null || BotBrain.actor(game) < 0) return;
            key = botState();
            if (key.equals(botKey)) return;
            botKey = key;
            delay = BotBrain.delay(game);
            if (botTimer == null) botTimer = Executors.newSingleThreadScheduledExecutor();
        }
        try {
            botTimer.schedule(new Runnable() {
                @Override
                public void run() {
                    Object[] step;
                    String dev;
                    synchronized (Session.this) {
                        if (closed || game == null || !key.equals(botState())) return;
                        step = BotBrain.next(game, botRnd);
                        int who = BotBrain.actor(game);
                        if (step == null || who < 0) return;
                        dev = devices[who];
                    }
                    apply(dev, (String) step[0], (Integer) step[1]);
                }
            }, delay, TimeUnit.MILLISECONDS);
        } catch (Exception ignored) {
            // Zeitgeber schon beendet
        }
    }

    private String botState() {
        return game.turns + "/" + game.phase + "/" + game.current + "/" + game.chooser + "/" + game.die + "/"
                + game.pos[game.current] + "/" + game.qRevealed + "/" + game.qText.hashCode();
    }

    private int indexOf(String dev) {
        for (int i = 0; i < devices.length; i++) if (devices[i].equals(dev)) return i;
        return -1;
    }

    private JSONObject viewMessage(String dev, boolean[] conn) throws JSONException {
        JSONObject m = new JSONObject();
        m.put("t", "view");
        m.put("game", game.toJsonFor(devices[game.current].equals(dev)));
        JSONArray own = new JSONArray();
        for (int i = 0; i < devices.length; i++) own.put(devices[i].equals(dev));
        m.put("mine", own);
        m.put("me", indexOf(dev));
        JSONArray c = new JSONArray();
        for (boolean b : conn) c.put(b);
        m.put("conn", c);
        return m;
    }

    private synchronized void setView(JSONObject m) throws JSONException {
        view = Game.fromJson(m.getJSONObject("game"));
        me = m.getInt("me");
        JSONArray own = m.getJSONArray("mine");
        mine = new boolean[own.length()];
        for (int i = 0; i < mine.length; i++) mine[i] = own.getBoolean(i);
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
                    hello.put("name", myNames.get(0));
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

    /** Erste Spielernummer dieses Tablets. */
    public synchronized int me() {
        return me;
    }

    /** Gehört dieser Spieler zu diesem Tablet? */
    public synchronized boolean owns(int player) {
        return player >= 0 && player < mine.length && mine[player];
    }

    /** Wie viele Spieler sitzen an diesem Tablet? */
    public synchronized int ownCount() {
        int n = 0;
        for (boolean b : mine) if (b) n++;
        return n;
    }

    /** Tablet-Nummer je Lobby-Eintrag (0 = Gastgeber). */
    public synchronized List<Integer> lobbyBots() {
        List<Integer> r = new ArrayList<>();
        if (lobby != null) {
            JSONArray a = lobby.optJSONArray("bot");
            for (int i = 0; a != null && i < a.length(); i++) r.add(a.optInt(i));
        }
        return r;
    }

    public synchronized List<Integer> lobbyTablets() {
        List<Integer> r = new ArrayList<>();
        if (lobby != null) {
            JSONArray a = lobby.optJSONArray("tablet");
            for (int i = 0; a != null && i < a.length(); i++) r.add(a.optInt(i));
        }
        return r;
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

    public synchronized String lobbyRules() {
        if (lobby == null) return "";
        int g = lobby.optInt("goal");
        return g + " Wissenssteine" + (lobby.optBoolean("finale") ? " + Finalfrage" : "")
                + " · " + (lobby.optBoolean("choice") ? "4 Antworten zur Auswahl" : "offene Antworten")
                + " · Richtig = nochmal würfeln: " + (lobby.optBoolean("again") ? "ja" : "nein");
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
            if (botTimer != null) botTimer.shutdownNow();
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
