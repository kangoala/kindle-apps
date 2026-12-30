package quiz;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.awt.Desktop;
import java.awt.Font;
import java.awt.GraphicsEnvironment;
import java.awt.GridLayout;
import java.io.IOException;
import java.io.InputStream;
import java.net.BindException;
import java.net.HttpURLConnection;
import java.net.InetAddress;
import java.net.Inet4Address;
import java.net.InetSocketAddress;
import java.net.NetworkInterface;
import java.net.Proxy;
import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.SwingUtilities;

/** Startet den Raum: als Programm am PC (Fenster) oder als Dienst im Internet (Umgebungsvariable PORT). */
public final class Main {
    private static final Map<String, String> TYPES = Map.of("html", "text/html; charset=utf-8",
            "js", "text/javascript; charset=utf-8", "css", "text/css; charset=utf-8", "svg", "image/svg+xml");
    private static final int MAX_BODY = 3_000_000;

    private final Room room = new Room();
    private final Path dir;
    private final String key;
    private final boolean cloud;
    private int port;
    private boolean adjusted; // Einstellungen seit dem Start schon übernommen
    private boolean custom; // eigene Fragen geladen (nicht nur die Beispiele)
    private final Map<String, Path> images = new java.util.concurrent.ConcurrentHashMap<>();
    private int tries = 30;
    private long triesAt;

    private Main(Path dir, String pin, boolean cloud) throws Exception {
        this.dir = dir;
        this.cloud = cloud;
        key = hash("quizturnier:" + pin);
        room.fixedNames = Names.parse(new String(resource("vereine.txt"), StandardCharsets.UTF_8), "");
        Files.createDirectories(dir.resolve("bilder"));
        try (var l = Files.list(dir.resolve("bilder"))) {
            l.filter(p -> Bank.IMAGE_ID.matcher(p.getFileName().toString()).matches()).forEach(p -> images.put(p.getFileName().toString(), p));
        }
        Path f = dir.resolve("fragen.txt");
        custom = Files.exists(f);
        room.setBank(Bank.parse(custom ? Files.readString(f) : new String(resource("beispiel.txt"), StandardCharsets.UTF_8)));
    }

    public static void main(String[] args) throws Exception {
        System.setProperty("sun.net.httpserver.nodelay", "true");
        System.setProperty("sun.net.httpserver.maxReqTime", "20");
        System.setProperty("sun.net.httpserver.maxRspTime", "20");
        String envPort = System.getenv("PORT");
        boolean cloud = envPort != null;
        Path dir = dataDir();
        Files.createDirectories(dir);
        String pin = System.getenv("LEHRER_PASSWORT");
        if (pin == null || pin.isBlank()) {
            Path p = dir.resolve("pin.txt");
            if (Files.exists(p)) pin = Files.readString(p).strip();
            if (pin == null || pin.isBlank()) {
                pin = String.valueOf(100000 + new java.security.SecureRandom().nextInt(900000));
                Files.writeString(p, pin);
            }
        }
        Main m = new Main(dir, pin.strip(), cloud);
        boolean window = !cloud && !GraphicsEnvironment.isHeadless();
        try {
            if (cloud) {
                m.listen(Integer.parseInt(envPort));
            } else {
                for (int p = 8080; ; p++) {
                    if (window && ours(p)) { // läuft schon: nur die Lehreransicht öffnen
                        browse("http://localhost:" + p + "/lehrer#k=" + m.key);
                        return;
                    }
                    try {
                        m.listen(p);
                        break;
                    } catch (BindException e) {
                        if (p >= 8099) throw e;
                    }
                }
            }
        } catch (IOException e) {
            if (window) JOptionPane.showMessageDialog(null, "Der Raum konnte nicht geöffnet werden:\n" + e.getMessage());
            throw e;
        }
        System.out.println("Quiz-Turnier läuft auf Port " + m.port + (cloud && System.getenv("LEHRER_PASSWORT") != null ? "" : ", Lehrer-PIN " + pin));
        if (window) {
            String p = pin;
            SwingUtilities.invokeLater(() -> m.window(p));
        }
    }

