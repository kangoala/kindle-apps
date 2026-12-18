package de.bb6.trainingsbuch.proto;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.PipedInputStream;
import java.io.PipedOutputStream;
import java.nio.charset.Charset;
import java.util.List;

/**
 * Nachgebaute Konsole für Tests und den Vorführmodus: verhält sich wie ein Laufband,
 * das ein kurzes Training schickt und am Ende die Ergebnisdatei überträgt.
 */
public final class FakeConsole implements Runnable {
    private final PipedInputStream fromApp = new PipedInputStream(65536);
    private final PipedOutputStream toApp = new PipedOutputStream();
    private final PipedInputStream appIn;
    private final PipedOutputStream appOut;
    private final int trainingSeconds;
    private final long tickMillis;
    private volatile boolean helloSeen, nameAck, doneAck;
    private volatile int presetCount = -1;
    private volatile boolean namesSeen;
    private volatile int fileParts, fileTotal = -1;
    private volatile boolean running = true;

    public FakeConsole(int trainingSeconds, long tickMillis) throws IOException {
        this.trainingSeconds = trainingSeconds;
        this.tickMillis = tickMillis;
        appIn = new PipedInputStream(toApp, 65536);
        appOut = new PipedOutputStream(fromApp);
    }

    /** Datenstrom, aus dem die App liest. */
    public InputStream appInput() {
        return appIn;
    }

    /** Datenstrom, in den die App schreibt. */
    public OutputStream appOutput() {
        return appOut;
    }

    public void stop() {
        running = false;
    }

    private void listen() {
        Thread t = new Thread(() -> {
            Decoder d = new Decoder();
            byte[] b = new byte[1024];
            try {
                int n;
                while ((n = fromApp.read(b)) > 0) {
                    List<Packet> ps = d.feed(b, 0, n);
                    for (Packet p : ps) {
                        if (p.command == Packet.HELLO) helloSeen = true;
                        if (p.command == Packet.RESULT_NAME_ACK) nameAck = true;
                        if (p.command == Packet.RESULT_DONE_ACK) doneAck = true;
                        if (p.command == Packet.PRESET_COUNT) presetCount = p.u16(0);
                        if (p.command == Packet.PRESET_LIST) namesSeen = true;
                        if (p.command == Packet.PRESET_FILE) {
                            fileTotal = p.u8(1);
                            fileParts++;
                        }
                    }
                }
            } catch (IOException ignored) {
            }
        }, "FakeConsole-listen");
        t.setDaemon(true);
        t.start();
    }

    private void send(int cmd, int... data) throws IOException {
        toApp.write(Packet.encodeFromConsole(cmd, data));
        toApp.flush();
    }

    private boolean waitFor(java.util.concurrent.Callable<Boolean> c, long ms) throws Exception {
        long end = System.currentTimeMillis() + ms;
        while (System.currentTimeMillis() < end) {
            if (c.call()) return true;
            Thread.sleep(20);
        }
        return false;
    }

    @Override
    public void run() {
        listen();
        try {
            waitFor(() -> helloSeen, 5000);
            send(Packet.HELLO_REPLY, 0x02, 0x00); // 512 Byte
            send(Packet.PRESET_REQUEST, 0x00, 0x01); // Gerätetyp 1 = Laufband
            // Wie eine echte Konsole: Programmliste abfragen und das erste Programm wählen
            if (waitFor(() -> presetCount >= 0, 3000) && presetCount > 0) {
                send(Packet.PRESET_DETAIL_REQUEST, 0, 0, 0, Math.min(presetCount, 10));
                waitFor(() -> namesSeen, 3000);
                send(Packet.PRESET_FILE_REQUEST, 0, 0);
                waitFor(() -> fileTotal > 0 && fileParts >= fileTotal, 3000);
            }
            send(Packet.FIRMWARE, 1, 4, 2);
            StreamData s = new StreamData();
            s.state = 1;
            for (int i = 0; i < 3 && running; i++) {
                send(Packet.STREAM, s.toBytes());
                Thread.sleep(tickMillis);
            }
            s.state = 2;
            double dist = 0, cal = 0;
            for (int t = 1; t <= trainingSeconds && running; t++) {
                double phase = (double) t / trainingSeconds;
                s.elapsedSeconds = t;
                s.speed = Math.round((6.0 + 4.0 * Math.sin(Math.PI * phase)) * 10) / 10.0;
                s.incline = phase > 0.4 && phase < 0.7 ? 4.0 : 1.0;
                s.level = 1 + (int) (phase * 8);
                s.heartRate = (int) Math.round(95 + 60 * Math.sin(Math.PI * phase * 0.9) + 3 * Math.sin(t / 7.0));
                s.rpm = 140 + (int) (s.speed * 3);
                s.watts = 80 + (int) (s.speed * 10 + s.incline * 8);
                dist += s.speed / 3600.0;
                cal += 0.12 + s.speed * 0.02 + s.incline * 0.01;
                s.distance = Math.floor(dist * 100) / 100.0;
                s.calories = (int) cal;
                s.climbed = (int) (dist * 1000 * s.incline / 100);
                send(Packet.STREAM, s.toBytes());
                Thread.sleep(tickMillis);
            }
            if (!running) return;
            s.state = 4;
            send(Packet.STREAM, s.toBytes());
            sendResult(s);
            waitFor(() -> doneAck, 5000);
            // Danach wieder bereit, wie eine echte Konsole im Ruhezustand
            StreamData idle = new StreamData();
            idle.state = 1;
            while (running) {
                send(Packet.STREAM, idle.toBytes());
                Thread.sleep(Math.max(tickMillis, 500));
            }
        } catch (Exception ignored) {
        } finally {
            try {
                toApp.close();
            } catch (IOException ignored) {
            }
        }
    }

    private void sendResult(StreamData s) throws Exception {
        String xml = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<workout-result>\n<device-info>"
                + "<device-type>1</device-type><software-ver>1.4.2</software-ver></device-info>\n"
                + "<workout-summary><units>0</units><duration>" + s.elapsedSeconds + "</duration>"
                + "<distance>" + s.distance + "</distance><calories>" + s.calories + "</calories>"
                + "<average-heart-rate>128</average-heart-rate><average-speed>8.4</average-speed>"
                + "<average-incline>2.1</average-incline><average-level>4</average-level>"
                + "<distance-climbed>" + s.climbed + "</distance-climbed></workout-summary>\n</workout-result>";
        byte[] all = xml.getBytes(Charset.forName("UTF-8"));
        byte[] name = "Laufband_Ergebnis ".getBytes(Charset.forName("UTF-8"));
        int[] n = new int[name.length];
        for (int i = 0; i < name.length; i++) n[i] = name[i] & 0xFF;
        send(Packet.RESULT_NAME, n);
        waitFor(() -> nameAck, 5000);
        int size = 120;
        int total = (all.length + size - 1) / size;
        for (int c = 0; c < total; c++) {
            int from = c * size;
            int len = Math.min(size, all.length - from);
            // Index, Anzahl, Daten
            int[] d = new int[len + 2];
            d[0] = c;
            d[1] = total;
            for (int i = 0; i < len; i++) d[2 + i] = all[from + i] & 0xFF;
            send(Packet.RESULT_CHUNK, d);
            Thread.sleep(20);
        }
    }
}
