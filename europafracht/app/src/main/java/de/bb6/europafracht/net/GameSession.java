package de.bb6.europafracht.net;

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

import de.bb6.europafracht.game.Ai;
import de.bb6.europafracht.game.GameConfig;
import de.bb6.europafracht.game.GameEngine;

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

        LobbyEntry(String name, String device) {
            this.name = name;
            this.device = device;
        }
    }

    public final boolean isHost;
    public final String myDevice;
    private final Poster poster;
    private volatile Listener listener;

    // ---- Gastgeber
    public GameConfig config;
    /** Nur für automatische Tests: erlaubt feste Würfelzahlen. */
    public static boolean testMode = false;
    /** Geräte-Kennung der Computer-Mitspieler (laufen auf dem Gastgeber-Tablet). */
    public static final String BOT_PREFIX = "computer-";
    private final Random botRnd = new Random();
    private boolean botPending = false;
    /** Pause zwischen zwei Computer-Schritten (ms), damit man zusehen kann. */
    public static long botDelay = 900;
    private GameEngine engine;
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

    public static GameSession host(GameConfig cfg, List<String> localNames, String device, Poster poster) throws IOException {
        GameSession s = new GameSession(true, device, poster);
        s.config = cfg;
        for (String n : localNames) s.lobby.add(new LobbyEntry(n, device));
        String[] botNames = {"Fritz", "Greta", "Karl", "Lotte", "Otto"};
        for (int i = 0; i < cfg.bots && s.lobby.size() < 6; i++) s.lobby.add(new LobbyEntry("🤖 " + botNames[i], BOT_PREFIX + i));
        s.startServer(Connection.PORT);
        s.rebuildLobbyView();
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
                        for (GameEngine.Player p : engine.players) if (p.device.equals(dev)) p.connected = false;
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
                if (name.isEmpty()) name = "Spieler";
                LobbyEntry existing = null;
                for (LobbyEntry e : lobby) if (e.device.equals(dev)) existing = e;
                if (existing != null) lobby.remove(existing);
                if (lobby.size() >= 6) {
                    c.send(simple("reject", "Es können höchstens 6 Spieler mitspielen."));
                    c.closeAfterSend();
                    return;
                }
                name = uniqueName(name);
                lobby.add(new LobbyEntry(name, dev));
                c.tag = dev;
                rebuildLobbyView();
            } else {
                boolean known = false;
                for (GameEngine.Player p : engine.players) {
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
                p.put("bot", e.device.startsWith(BOT_PREFIX));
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
            for (LobbyEntry e : lobby) ps.add(new String[]{e.name, e.device});
            engine = new GameEngine(config, ps, System.nanoTime());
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
            GameEngine.Player p = engine.player(pid);
            if (p == null || !p.device.equals(dev)) return "Dieser Spieler gehört nicht zu deinem Tablet.";
            try {
                String what = a.optString("a");
                switch (what) {
                    case "take":
                        engine.take(pid, a.optInt("contract", -1));
                        break;
                    case "trailer":
                        engine.buyTrailer(pid);
                        break;
                    case "drop":
                        engine.drop(pid, a.optInt("contract", -1));
                        break;
                    case "roll":
                        if (a.has("fixed") && testMode) engine.rollFixed(pid, a.optInt("fixed"));
                        else engine.roll(pid);
                        break;
                    case "move":
                        engine.move(pid, a.optInt("node", -1));
                        break;
                    case "end":
                        engine.endTurn(pid);
                        break;
                    default:
                        err = "Unbekannte Aktion.";
                }
            } catch (GameEngine.RuleException e) {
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
        scheduleBot();
    }

    /** Ist ein Computer am Zug, macht er nach einer kurzen Pause seinen nächsten Schritt. */
    private void scheduleBot() {
        synchronized (this) {
            if (closed || engine == null || engine.isOver() || botPending) return;
            GameEngine.Player p = engine.player(engine.current);
            if (p == null || !p.device.startsWith(BOT_PREFIX)) return;
            botPending = true;
        }
        Thread t = new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    Thread.sleep(botDelay);
                } catch (InterruptedException ignored) {
                }
                String dev = null;
                JSONObject a = new JSONObject();
                synchronized (GameSession.this) {
                    botPending = false;
                    if (closed || engine == null || engine.isOver()) return;
                    GameEngine.Player p = engine.player(engine.current);
                    if (p == null || !p.device.startsWith(BOT_PREFIX)) return;
                    Object[] step = Ai.step(engine, p.id, config.botSmart, botRnd);
                    dev = p.device;
                    try {
                        a.put("pid", p.id);
                        a.put("a", step[0]);
                        a.put("contract", step[1]);
                        a.put("node", step[1]);
                    } catch (JSONException ignored) {
                    }
                }
                String err = applyAction(dev, a);
                if (err != null) {
                    // Sollte nicht passieren – zur Sicherheit Zug beenden bzw. stehen bleiben
                    synchronized (GameSession.this) {
                        try {
                            if (engine != null && !engine.isOver()) {
                                GameEngine.Player p = engine.player(engine.current);
                                if ("MOVE".equals(engine.phase)) engine.move(p.id, p.pos);
                                else if ("START".equals(engine.phase)) engine.roll(p.id);
                                else engine.endTurn(p.id);
                            }
                        } catch (Exception ignored) {
                        }
                    }
                    broadcast();
                }
            }
        }, "computer");
        t.setDaemon(true);
        t.start();
    }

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