    private static Path dataDir() {
        String own = System.getenv("QUIZ_ORDNER"), app = System.getenv("APPDATA");
        if (own != null) return Path.of(own);
        if (app != null) return Path.of(app, "QuizTurnier");
        return Path.of(System.getProperty("user.home"), ".quizturnier");
    }

    private static boolean ours(int port) {
        try {
            HttpURLConnection c = (HttpURLConnection) URI.create("http://127.0.0.1:" + port + "/api/ping").toURL().openConnection(Proxy.NO_PROXY);
            c.setConnectTimeout(400);
            c.setReadTimeout(800);
            return c.getResponseCode() == 200 && new String(c.getInputStream().readNBytes(40)).contains("quizturnier");
        } catch (IOException e) {
            return false;
        }
    }

    private void window(String pin) {
        JFrame f = new JFrame("Quiz-Turnier");
        List<String> urls = urls();
        JPanel p = new JPanel(new GridLayout(0, 1, 0, 8));
        p.setBorder(BorderFactory.createEmptyBorder(20, 28, 20, 28));
        JLabel t = new JLabel("Der Raum ist geöffnet.");
        t.setFont(t.getFont().deriveFont(Font.BOLD, 20f));
        p.add(t);
        p.add(new JLabel(urls.isEmpty() ? "Kein Netzwerk gefunden. Bitte mit dem WLAN verbinden." : "Adresse für die Schüler:  " + urls.get(0)));
        p.add(new JLabel("Lehrer-PIN (z. B. fürs iPad, Adresse/lehrer):  " + pin));
        JButton b = new JButton("Lehreransicht öffnen");
        b.addActionListener(e -> browse("http://localhost:" + port + "/lehrer#k=" + key));
        p.add(b);
        JButton q = new JButton("Raum schließen und beenden");
        q.addActionListener(e -> quit(f));
        p.add(q);
        p.add(new JLabel("Dieses Fenster muss während des Turniers offen bleiben."));
        f.add(p);
        f.pack();
        f.setLocationRelativeTo(null);
        f.setDefaultCloseOperation(JFrame.DO_NOTHING_ON_CLOSE);
        f.addWindowListener(new java.awt.event.WindowAdapter() {
            @Override
            public void windowClosing(java.awt.event.WindowEvent e) {
                quit(f);
            }
        });
        f.setVisible(true);
        browse("http://localhost:" + port + "/lehrer#k=" + key);
    }

    private static void quit(JFrame f) {
        Object[] o = {"Beenden", "Offen lassen"};
        if (JOptionPane.showOptionDialog(f, "Raum schließen? Ein laufendes Turnier geht dabei verloren.", "Quiz-Turnier",
                JOptionPane.DEFAULT_OPTION, JOptionPane.QUESTION_MESSAGE, null, o, o[1]) == 0) System.exit(0);
    }

    private static void browse(String url) {
        try {
            Desktop.getDesktop().browse(URI.create(url));
        } catch (Exception e) {
            System.out.println("Bitte im Browser öffnen: " + url);
        }
    }

    // ---------------------------------------------------------------- Webserver

    private void listen(int p) throws IOException {
        HttpServer s = HttpServer.create(new InetSocketAddress(p), 200);
        s.createContext("/", this::handle);
        s.setExecutor(Executors.newFixedThreadPool(48));
        s.start();
        port = s.getAddress().getPort();
        Executors.newSingleThreadScheduledExecutor().scheduleWithFixedDelay(() -> {
            try {
                room.tick();
            } catch (RuntimeException e) {
                e.printStackTrace();
            }
        }, 200, 200, TimeUnit.MILLISECONDS);
    }

    private void handle(HttpExchange x) throws IOException {
        try (x) {
            String path = x.getRequestURI().getPath();
            x.getResponseHeaders().set("X-Content-Type-Options", "nosniff");
            x.getResponseHeaders().set("Referrer-Policy", "no-referrer");
            if (path.startsWith("/bild/")) {
                image(x, path.substring(6));
                return;
            }
            if (!path.startsWith("/api/")) {
                page(x, path);
                return;
            }
            Object out;
            int status = 200;
            try {
                out = api(x, path.substring(5));
            } catch (Room.Oops e) {
                out = Map.of("error", e.getMessage());
                status = 400;
            } catch (Denied e) {
                out = Map.of("error", "Bitte neu anmelden.");
                status = 403;
            } catch (NumberFormatException e) {
                out = Map.of("error", "Ungültige Anfrage.");
                status = 400;
            }
            x.getResponseHeaders().set("Cache-Control", "no-store");
            send(x, status, "application/json; charset=utf-8", Json.of(out).getBytes(StandardCharsets.UTF_8));
        } catch (RuntimeException e) {
            e.printStackTrace();
        }
    }

