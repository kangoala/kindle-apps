package de.bb6.staedtereise.net;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.ArrayList;
import java.util.List;

import de.bb6.staedtereise.game.Config;
import de.bb6.staedtereise.game.Engine;

/**
 * Hält eine laufende Partie – entweder als Gastgeber (mit Spiellogik und Server)
 * oder als Mitspieler (nur Verbindung zum Gastgeber).
 * Diese Klasse kennt kein Android, damit sie auch am PC getestet werden kann.
 */
public class GameSession {

    public interface Listener {
        /** Lobby oder Spielstand hat sich geändert. */
        void onChanged();

        /** Eine Meldung für den Benutzer (z. B. "Du bist nicht am Zug"). */
        void onMessage(String text);
    }

    /** Führt Code im UI-Thread aus (bei Android über einen Handler). */
    public interface Poster {
        void post(Runnable r);
    }

    public static class LobbyEntry {
        public final String name;
        public final String device;
        public boolean connected = true;
        public int bot; // 0 = Mensch, 1/2 = Computer

        LobbyEntry(String name, String device) {
            this.name = name;
            this.device = device;
        }

        LobbyEntry(String name, int bot) {
            this.name = name;
            this.device = COMPUTER;
            this.bot = bot;
        }
    }

    /** Geräte-Kennung der Computer-Mitspieler (sie gehören keinem Tablet). */
    public static final String COMPUTER = "computer";

    public final boolean isHost;
    public final String myDevice;
    private final Poster poster;
    private volatile Listener listener;

    // ---- Gastgeber
    public Config config;
    /** Nur für automatische Tests: feste Verteilung der Karten. */
    public long testSeed = 0;
    private Engine engine;
    private final List<LobbyEntry> lobby = new ArrayList<>();
    private final List<Connection> clients = new ArrayList<>();
    private ServerSocket server;

    // ---- Mitspieler
    private Connection hostConn;
    private String hostAddress;
    private String myName;
    private volatile String status = "";
    private volatile boolean rejected = false;

    // ---- Gemeinsam: letzte bekannte Ansicht
    private JSONObject view;      // Spielansicht (null = noch in der Lobby)
    private JSONObject lobbyView; // Lobby-Ansicht
    private volatile boolean closed = false;

    private GameSession(boolean isHost, String myDevice, Poster poster) {
        this.isHost = isHost;
        this.myDevice = myDevice;
        this.poster = poster;
    }

    // ================================================================= Gastgeber

    public static GameSession host(Config cfg, List<String> localNames, int[] bots, boolean network, String device, Poster poster) throws IOException {
        GameSession s = new GameSession(true, device, poster);
        s.config = cfg;
        for (int i = 0; i < localNames.size(); i++) {
            String n = s.uniqueName(localNames.get(i));
            int bot = bots != null && i < bots.length ? bots[i] : 0;
            s.lobby.add(bot > 0 ? new LobbyEntry(n, bot) : new LobbyEntry(n, device));
        }
        if (network) s.startServer(Connection.PORT);
        s.rebuildLobbyView();
        return s;
    }

    /** Server nur starten, wenn wirklich übers WLAN gespielt wird. */
    public void startNetwork() throws IOException {
        if (server == null) startServer(Connection.PORT);
    }

