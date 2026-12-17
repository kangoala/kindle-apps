package de.bb6.trainingsbuch;

import android.content.Context;
import android.content.Intent;
import android.hardware.usb.UsbAccessory;
import android.hardware.usb.UsbManager;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.ParcelFileDescriptor;

import java.io.FileDescriptor;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.LinkedList;
import java.util.List;
import java.util.Locale;

import de.bb6.trainingsbuch.proto.ConsoleSession;
import de.bb6.trainingsbuch.proto.FakeConsole;
import de.bb6.trainingsbuch.proto.StreamData;

/**
 * Hält die Verbindung zur Konsole und zeichnet das laufende Training auf.
 * Gibt es nur einmal pro App (Singleton), damit Drehen des Bildschirms nichts unterbricht.
 */
public final class Link implements ConsoleSession.Listener {

    public interface Observer {
        void onLinkChanged();
    }

    private static final Link INSTANCE = new Link();

    public static Link get() {
        return INSTANCE;
    }

    private final Handler main = new Handler(Looper.getMainLooper());
    private final LinkedList<String> logLines = new LinkedList<>();
    private final List<Observer> observers = new ArrayList<>();
    private final SimpleDateFormat time = new SimpleDateFormat("HH:mm:ss", Locale.GERMANY);

    private Context app;
    private ConsoleSession session;
    private ParcelFileDescriptor pfd;
    private FakeConsole fake;

    public volatile boolean connected;
    public volatile boolean demo;
    public volatile String info = "";
    public volatile StreamData last;
    public volatile String status = "Nicht verbunden";

    private Workout current;
    private int lastElapsed = -1;
    private int prevStreamElapsed = -1;
    private Workout lastSaved;
    private long lastSavedAt;

    private Link() {
    }

    public void init(Context c) {
        if (app == null) app = c.getApplicationContext();
    }

    // ---------- Beobachter (Bildschirm) ----------

    public void addObserver(Observer o) {
        if (!observers.contains(o)) observers.add(o);
    }

    public void removeObserver(Observer o) {
        observers.remove(o);
    }

    private void notifyObservers() {
        main.post(() -> {
            for (Observer o : new ArrayList<>(observers)) o.onLinkChanged();
        });
    }

    // ---------- Protokoll ----------

    public void log(String line) {
        synchronized (logLines) {
            logLines.add(time.format(new Date()) + "  " + line);
            while (logLines.size() > 3000) logLines.removeFirst();
        }
    }

    public String logText() {
        StringBuilder sb = new StringBuilder();
        sb.append("Trainingsbuch ").append(BuildConfig.VERSION_NAME)
                .append(" – Android ").append(Build.VERSION.RELEASE)
                .append(" – ").append(Build.MANUFACTURER).append(' ').append(Build.MODEL).append('\n');
        synchronized (logLines) {
            for (String s : logLines) sb.append(s).append('\n');
        }
        return sb.toString();
    }

    public void clearLog() {
        synchronized (logLines) {
            logLines.clear();
        }
    }

    public synchronized boolean isCurrent(long id) {
        return current != null && current.id == id;
    }

    public boolean isRecording() {
        return current != null;
    }

    // ---------- Verbinden ----------

    public synchronized void connectUsb(Context c, UsbAccessory acc) {
        init(c);
        if (connected || session != null) {
            log("USB: schon verbunden, ignoriere neues Zubehör");
            return;
        }
        log("USB-Zubehör: " + acc.getManufacturer() + " / " + acc.getModel() + " / Version " + acc.getVersion());
        UsbManager um = (UsbManager) app.getSystemService(Context.USB_SERVICE);
        try {
            pfd = um.openAccessory(acc);
        } catch (Exception e) {
            log("! USB öffnen fehlgeschlagen: " + e);
            pfd = null;
        }
        if (pfd == null) {
            status = "USB-Verbindung konnte nicht geöffnet werden";
            notifyObservers();
            return;
        }
        FileDescriptor fd = pfd.getFileDescriptor();
        demo = false;
        info = acc.getModel();
        start(new ConsoleSession(new FileInputStream(fd), new FileOutputStream(fd), this), "USB");
    }