    private static final class Denied extends RuntimeException {
    }

    private void page(HttpExchange x, String path) throws IOException {
        String f = switch (path) {
            case "/" -> "index.html";
            case "/lehrer" -> "lehrer.html";
            case "/beamer" -> "beamer.html";
            default -> path.substring(1);
        };
        String type = TYPES.get(f.substring(f.lastIndexOf('.') + 1));
        byte[] b = type != null && f.matches("[a-z]+\\.[a-z]+") ? resource(f) : null;
        if (b == null) {
            send(x, 404, "text/plain; charset=utf-8", "Diese Seite gibt es nicht.".getBytes(StandardCharsets.UTF_8));
            return;
        }
        x.getResponseHeaders().set("Cache-Control", "no-cache");
        x.getResponseHeaders().set("X-Frame-Options", "DENY");
        x.getResponseHeaders().set("Content-Security-Policy",
                "default-src 'self'; style-src 'self' 'unsafe-inline'; img-src 'self' data: blob:; media-src data:; frame-ancestors 'none'");
        send(x, 200, type, b);
    }

    private void image(HttpExchange x, String id) throws IOException {
        Path p = images.get(id);
        if (p == null) {
            send(x, 404, "text/plain; charset=utf-8", "Dieses Bild gibt es nicht.".getBytes(StandardCharsets.UTF_8));
            return;
        }
        byte[] b = Files.readAllBytes(p);
        x.getResponseHeaders().set("Cache-Control", "public, max-age=31536000, immutable");
        send(x, 200, b[0] == (byte) 0xFF ? "image/jpeg" : "image/png", b);
    }

    /** Speichert ein Bild; die Kennung ergibt sich aus dem Inhalt. */
    private Object saveImage(String base64) throws IOException {
        byte[] b;
        try {
            b = java.util.Base64.getDecoder().decode(base64);
        } catch (IllegalArgumentException e) {
            throw new Room.Oops("Das Bild ist beschädigt.");
        }
        boolean jpg = b.length > 100 && b[0] == (byte) 0xFF && b[1] == (byte) 0xD8;
        boolean png = b.length > 60 && b[0] == (byte) 0x89 && b[1] == 'P' && b[2] == 'N' && b[3] == 'G';
        if (!jpg && !png) throw new Room.Oops("Das ist kein JPG- oder PNG-Bild.");
        String id = hash(b).substring(0, 16);
        if (!images.containsKey(id)) {
            if (images.size() >= 3000) throw new Room.Oops("Es sind zu viele Bilder gespeichert.");
            Path p = dir.resolve("bilder").resolve(id), tmp = Files.createTempFile(dir, "bild", ".neu");
            Files.write(tmp, b);
            Files.move(tmp, p, StandardCopyOption.REPLACE_EXISTING);
            images.put(id, p);
        }
        return Map.of("id", id);
    }

    /** Bilder, die in Fragen vorkommen, aber auf diesem Server fehlen. */
    private List<String> missing() {
        java.util.Set<String> s = new java.util.TreeSet<>();
        synchronized (room) {
            for (Bank.Question q : room.bank.all) for (String i : q.images()) if (!images.containsKey(i)) s.add(i);
            for (String i : room.crests.values()) if (!images.containsKey(i)) s.add(i);
        }
        return new ArrayList<>(s);
    }

    private static byte[] resource(String name) throws IOException {
        try (InputStream in = Main.class.getResourceAsStream("/web/" + name)) {
            return in == null ? null : in.readAllBytes();
        }
    }

