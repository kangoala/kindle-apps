package de.bb6.boersenspiel.net;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.nio.charset.Charset;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Eine TCP-Verbindung, über die zeilenweise JSON-Nachrichten laufen.
 * Senden passiert auf einem eigenen Hintergrund-Thread (Android erlaubt kein Netzwerk im UI-Thread).
 */
public class Connection {

    public interface Listener {
        void onMessage(Connection c, JSONObject msg);

        void onClosed(Connection c);
    }

    public static final int PORT = 47820;
    private static final Charset UTF8 = Charset.forName("UTF-8");

    private final Socket socket;
    private final Writer out;
    private final ExecutorService sender = Executors.newSingleThreadExecutor();
    private volatile boolean closed = false;
    private volatile long lastReceived = System.currentTimeMillis();
    public volatile Object tag; // frei verwendbar (z. B. Geräte-ID)

    public Connection(Socket socket) throws IOException {
        this.socket = socket;
        socket.setTcpNoDelay(true);
        socket.setSoTimeout(5000);
        this.out = new OutputStreamWriter(socket.getOutputStream(), UTF8);
    }

    public String remoteAddress() {
        return socket.getInetAddress() != null ? socket.getInetAddress().getHostAddress() : "?";
    }

    /** Startet den Lese-Thread und einen Ping-Thread. */
    public void start(final Listener listener) {
        Thread reader = new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    BufferedReader in = new BufferedReader(new InputStreamReader(socket.getInputStream(), UTF8));
                    while (!closed) {
                        String line;
                        try {
                            line = in.readLine();
                        } catch (SocketTimeoutException te) {
                            if (System.currentTimeMillis() - lastReceived > 20000) break; // Gegenstelle tot
                            continue;
                        }
                        if (line == null) break;
                        lastReceived = System.currentTimeMillis();
                        line = line.trim();
                        if (line.isEmpty()) continue;
                        JSONObject msg;
                        try {
                            msg = new JSONObject(line);
                        } catch (Exception e) {
                            continue;
                        }
                        if ("ping".equals(msg.optString("t"))) continue;
                        listener.onMessage(Connection.this, msg);
                    }
                } catch (IOException ignored) {
                    // Verbindung weg
                }
                close();
                listener.onClosed(Connection.this);
            }
        }, "conn-reader");
        reader.setDaemon(true);
        reader.start();

        Thread pinger = new Thread(new Runnable() {
            @Override
            public void run() {
                while (!closed) {
                    try {
                        Thread.sleep(4000);
                    } catch (InterruptedException e) {
                        return;
                    }
                    sendRaw("{\"t\":\"ping\"}");
                }
            }
        }, "conn-ping");
        pinger.setDaemon(true);
        pinger.start();
    }

    public void send(JSONObject msg) {
        sendRaw(msg.toString());
    }

    private void sendRaw(final String line) {
        if (closed) return;
        try {
            sender.execute(new Runnable() {
                @Override
                public void run() {
                    try {
                        out.write(line);
                        out.write('\n');
                        out.flush();
                    } catch (IOException e) {
                        close();
                    }
                }
            });
        } catch (Exception ignored) {
            // Executor schon beendet
        }
    }

    /** Schließt die Verbindung, nachdem alle wartenden Nachrichten verschickt sind. */
    public void closeAfterSend() {
        try {
            sender.execute(new Runnable() {
                @Override
                public void run() {
                    close();
                }
            });
        } catch (Exception e) {
            close();
        }
    }

    public boolean isClosed() {
        return closed;
    }

    public void close() {
        if (closed) return;
        closed = true;
        try {
            socket.close();
        } catch (IOException ignored) {
        }
        sender.shutdown();
    }
}