    /** Probelauf mit nachgebauter Konsole (für Tests ohne Gerät). */
    public synchronized void startDemo(Context c, int seconds, long tickMs) {
        init(c);
        if (connected || session != null) return;
        try {
            fake = new FakeConsole(seconds, tickMs);
        } catch (Exception e) {
            log("! Probelauf: " + e);
            return;
        }
        demo = true;
        info = "Probelauf";
        start(new ConsoleSession(fake.appInput(), fake.appOutput(), this), "Probelauf");
        Thread t = new Thread(fake, "FakeConsole");
        t.setDaemon(true);
        t.start();
    }

    private void start(ConsoleSession s, String what) {
        s.setPresetSource(presetSource);
        session = s;
        connected = true;
        status = demo ? "Probelauf mit nachgebauter Konsole" : "Konsole verbunden";
        log("Verbindung gestartet (" + what + ")");
        Thread t = new Thread(s, "ConsoleSession");
        t.setDaemon(true);
        t.start();
        try {
            Intent i = new Intent(app, LinkService.class);
            app.startService(i);
        } catch (Exception e) {
            log("! Dienst: " + e);
        }
        notifyObservers();
    }

    public synchronized void disconnect(String why) {
        if (session != null) {
            log("Trenne: " + why);
            session.stop();
        }
        if (fake != null) fake.stop();
        closePfd();
    }

    private void closePfd() {
        if (pfd != null) {
            try {
                pfd.close();
            } catch (Exception ignored) {
            }
            pfd = null;
        }
    }

    // ---------- Meldungen der Konsole ----------

    @Override
    public void onLog(String line) {
        log(line);
    }

    @Override
    public void onConnected(String i) {
        log("Konsole: " + i);
        if (i.startsWith("Gerätetyp")) {
            try {
                deviceType = Integer.parseInt(i.substring(10).trim());
            } catch (NumberFormatException ignored) {
            }
        }
        notifyObservers();
    }

    private int deviceType = -1;

    /** Programm, das die Konsole zuletzt gewählt hat (Name für das nächste Training). */
    private volatile String chosenProgram = "";
    private volatile List<Profiles.Program> offered = new ArrayList<>();

    private final ConsoleSession.PresetSource presetSource = new ConsoleSession.PresetSource() {
        @Override
        public List<String> presetNames() {
            List<String> names = new ArrayList<>();
            if (app == null) return names;
            offered = Profiles.consoleList(app);
            for (Profiles.Program p : offered) names.add(Profiles.consoleName(app, p));
            return names;
        }

        @Override
        public String presetXml(int index, int type) {
            List<Profiles.Program> l = offered;
            if (app == null || index < 0 || index >= l.size()) return null;
            return Profiles.toXml(app, l.get(index), type);
        }

        @Override
        public void presetChosen(int index) {
            List<Profiles.Program> l = offered;
            if (app == null || index < 0 || index >= l.size()) return;
            Profiles.Program p = l.get(index);
            Profiles.setActive(app, p.profile);
            chosenProgram = p.name;
            log("Programm „" + p.name + "“ gewählt, Profil " + Profiles.get(app, p.profile).name);
            notifyObservers();
        }
    };

    public String deviceName() {
        return deviceName(deviceType);
    }

    /** Gerätegruppen wie in der Originalsoftware; Namen sind Vermutungen. */
    static String deviceName(int type) {
        int[] tread = {1, 4, 14, 18, 19, 21, 22, 23, 36, 41, 46, 49, 53, 64, 68, 262, 265, 266};
        int[] bike = {11, 12, 27, 28, 29, 30, 31, 32, 38, 39, 42, 47, 51, 52, 55, 56, 66, 67, 70, 71, 77, 78, 261, 264, 267, 268};
        int[] cross = {2, 5, 6, 16, 17, 24, 25, 26, 37, 43, 50, 54, 57, 58, 59, 65, 69, 72, 74, 75, 76, 83, 260, 263};
        for (int t : tread) if (t == type) return "Laufband";
        for (int t : bike) if (t == type) return "Fahrrad";
        for (int t : cross) if (t == type) return "Crosstrainer";
        return type < 0 ? "Trainingsgerät" : "Trainingsgerät (Typ " + type + ")";
    }