    public boolean networkOpen() {
        return server != null;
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
                        synchronized (GameSession.this) {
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

    public int port() {
        return server != null ? server.getLocalPort() : Connection.PORT;
    }

    private final Connection.Listener hostListener = new Connection.Listener() {
        @Override
        public void onMessage(Connection c, JSONObject msg) {
            String t = msg.optString("t");
            if ("hello".equals(t)) {
                handleHello(c, msg.optString("dev"), msg.optString("name").trim());
            } else if ("act".equals(t)) {
                String dev = (String) c.tag;
                if (dev == null) return;
                String err = applyAction(dev, msg);
                if (err != null) {
                    c.send(simple("err", err));
                }
            } else if ("leave".equals(t)) {
                c.close();
            }
        }

        @Override
        public void onClosed(Connection c) {
            synchronized (GameSession.this) {
                clients.remove(c);
                String dev = (String) c.tag;
                if (dev != null && !hasOtherConnection(dev, c)) {
                    if (engine == null) {
                        // In der Lobby: Spieler einfach entfernen
                        for (int i = lobby.size() - 1; i >= 0; i--) {
                            if (lobby.get(i).device.equals(dev)) lobby.remove(i);
                        }
                        rebuildLobbyView();
                    } else {
                        for (Engine.Player p : engine.players) if (p.device.equals(dev)) p.connected = false;
                    }
                }
            }
            broadcast();
        }
    };

    private boolean hasOtherConnection(String dev, Connection except) {
        for (Connection o : clients) if (o != except && dev.equals(o.tag)) return true;
        return false;
    }

    private void handleHello(Connection c, String dev, String name) {
        if (dev.isEmpty()) {
            c.send(simple("reject", "Ungültige Anmeldung."));
            c.closeAfterSend();
            return;
        }
        synchronized (this) {
            if (dev.equals(myDevice)) {
                c.send(simple("reject", "Das ist das Gastgeber-Tablet selbst."));
                c.closeAfterSend();
                return;
            }
            // Alte Verbindung desselben Tablets schließen
            for (Connection o : new ArrayList<>(clients)) {
                if (o != c && dev.equals(o.tag)) {
                    o.tag = null;
                    o.close();
                }
            }
            if (engine == null) {
                // Ein Tablet kann mehrere Spieler mitbringen (Namen durch Zeilenumbruch getrennt)
                List<String> names = new ArrayList<>();
                for (String n : name.split("\n")) if (!n.trim().isEmpty()) names.add(n.trim());
                if (names.isEmpty()) names.add("Spieler");
                for (int i = lobby.size() - 1; i >= 0; i--) if (lobby.get(i).device.equals(dev)) lobby.remove(i);
                if (lobby.size() + names.size() > Engine.MAX_PLAYERS) {
                    c.send(simple("reject", "Es können höchstens " + Engine.MAX_PLAYERS + " Spieler mitspielen. Noch frei: "
                            + Math.max(0, Engine.MAX_PLAYERS - lobby.size()) + "."));
                    c.closeAfterSend();
                    rebuildLobbyView();
                    return;
                }
                for (String n : names) lobby.add(new LobbyEntry(uniqueName(n), dev));
                c.tag = dev;
                rebuildLobbyView();
            } else {
                boolean known = false;
                for (Engine.Player p : engine.players) {
                    if (p.device.equals(dev)) {
                        p.connected = true;
                        known = true;
                    }
                }
                if (!known) {
                    c.send(simple("reject", "Das Spiel läuft bereits. Neue Spieler können erst beim nächsten Spiel mitmachen."));
                    c.closeAfterSend();
                    return;
                }
                c.tag = dev;
            }
        }
        broadcast();
    }

    private String uniqueName(String name) {
        String n = name;
        int k = 2;
        while (true) {
            boolean taken = false;
            for (LobbyEntry e : lobby) if (e.name.equalsIgnoreCase(n)) taken = true;
            if (!taken) return n;
            n = name + " " + k++;
        }
    }

    private void rebuildLobbyView() {
        try {
            JSONObject o = new JSONObject();
            JSONArray ps = new JSONArray();
            for (LobbyEntry e : lobby) {
                JSONObject p = new JSONObject();
                p.put("name", e.name);
                p.put("host", e.device.equals(myDevice));
                p.put("bot", e.bot);
                ps.put(p);
            }
            o.put("players", ps);
            o.put("config", config.toJson());
            lobbyView = o;
        } catch (JSONException ignored) {
        }
    }

    public synchronized List<LobbyEntry> lobbyPlayers() {
        return new ArrayList<>(lobby);
    }

    public synchronized boolean canStart() {
        return engine == null && lobby.size() >= 2;
    }

    public void startGame() {
        synchronized (this) {
            if (engine != null) return;
            List<String[]> ps = new ArrayList<>();
            List<LobbyEntry> order = new ArrayList<>(lobby);
            if (testSeed == 0) java.util.Collections.shuffle(order); // zufällige Reihenfolge
            for (LobbyEntry e : order) ps.add(new String[]{e.name, e.device, String.valueOf(e.bot)});
            engine = new Engine(config, ps, testSeed != 0 ? testSeed : System.nanoTime());
        }
        broadcast();
    }

    /** Nur für den Emulator-Test. */
    public void testQuiz() {
        synchronized (this) {
            if (engine != null) engine.testQuiz();
        }
        broadcast();
    }

    /** Gastgeber: gespeichertes Spiel (nur Spieler an diesem Tablet) fortsetzen. */
    public static GameSession resume(Engine e, String device, Poster poster) {
        GameSession s = new GameSession(true, device, poster);
        s.config = e.config;
        s.engine = e;
        for (Engine.Player p : e.players) s.lobby.add(p.bot > 0 ? new LobbyEntry(p.name, p.bot) : new LobbyEntry(p.name, p.device));
        s.rebuildLobbyView();
        s.broadcast();
        return s;
    }

    /** Spielstand zum Speichern (nur Gastgeber), sonst null. */
    public synchronized JSONObject saveState() {
        try {
            return engine != null && !Engine.OVER.equals(engine.phase) ? engine.toJson() : null;
        } catch (JSONException e) {
            return null;
        }
    }

    /** Spielen alle Spieler an diesem einen Tablet? */
    public synchronized boolean allLocal() {
        for (LobbyEntry e : lobby) if (!e.device.equals(myDevice)) return false;
        return true;
    }

    /** Gastgeber: Spieler aus der Lobby entfernen (nur eigene oder getrennte). */
    public void removeLobbyPlayer(int index) {
        synchronized (this) {
            if (engine != null || index < 0 || index >= lobby.size()) return;
            lobby.remove(index);
            rebuildLobbyView();
        }
        broadcast();
    }

    /** Gastgeber: Computer-Mitspieler hinzufügen (Stufe 1 gemütlich, 2 schlau). */
    public void addComputer(int level) {
        synchronized (this) {
            if (engine != null || lobby.size() >= Engine.MAX_PLAYERS) return;
            int n = 1;
            for (LobbyEntry e : lobby) if (e.bot > 0) n++;
            lobby.add(new LobbyEntry(uniqueName("Computer " + n), level));
            rebuildLobbyView();
        }
        broadcast();
    }

    /** Gastgeber: weiteren Spieler an diesem Tablet hinzufügen. */
    public void addLocalPlayer(String name) {
        synchronized (this) {
            if (engine != null || lobby.size() >= Engine.MAX_PLAYERS) return;
            lobby.add(new LobbyEntry(uniqueName(name), myDevice));
            rebuildLobbyView();
        }
        broadcast();
    }

    /** Gastgeber: Spiel vorzeitig beenden. */
    public void endGameNow() {
        synchronized (this) {
            if (engine != null) engine.forceEnd();
        }
        broadcast();
    }

    /** Wendet eine Aktion an. Gibt eine Fehlermeldung zurück oder null. */
    private String applyAction(String dev, JSONObject a) {
        String err = null;
        synchronized (this) {
            if (engine == null) return "Das Spiel hat noch nicht begonnen.";
            int pid = a.optInt("pid", -1);
            Engine.Player p = engine.player(pid);
            if (p == null || !p.device.equals(dev)) return "Dieser Spieler gehört nicht zu deinem Tablet.";
            try {
                String what = a.optString("a");
                switch (what) {
                    case "roll":
                        if (a.has("fixed")) engine.rollFixed(pid, a.optInt("fixed"));
                        else engine.roll(pid);
                        break;
                    case "move":
                        engine.move(pid, a.optInt("node", -1));
                        break;
                    case "fly":
                        engine.fly(pid, a.optInt("city", -1));
                        break;
                    case "answer":
                        engine.answer(pid, a.optInt("choice", -1));
                        break;
                    default:
                        err = "Unbekannte Aktion.";
                }
            } catch (Engine.RuleException e) {
                err = e.getMessage();
            }
        }
        if (err == null) broadcast();
        return err;
    }

    /** Schickt allen Tablets den neuen Stand und aktualisiert die eigene Anzeige. */
    private void broadcast() {
        List<Connection> targets;
        synchronized (this) {
            targets = new ArrayList<>(clients);
            try {
                if (engine != null) {
                    view = engine.view(myDevice);
                    for (Connection c : targets) {
                        if (c.tag == null) continue;
                        JSONObject m = new JSONObject();
                        m.put("t", "view");
                        m.put("view", engine.view((String) c.tag));
                        c.send(m);
                    }
                } else if (lobbyView != null) {
                    JSONObject m = new JSONObject();
                    m.put("t", "lobby");
                    m.put("lobby", lobbyView);
                    for (Connection c : targets) if (c.tag != null) c.send(m);
                }
            } catch (JSONException ignored) {
            }
        }
        notifyChanged();
        scheduleComputer();
    }

    private volatile boolean botBusy = false;

    /** Ist ein Computer am Zug, spielt er nach einer kurzen Pause (damit man zusehen kann). */
    private void scheduleComputer() {
        if (!isHost || closed) return;
        synchronized (this) {
            if (engine == null || Engine.OVER.equals(engine.phase) || engine.currentPlayer().bot == 0 || botBusy) return;
            botBusy = true;
        }
        final long wait = Engine.QUIZ.equals(engine.phase) ? botDelay * 3
                : Engine.ROLL.equals(engine.phase) ? botDelay * 3 / 2 : botDelay;
        Thread t = new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    Thread.sleep(wait);
                } catch (InterruptedException ignored) {
                }
                boolean changed = false;
                synchronized (GameSession.this) {
                    botBusy = false;
                    if (!closed && engine != null && !Engine.OVER.equals(engine.phase) && engine.currentPlayer().bot > 0) {
                        try {
                            de.bb6.staedtereise.game.Ai.act(engine);
                            changed = true;
                        } catch (Engine.RuleException ignored) {
                        }
                    }
                }
                if (changed) broadcast();
            }
        }, "computer");
        t.setDaemon(true);
        t.start();
    }

    /** Pause vor jedem Computer-Schritt in Millisekunden. */
    public long botDelay = 1300;

    // ================================================================= Mitspieler

    public static GameSession join(String address, String name, String device, Poster poster) {
        GameSession s = new GameSession(false, device, poster);
        s.hostAddress = address;
        s.myName = name;
        s.connect();
        return s;
    }

    public String hostAddress() {
        return hostAddress;
    }

    /** (Neu) verbinden – läuft im Hintergrund. */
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
                    synchronized (GameSession.this) {
                        if (hostConn != null) hostConn.close();
                        hostConn = c;
                    }
                    c.start(clientListener);
                    JSONObject hello = new JSONObject();
                    hello.put("t", "hello");
                    hello.put("dev", myDevice);
                    hello.put("name", myName);
                    c.send(hello);
                    status = "";
                    notifyChanged();
                } catch (Exception e) {
                    status = "Keine Verbindung zu " + hostAddress + ". Ist das Gastgeber-Tablet im selben WLAN und die Lobby geöffnet?";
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
            if ("lobby".equals(t)) {
                synchronized (GameSession.this) {
                    lobbyView = msg.optJSONObject("lobby");
                }
                notifyChanged();
            } else if ("view".equals(t)) {
                synchronized (GameSession.this) {
                    view = msg.optJSONObject("view");
                }
                notifyChanged();
            } else if ("err".equals(t)) {
                notifyMessage(msg.optString("msg"));
            } else if ("reject".equals(t)) {
                rejected = true;
                status = msg.optString("msg");
                notifyChanged();
            }
        }

        @Override
        public void onClosed(Connection c) {
            synchronized (GameSession.this) {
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

    // ================================================================= Gemeinsam

    public void setListener(Listener l) {
        listener = l;
    }

    public synchronized JSONObject view() {
        return view;
    }

    public synchronized JSONObject lobbyView() {
        return lobbyView;
    }

    public synchronized boolean gameRunning() {
        return view != null;
    }

    /** Aktion des Spielers an diesem Tablet. */
    public void act(final JSONObject action) {
        if (isHost) {
            String err = applyAction(myDevice, action);
            if (err != null) notifyMessage(err);
        } else {
            Connection c;
            synchronized (this) {
                c = hostConn;
            }
            if (c == null) {
                notifyMessage("Keine Verbindung zum Gastgeber.");
                return;
            }
            try {
                action.put("t", "act");
            } catch (JSONException ignored) {
            }
            c.send(action);
        }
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