    private static void send(HttpExchange x, int status, String type, byte[] b) throws IOException {
        x.getResponseHeaders().set("Content-Type", type);
        String accepts = x.getRequestHeaders().getFirst("Accept-Encoding");
        if (b.length > 800 && !type.startsWith("image/") && accepts != null && accepts.contains("gzip")) {
            var out = new java.io.ByteArrayOutputStream(b.length / 3);
            try (var z = new java.util.zip.GZIPOutputStream(out)) {
                z.write(b);
            }
            b = out.toByteArray();
            x.getResponseHeaders().set("Content-Encoding", "gzip");
            x.getResponseHeaders().set("Vary", "Accept-Encoding");
        }
        boolean head = x.getRequestMethod().equals("HEAD");
        x.sendResponseHeaders(status, head ? -1 : b.length);
        if (!head) x.getResponseBody().write(b);
    }

    private static Map<String, String> params(HttpExchange x) throws IOException {
        String s = x.getRequestURI().getRawQuery();
        if (x.getRequestMethod().equals("POST")) {
            byte[] b = x.getRequestBody().readNBytes(MAX_BODY + 1);
            if (b.length > MAX_BODY) throw new Room.Oops("Das ist zu viel Text auf einmal.");
            s = new String(b, StandardCharsets.UTF_8);
        }
        Map<String, String> m = new HashMap<>();
        if (s != null) for (String kv : s.split("&")) {
            int i = kv.indexOf('=');
            try {
                if (i > 0) m.put(kv.substring(0, i), URLDecoder.decode(kv.substring(i + 1), StandardCharsets.UTF_8));
            } catch (IllegalArgumentException e) {
                throw new Room.Oops("Ungültige Anfrage.");
            }
        }
        return m;
    }

    private static int num(Map<String, String> p, String k) {
        return Integer.parseInt(p.getOrDefault(k, ""));
    }

    private Object api(HttpExchange x, String path) throws IOException {
        Map<String, String> p = params(x);
        boolean post = x.getRequestMethod().equals("POST");
        String t = p.get("t");
        if (path.startsWith("t/")) return teacher(x, path.substring(2), p, post);
        if (!post) {
            switch (path) {
                case "ping":
                    return Map.of("app", "quizturnier");
                case "view":
                    return room.view(t, p.get("also"), p.containsKey("loaded") ? num(p, "loaded") : -1);
                case "runde":
                    return room.results(t, num(p, "i"));
                case "rueckblick":
                    return room.review(t, num(p, "i"));
                case "raum":
                    return room.entrance(p.get("c"));
                case "board":
                    if (!room.mayWatch(p.get("c"), t)) throw new Room.Oops("Der Raum-Code stimmt nicht.");
                    return room.board();
                default:
                    throw new Room.Oops("Unbekannt.");
            }
        }
        switch (path) {
            case "join": {
                Room.Player q = room.join(p.get("c"), p.get("name"), p.get("device"));
                return Map.of("t", q.token, "name", q.name);
            }
            case "answer":
                return room.answer(t, num(p, "idx"), num(p, "choice"), num(p, "ms"));
            case "ready":
                room.ready(t);
                break;
            case "practise":
                room.practise(t);
                break;
            case "stop":
                room.stopPractice(t);
                break;
            case "leave":
                room.leave(t);
                break;
            default:
                throw new Room.Oops("Unbekannt.");
        }
        return Map.of("ok", true);
    }

    private synchronized void countTry() {
        long now = System.nanoTime() / 1_000_000_000L;
        if (now - triesAt > 60) {
            triesAt = now;
            tries = 30;
        }
        if (tries-- <= 0) throw new Room.Oops("Zu viele Versuche. Bitte eine Minute warten.");
    }