    @Override
    public void onStream(StreamData s) {
        last = s;
        synchronized (this) {
            // Läuft die Zeit weiter, wird trainiert – egal, was die Konsole als Zustand meldet
            boolean ticking = prevStreamElapsed >= 0 && s.elapsedSeconds > prevStreamElapsed;
            prevStreamElapsed = s.elapsedSeconds;
            boolean active = s.state == 2 || s.state == 3 || ticking;
            if (current != null) {
                boolean reset = s.elapsedSeconds + 5 < lastElapsed;
                if (s.state == 4 || (s.state == 1 && !ticking) || reset) {
                    finishCurrent(reset ? "Zeit zurückgesetzt" : "Konsole meldet " + s.stateText());
                }
            }
            if (current == null && active && s.elapsedSeconds >= 0 && s.state != 4) {
                current = new Workout();
                current.start = System.currentTimeMillis() - s.elapsedSeconds * 1000L;
                current.id = current.start;
                current.device = deviceName();
                current.source = demo ? "Probelauf" : "Konsole";
                current.profile = app != null ? Profiles.activeId(app) : Profiles.FIRST;
                current.program = chosenProgram;
                chosenProgram = "";
                lastElapsed = -1;
                log("Aufzeichnung gestartet");
            }
            if (current != null && s.elapsedSeconds != lastElapsed) {
                current.addSample(s.elapsedSeconds, s.heartRate, s.speed, s.incline, s.level, s.watts,
                        s.rpm, s.distance, s.calories);
                current.durationSec = s.elapsedSeconds;
                current.distance = s.distance;
                current.calories = s.calories;
                current.climbed = s.climbed;
                lastElapsed = s.elapsedSeconds;
                // Zwischendurch sichern, falls der Akku leer wird
                if (s.elapsedSeconds % 60 == 0 && s.elapsedSeconds > 0 && app != null) Store.save(app, current);
            }
        }
        notifyObservers();
    }

    @Override
    public void onResult(String xml) {
        synchronized (this) {
            if (current != null) {
                current.resultXml = xml;
                finishCurrent("Ergebnis der Konsole erhalten");
            } else if (lastSaved != null && System.currentTimeMillis() - lastSavedAt < 15 * 60 * 1000L
                    && (lastSaved.resultXml == null || lastSaved.resultXml.isEmpty())) {
                lastSaved.resultXml = xml;
                lastSaved.fillFromSummary();
                if (app != null) Store.save(app, lastSaved);
                log("Ergebnis der Konsole zum letzten Training gespeichert");
            } else {
                Workout w = new Workout();
                w.resultXml = xml;
                w.fillFromSummary();
                w.start = System.currentTimeMillis() - w.durationSec * 1000L;
                w.id = w.start;
                w.device = deviceName();
                w.source = demo ? "Probelauf" : "Konsole";
                if (app != null) w.profile = Profiles.activeId(app);
                if (w.durationSec > 0 && app != null) {
                    Store.save(app, w);
                    lastSaved = w;
                    lastSavedAt = System.currentTimeMillis();
                    log("Training aus Ergebnis der Konsole gespeichert");
                }
            }
        }
        notifyObservers();
    }

    private void finishCurrent(String why) {
        Workout w = current;
        current = null;
        lastElapsed = -1;
        if (w == null) return;
        w.fillFromSummary();
        if (w.durationSec >= 20 && app != null) {
            Store.save(app, w);
            lastSaved = w;
            lastSavedAt = System.currentTimeMillis();
            log("Training gespeichert (" + why + "), " + w.durationSec + " s");
            AutoExport.run(app, w);
            Sync.runLater(app);
        } else {
            if (app != null) Store.delete(app, w);
            log("Kurzes Training verworfen (" + why + "), " + w.durationSec + " s");
        }
    }

    @Override
    public void onDisconnected(String reason) {
        synchronized (this) {
            if (current != null) finishCurrent("Verbindung getrennt");
            session = null;
            connected = false;
            fake = null;
            closePfd();
            status = "Nicht verbunden (" + reason + ")";
            last = null;
            prevStreamElapsed = -1;
        }
        log("Getrennt: " + reason);
        if (app != null) {
            try {
                app.stopService(new Intent(app, LinkService.class));
            } catch (Exception ignored) {
            }
        }
        notifyObservers();
    }
}
