package de.bb6.trainingsbuch.proto;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.Charset;
import java.util.List;

/**
 * Spricht mit der Konsole über zwei Datenströme (USB-Zubehör oder Simulator).
 * Läuft in einem eigenen Thread, bis die Verbindung abbricht oder {@link #stop()} gerufen wird.
 */
public final class ConsoleSession implements Runnable {

    public interface Listener {
        void onLog(String line);

        void onConnected(String info);

        void onStream(StreamData s);

        void onResult(String xml);

        void onDisconnected(String reason);
    }

    private final InputStream in;
    private final OutputStream out;
    private final Listener listener;
    private volatile boolean running = true;

    private String resultName;
    private byte[][] chunks;
    private int chunkCount;
    private int lastChunkCheck;
    private int streamCount;

    public ConsoleSession(InputStream in, OutputStream out, Listener listener) {
        this.in = in;
        this.out = out;
        this.listener = listener;
    }

    public void stop() {
        running = false;
        try {
            in.close();
        } catch (Exception ignored) {
        }
        try {
            out.close();
        } catch (Exception ignored) {
        }
    }

    private synchronized void send(int cmd, int... data) throws IOException {
        byte[] b = Packet.encode(cmd, data);
        out.write(b);
        out.flush();
        StringBuilder sb = new StringBuilder("→ gesendet Befehl ").append(cmd).append(':');
        for (byte x : b) sb.append(String.format(" %02X", x & 0xFF));
        listener.onLog(sb.toString());
    }

    @Override
    public void run() {
        Decoder dec = new Decoder();
        byte[] buf = new byte[16384];
        String reason = "Verbindung beendet";
        try {
            send(Packet.HELLO);
            send(Packet.READY);
            while (running) {
                int n = in.read(buf);
                if (n < 0) {
                    reason = "Kabel getrennt";
                    break;
                }
                if (n == 0) continue;
                List<Packet> packets = dec.feed(buf, 0, n);
                int skipped = dec.takeSkipped();
                if (skipped > 0) listener.onLog("! " + skipped + " unbekannte Byte übersprungen");
                for (Packet p : packets) handle(p);
            }
        } catch (IOException e) {
            reason = running ? "Verbindung unterbrochen (" + e.getMessage() + ")" : "Verbindung beendet";
        } catch (RuntimeException e) {
            reason = "Fehler: " + e;
        }
        running = false;
        listener.onDisconnected(reason);
    }

    private void handle(Packet p) throws IOException {
        // Stream-Daten kommen jede Sekunde; nur jedes 10. Paket vollständig protokollieren
        if (p.command != Packet.STREAM || streamCount % 10 == 0) listener.onLog("← " + p.hex());
        switch (p.command) {
            case Packet.HELLO_REPLY:
                listener.onConnected("Paketgröße " + p.u16(0));
                break;
            case Packet.PRESET_REQUEST:
                listener.onConnected("Gerätetyp " + p.u16(0));
                send(Packet.PRESET_COUNT, 0, 0); // keine gespeicherten Programme
                break;
            case Packet.FIRMWARE:
                listener.onLog("Konsole meldet Version " + p.u8(0) + "." + p.u8(1) + "." + p.u8(2));
                break;
            case Packet.STREAM:
                streamCount++;
                listener.onStream(StreamData.parse(p));
                break;
            case Packet.RESULT_NAME: {
                byte[] raw = payload(p, 0);
                resultName = new String(raw, Charset.forName("UTF-8")).trim();
                chunks = null;
                chunkCount = 0;
                listener.onLog("Ergebnisdatei angekündigt: " + resultName);
                send(Packet.RESULT_NAME_ACK);
                break;
            }
            case Packet.RESULT_CHUNK: {
                int index = p.u8(0);
                int total = p.u8(1);
                if (chunks == null || chunks.length != total) {
                    chunks = new byte[Math.max(total, 1)][];
                    chunkCount = 0;
                }
                if (index < chunks.length && chunks[index] == null) {
                    // Daten ab Byte 2, ohne die abschließende Prüfsumme
                    int len = p.data.length - 3;
                    byte[] part = new byte[Math.max(len, 0)];
                    for (int i = 0; i < part.length; i++) part[i] = (byte) p.data[2 + i];
                    chunks[index] = part;
                    chunkCount++;
                }
                lastChunkCheck = p.data.length >= 2 ? p.data[p.data.length - 2] : 0;
                if (chunkCount >= chunks.length) {
                    send(Packet.RESULT_DONE_ACK, lastChunkCheck);
                    ByteArrayOutputStream all = new ByteArrayOutputStream();
                    for (byte[] c : chunks) if (c != null) all.write(c, 0, c.length);
                    String xml = new String(all.toByteArray(), Charset.forName("UTF-8"));
                    chunks = null;
                    chunkCount = 0;
                    listener.onLog("Ergebnisdatei vollständig (" + xml.length() + " Zeichen)");
                    listener.onResult(xml);
                }
                break;
            }
            case Packet.PRESET_DETAIL_REQUEST:
            case Packet.PRESET_FILE_REQUEST:
            case Packet.PROFILE_REQUEST:
            case Packet.SETTINGS_REQUEST:
                listener.onLog("Anfrage " + p.command + " ignoriert (keine Programme/Profile)");
                break;
            default:
                break;
        }
    }

    /** Nutzdaten ohne Prüfsumme (letztes Byte). */
    private static byte[] payload(Packet p, int from) {
        int len = Math.max(p.data.length - 1 - from, 0);
        byte[] b = new byte[len];
        for (int i = 0; i < len; i++) b[i] = (byte) p.data[from + i];
        return b;
    }
}