    private Object teacher(HttpExchange x, String path, Map<String, String> p, boolean post) throws IOException {
        if (path.equals("login")) {
            countTry();
            if (!same(hash("quizturnier:" + p.getOrDefault("pin", "").strip()), key)) throw new Room.Oops("Das Passwort stimmt nicht.");
            return Map.of("k", key);
        }
        String k = x.getRequestHeaders().getFirst("X-Key");
        if (k == null || !same(k, key)) throw new Denied();
        if (!post) {
            if (path.equals("state")) {
                Map<String, Object> v = room.teacher();
                v.put("urls", cloud ? List.of() : urls());
                v.put("cloud", cloud);
                v.put("custom", custom);
                v.put("adjusted", adjusted);
                v.put("missing", missing());
                return v;
            }
            if (path.equals("fragen")) return bankText();
            if (path.equals("namen")) return Map.of("names", room.allNames());
            throw new Room.Oops("Unbekannt.");
        }
        switch (path) {
            case "start" -> room.start();
            case "next" -> room.next();
            case "endround" -> room.endRound();
            case "lobby" -> room.lobby(false);
            case "newroom" -> room.lobby(true);
            case "kick" -> room.remove(num(p, "id"));
            case "bot" -> room.addBot(num(p, "skill"));
            case "settings" -> {
                adjusted = true;
                room.settings(p);
            }
            case "pruefen" -> {
                Bank b = Bank.parse(p.getOrDefault("text", ""));
                return Map.of("count", b.all.size(), "errors", b.errors, "text", b.text());
            }
            case "bild" -> {
                return saveImage(p.getOrDefault("data", ""));
            }
            case "fragen" -> {
                return saveBank(p);
            }
            default -> throw new Room.Oops("Unbekannt.");
        }
        return Map.of("ok", true);
    }

    private Map<String, Object> bankText() {
        synchronized (room) {
            List<Object> l = new ArrayList<>();
            for (Bank.Question q : room.bank.all) l.add(Room.map("topic", q.topic, "text", q.text, "right", q.right, "wrong", q.wrong));
            return Room.map("rev", room.bankRev, "text", room.bank.text(), "list", l);
        }
    }

    private Object saveBank(Map<String, String> p) throws IOException {
        synchronized (room) {
            if (num(p, "rev") != room.bankRev) throw new Room.Oops("Die Fragen wurden inzwischen woanders geändert. Bitte die Seite neu laden.");
            Bank b = Bank.parse(p.getOrDefault("text", ""));
            Path f = dir.resolve("fragen.txt"), tmp = dir.resolve("fragen.neu");
            Files.writeString(tmp, b.text());
            if (Files.exists(f)) Files.copy(f, dir.resolve("fragen.sicherung.txt"), StandardCopyOption.REPLACE_EXISTING);
            Files.move(tmp, f, StandardCopyOption.REPLACE_EXISTING);
            custom = true;
            room.setBank(b);
            Map<String, Object> out = bankText();
            out.put("count", b.all.size());
            out.put("errors", b.errors);
            return out;
        }
    }

    private static boolean same(String a, String b) {
        return MessageDigest.isEqual(a.getBytes(StandardCharsets.UTF_8), b.getBytes(StandardCharsets.UTF_8));
    }

    private static String hash(String s) {
        return hash(s.getBytes(StandardCharsets.UTF_8));
    }

    private static String hash(byte[] data) {
        try {
            StringBuilder sb = new StringBuilder();
            for (byte b : MessageDigest.getInstance("SHA-256").digest(data)) sb.append(String.format("%02x", b));
            return sb.toString();
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private List<String> cachedUrls = List.of();
    private long urlsAt;

    /** Adressen dieses PCs im Netzwerk, WLAN zuerst. */
    private synchronized List<String> urls() {
        long now = System.nanoTime();
        if (urlsAt != 0 && now - urlsAt < 5_000_000_000L) return cachedUrls;
        urlsAt = now;
        List<String> first = new ArrayList<>(), rest = new ArrayList<>();
        try {
            for (NetworkInterface n : Collections.list(NetworkInterface.getNetworkInterfaces())) {
                String name = (n.getName() + " " + n.getDisplayName()).toLowerCase(Locale.ROOT);
                if (!n.isUp() || n.isLoopback() || n.isPointToPoint()
                        || name.matches(".*(docker|virbr|veth|vethernet|virtual|vmware|hyper-v|br-).*") && !name.contains("wi-fi direct")) continue;
                for (InetAddress a : Collections.list(n.getInetAddresses())) {
                    if (!(a instanceof Inet4Address) || a.isLinkLocalAddress()) continue;
                    boolean wifi = name.matches(".*(wlan|wlp|wi-fi|wifi|wireless|802\\.11).*");
                    (wifi ? first : rest).add("http://" + a.getHostAddress() + ":" + port);
                }
            }
        } catch (IOException e) {
            e.printStackTrace();
        }
        first.addAll(rest);
        return cachedUrls = first;
    }
}
