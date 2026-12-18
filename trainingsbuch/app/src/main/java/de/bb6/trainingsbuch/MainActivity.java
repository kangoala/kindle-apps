package de.bb6.trainingsbuch;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Typeface;
import android.hardware.usb.UsbAccessory;
import android.hardware.usb.UsbManager;
import android.os.Build;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.GridLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import de.bb6.trainingsbuch.proto.StreamData;
import de.bb6.trainingsbuch.ui.BarChart;
import de.bb6.trainingsbuch.ui.Chart;
import de.bb6.trainingsbuch.ui.SeriesChart;
import de.bb6.trainingsbuch.ui.Ui;

public class MainActivity extends Activity implements Link.Observer {
    private static final String ACTION_PERMISSION = "de.bb6.trainingsbuch.USB_ERLAUBNIS";
    private static final int REQ_STORAGE = 7;
    private static final int REQ_IMPORT = 8;
    private static final int REQ_BT_ON = 9;
    private static final int REQ_FOLDER = 11;
    private static final int REQ_LOCATION = 10;
    private BtScan btScan;
    private LinearLayout btList;
    private TextView btState;
    private boolean updateRunning;

    private enum Screen {HOME, LIST, DETAIL, MANUAL, LOG, HELP, GRAPH, STATS, PROFILES, PROGRAMS, PROGRAM_EDIT, BLUETOOTH, SYNC}

    private Screen screen = Screen.HOME;
    private long detailId;
    private Screen detailBack = Screen.LIST;
    // Diagramm-Ansicht: eingeschaltete Kurven (Bits) und Glättung in Sekunden
    private int graphMask = 1 | 2 | 4;
    private int graphSmooth = 5;
    // Übersicht
    private int statsPeriod = Stats.WEEK, statsMetric = 0, statsPage = 0, statsSel = -1;
    private Stats.Bucket statsCurrent;
    // Programm, das gerade bearbeitet wird
    private Profiles.Program editing;
    private FrameLayout root;
    private final Link link = Link.get();

    // Felder der Startseite, die laufend aktualisiert werden
    private TextView statusView, stateView, recView;
    private TextView[] tiles;
    private TextView logView;
    private Runnable afterPermission;

    private final BroadcastReceiver usbReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context c, Intent i) {
            String a = i.getAction();
            UsbAccessory acc = i.getParcelableExtra(UsbManager.EXTRA_ACCESSORY);
            if (ACTION_PERMISSION.equals(a)) {
                if (i.getBooleanExtra(UsbManager.EXTRA_PERMISSION_GRANTED, false) && acc != null) {
                    link.connectUsb(MainActivity.this, acc);
                } else {
                    link.log("USB-Erlaubnis verweigert");
                    toast("Ohne Erlaubnis kann die App die Konsole nicht lesen.");
                }
            } else if (UsbManager.ACTION_USB_ACCESSORY_DETACHED.equals(a)) {
                link.log("USB-Zubehör abgezogen");
                link.disconnect("Kabel abgezogen");
            }
        }
    };

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        link.init(this);
        root = new FrameLayout(this);
        root.setBackgroundColor(Ui.BG);
        setContentView(root);
        IntentFilter f = new IntentFilter(ACTION_PERMISSION);
        f.addAction(UsbManager.ACTION_USB_ACCESSORY_DETACHED);
        registerReceiver(usbReceiver, f);
        show(Screen.HOME);
        handleIntent(getIntent());
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handleIntent(intent);
    }

    private void handleIntent(Intent i) {
        if (i == null) return;
        if (UsbManager.ACTION_USB_ACCESSORY_ATTACHED.equals(i.getAction())) {
            UsbAccessory acc = i.getParcelableExtra(UsbManager.EXTRA_ACCESSORY);
            if (acc != null) link.connectUsb(this, acc);
        }
        String demo = i.getStringExtra("demo");
        if (demo != null) {
            i.removeExtra("demo");
            if (demo.startsWith("live")) {
                int secs = 300;
                try {
                    secs = Integer.parseInt(demo.substring(4));
                } catch (Exception ignored) {
                }
                link.startDemo(this, secs, 100);
            } else if (demo.equals("seed")) {
                seedExamples();
                if (root != null) show(screen);
            } else if (demo.equals("dav")) {
                // Test: Netzwerkspeicher einrichten (Adresse/Benutzer/Passwort aus dem Aufruf)
                Sync.configure(this, i.getStringExtra("davUrl"), i.getStringExtra("davUser"), i.getStringExtra("davPass"));
                if (root != null) runSyncTask(true);
            } else if (demo.equals("profiles")) {
                seedProfiles();
                if (root != null) show(screen);
            } else if (demo.equals("stop")) {
                link.disconnect("Test beendet");
            }
        }
        String imp = i.getStringExtra("import");
        if (imp != null) {
            i.removeExtra("import");
            try {
                startImport(new java.io.FileInputStream(imp));
            } catch (Exception e) {
                toast("Datei nicht lesbar: " + e.getMessage());
            }
        }
        if ("laden".equals(i.getStringExtra("update")) && root != null) {
            i.removeExtra("update");
            startUpdate(); // Test: neueste Version laden und Installer öffnen
        }
        String open = i.getStringExtra("open");
        if (open != null && root != null) {
            i.removeExtra("open");
            if (open.equals("stats")) show(Screen.STATS);
            else if (open.startsWith("graph")) {
                List<Workout> all = Store.all(this, Profiles.activeId(this));
                if (!all.isEmpty()) {
                    detailId = all.get(0).id;
                    show(Screen.GRAPH);
                }
            }
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        link.addObserver(this);
        checkAccessory();
        onLinkChanged();
        autoCheckUpdate();
        autoSync();
    }

    @Override
    protected void onPause() {
        link.removeObserver(this);
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        try {
            unregisterReceiver(usbReceiver);
        } catch (Exception ignored) {
        }
        super.onDestroy();
    }

    /** App wurde von Hand geöffnet, Kabel steckt aber schon: Erlaubnis holen und verbinden. */
    private void checkAccessory() {
        if (link.connected) return;
        UsbManager um = (UsbManager) getSystemService(USB_SERVICE);
        UsbAccessory[] list = null;
        try {
            list = um.getAccessoryList();
        } catch (Exception ignored) {
        }
        if (list == null || list.length == 0) return;
        UsbAccessory acc = list[0];
        if (um.hasPermission(acc)) {
            link.connectUsb(this, acc);
        } else {
            link.log("Frage nach USB-Erlaubnis für " + acc.getModel());
            PendingIntent pi = PendingIntent.getBroadcast(this, 0, new Intent(ACTION_PERMISSION), 0);
            um.requestPermission(acc, pi);
        }
    }

    @Override
    public void onConfigurationChanged(android.content.res.Configuration c) {
        super.onConfigurationChanged(c);
        if (screen != Screen.MANUAL) show(screen); // Eingaben im Formular nicht verlieren
    }

    // ---------- Navigation ----------

    private void show(Screen s) {
        screen = s;
        statusView = stateView = recView = logView = null;
        tiles = null;
        root.removeAllViews();
        View v;
        switch (s) {
            case LIST:
                v = buildList();
                break;
            case DETAIL:
                v = buildDetail();
                break;
            case MANUAL:
                v = buildManual();
                break;
            case LOG:
                v = buildLog();
                break;
            case HELP:
                v = buildHelp();
                break;
            case GRAPH:
                v = buildGraph();
                break;
            case STATS:
                v = buildStats();
                break;
            case PROFILES:
                v = buildProfiles();
                break;
            case PROGRAMS:
                v = buildPrograms();
                break;
            case PROGRAM_EDIT:
                v = buildProgramEdit();
                break;
            case BLUETOOTH:
                v = buildBluetooth();
                break;
            case SYNC:
                v = buildSync();
                break;
            default:
                v = buildHome();
        }
        root.addView(v);
        onLinkChanged();
    }

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        if (keyCode == KeyEvent.KEYCODE_BACK && screen != Screen.HOME) {
            back();
            return true;
        }
        return super.onKeyDown(keyCode, event);
    }

    private void back() {
        if (screen == Screen.DETAIL) show(detailBack);
        else if (screen == Screen.GRAPH) show(Screen.DETAIL);
        else if (screen == Screen.PROGRAM_EDIT) show(Screen.PROGRAMS);
        else if (screen == Screen.BLUETOOTH) show(Screen.HELP);
        else if (screen == Screen.SYNC) show(Screen.LIST);
        else show(Screen.HOME);
    }

    private LinearLayout page(String title, boolean back) {
        LinearLayout v = Ui.vbox(this);
        int p = Ui.dp(this, 14);
        v.setPadding(p, p, p, p);
        LinearLayout head = Ui.hbox(this);
        if (back) {
            Button b = Ui.button(this, "‹ Zurück", Ui.PANEL_LIGHT);
            b.setOnClickListener(x -> back());
            head.addView(b);
            LinearLayout.LayoutParams lp = (LinearLayout.LayoutParams) b.getLayoutParams();
            lp.rightMargin = Ui.dp(this, 12);
        }
        head.addView(Ui.text(this, title, 26, Ui.TEXT, true));
        v.addView(head);
        return v;
    }

    private ScrollView scroll(View content) {
        ScrollView sv = new ScrollView(this);
        sv.setFillViewport(true);
        sv.addView(content);
        return sv;
    }

    // ---------- Startseite ----------

    private static final String[] TILE_NAMES = {"Zeit", "Strecke", "Tempo", "Puls", "Kalorien", "U/min", "Steigung", "Stufe", "Watt"};

    private View buildHome() {
        LinearLayout v = page("Trainingsbuch", false);
        v.addView(profileButton(), Ui.fillWidth(this, 8));
        String newer = Updater.newerVersion(this);
        if (newer != null) {
            Button up = Ui.button(this, "Neue Version " + newer + " verfügbar – jetzt aktualisieren", Ui.YELLOW);
            up.setOnClickListener(x -> startUpdate());
            v.addView(up, Ui.fillWidth(this, 8));
        }
        statusView = Ui.text(this, "", 18, Ui.TEXT, true);
        statusView.setGravity(Gravity.CENTER_VERTICAL);
        int p = Ui.dp(this, 12);
        statusView.setPadding(p, p, p, p);
        v.addView(statusView, Ui.fillWidth(this, 10));

        LinearLayout row = Ui.hbox(this);
        stateView = Ui.text(this, "", 16, Ui.MUTED, false);
        recView = Ui.text(this, "", 16, Ui.RED, true);
        row.addView(stateView, Ui.weight(1));
        row.addView(recView);
        v.addView(row, Ui.fillWidth(this, 8));

        GridLayout grid = new GridLayout(this);
        boolean wide = getResources().getConfiguration().screenWidthDp > getResources().getConfiguration().screenHeightDp;
        int cols = wide ? 5 : 3;
        grid.setColumnCount(cols);
        tiles = new TextView[TILE_NAMES.length];
        int m = Ui.dp(this, 5);
        for (int i = 0; i < TILE_NAMES.length; i++) {
            LinearLayout t = Ui.vbox(this);
            t.setBackground(Ui.round(Ui.PANEL, Ui.dp(this, 12)));
            t.setPadding(p, p, p, p);
            t.setGravity(Gravity.CENTER_HORIZONTAL);
            TextView name = Ui.text(this, TILE_NAMES[i], 15, Ui.MUTED, false);
            name.setGravity(Gravity.CENTER);
            tiles[i] = Ui.text(this, "–", wide ? 28 : 26, Ui.TEXT, true);
            tiles[i].setGravity(Gravity.CENTER);
            t.addView(name);
            t.addView(tiles[i]);
            GridLayout.LayoutParams lp = new GridLayout.LayoutParams(GridLayout.spec(i / cols, 1f), GridLayout.spec(i % cols, 1f));
            lp.width = 0;
            lp.setMargins(m, m, m, m);
            grid.addView(t, lp);
        }
        v.addView(grid, Ui.fillWidth(this, 8));

        int count = Store.all(this, Profiles.activeId(this)).size();
        LinearLayout r1 = Ui.hbox(this);
        Button list = Ui.button(this, "Meine Trainings (" + count + ")", Ui.ACCENT);
        list.setOnClickListener(x -> show(Screen.LIST));
        Button stats = Ui.button(this, "Übersicht", Ui.GREEN);
        stats.setOnClickListener(x -> {
            statsPage = 0;
            statsSel = -1;
            show(Screen.STATS);
        });
        LinearLayout.LayoutParams l0 = Ui.weight(1);
        l0.rightMargin = Ui.dp(this, 8);
        r1.addView(list, l0);
        r1.addView(stats, Ui.weight(1));
        v.addView(r1, Ui.fillWidth(this, 14));

        LinearLayout r2 = Ui.hbox(this);
        LinearLayout rp = Ui.hbox(this);
        Button progs = Ui.button(this, "Meine Programme", Ui.BLUE);
        progs.setOnClickListener(x -> show(Screen.PROGRAMS));
        Button profs = Ui.button(this, "Teilnehmer verwalten", Ui.PANEL_LIGHT);
        profs.setOnClickListener(x -> show(Screen.PROFILES));
        LinearLayout.LayoutParams lpp = Ui.weight(1);
        lpp.rightMargin = Ui.dp(this, 8);
        rp.addView(progs, lpp);
        rp.addView(profs, Ui.weight(1));
        v.addView(rp, Ui.fillWidth(this, 8));

        Button manual = Ui.button(this, "Von Hand eintragen", Ui.BLUE);
        manual.setOnClickListener(x -> show(Screen.MANUAL));
        Button help = Ui.button(this, "Hilfe", Ui.PANEL_LIGHT);
        help.setOnClickListener(x -> show(Screen.HELP));
        LinearLayout.LayoutParams l1 = Ui.weight(1);
        l1.rightMargin = Ui.dp(this, 8);
        r2.addView(manual, l1);
        r2.addView(help, Ui.weight(1));
        v.addView(r2, Ui.fillWidth(this, 8));

        LinearLayout r3 = Ui.hbox(this);
        Button log = Ui.button(this, "Verbindungsprotokoll", Ui.PANEL_LIGHT);
        log.setOnClickListener(x -> show(Screen.LOG));
        boolean miles = AutoExport.miles(this);
        Button unit = Ui.button(this, miles ? "Einheit: Meilen" : "Einheit: km", Ui.PANEL_LIGHT);
        unit.setOnClickListener(x -> {
            AutoExport.prefs(this).edit().putBoolean("meilen", !AutoExport.miles(this)).apply();
            show(Screen.HOME);
        });
        LinearLayout.LayoutParams l2 = Ui.weight(1);
        l2.rightMargin = Ui.dp(this, 8);
        r3.addView(log, l2);
        r3.addView(unit, Ui.weight(1));
        v.addView(r3, Ui.fillWidth(this, 8));
        return scroll(v);
    }

    private double f() {
        return AutoExport.factor(this);
    }

    private String km() {
        return AutoExport.miles(this) ? "mi" : "km";
    }

    private String kmh() {
        return AutoExport.miles(this) ? "mph" : "km/h";
    }

    private boolean wasRecording;

    private static void set(TextView t, CharSequence s) {
        if (!s.toString().equals(t.getText().toString())) t.setText(s);
    }

    @Override
    public void onLinkChanged() {
        boolean on = link.connected;
        boolean rec = link.isRecording();
        if (rec != wasRecording) {
            wasRecording = rec;
            // Training beendet oder begonnen: Startseite neu aufbauen (Anzahl der Trainings)
            if (screen == Screen.HOME && statusView != null) {
                show(Screen.HOME);
                return;
            }
        }
        if (on) getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        else getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        if (statusView != null) {
            String s = on ? "● " + link.status + " – " + link.deviceName()
                    : "○ " + link.status + "\nTablet per USB-Kabel an die Konsole anschließen.";
            set(statusView, s);
            if (statusView.getTag() != Boolean.valueOf(on)) {
                statusView.setTag(on);
                statusView.setBackground(Ui.round(on ? Ui.GREEN : Ui.PANEL_LIGHT, Ui.dp(this, 10)));
            }
        }
        StreamData d = link.last;
        if (stateView != null) {
            set(stateView, d == null ? (on ? "Warte auf Daten der Konsole …" : "")
                    : "Konsole: " + d.stateText());
            set(recView, link.isRecording() ? "● Aufnahme läuft" : "");
        }
        if (tiles != null) {
            if (d == null) {
                for (TextView t : tiles) set(t, "–");
            } else {
                set(tiles[0], duration(d.elapsedSeconds));
                set(tiles[1], String.format(Locale.GERMANY, "%.2f %s", d.distance * f(), km()));
                set(tiles[2], String.format(Locale.GERMANY, "%.1f %s", d.speed * f(), kmh()));
                set(tiles[3], d.heartRate > 0 ? d.heartRate + " ♥" : "–");
                set(tiles[4], d.calories + " kcal");
                set(tiles[5], String.valueOf(d.rpm));
                set(tiles[6], String.format(Locale.GERMANY, "%.1f %%", d.incline));
                set(tiles[7], String.valueOf(d.level));
                set(tiles[8], String.valueOf(d.watts));
            }
        }
        if (logView != null) logView.setText(tail(link.logText(), 400));
    }

    private static String tail(String s, int lines) {
        int idx = s.length();
        for (int i = 0; i < lines && idx > 0; i++) {
            idx = s.lastIndexOf('\n', idx - 1);
            if (idx < 0) return s;
        }
        return s.substring(idx + 1);
    }

    static String duration(int sec) {
        int h = sec / 3600, m = (sec / 60) % 60, s = sec % 60;
        return h > 0 ? String.format(Locale.GERMANY, "%d:%02d:%02d", h, m, s)
                : String.format(Locale.GERMANY, "%d:%02d", m, s);
    }

    // ---------- Liste ----------

    private final SimpleDateFormat dayFmt = new SimpleDateFormat("EE dd.MM.yyyy  HH:mm", Locale.GERMANY);

    private View buildList() {
        LinearLayout v = page("Trainings von " + Profiles.active(this).name, true);
        v.addView(profileButton(), Ui.fillWidth(this, 8));
        List<Workout> all = Store.all(this, Profiles.activeId(this));
        if (all.isEmpty()) {
            v.addView(Ui.text(this, "Noch keine Trainings gespeichert. Sobald die Konsole verbunden ist "
                    + "und Sie trainieren, erscheinen sie hier automatisch.", 18, Ui.MUTED, false), Ui.fillWidth(this, 16));
        } else {
            // Summen
            int n = 0, secs = 0, cal = 0;
            double dist = 0;
            Calendar c = Calendar.getInstance();
            c.add(Calendar.DAY_OF_YEAR, -30);
            for (Workout w : all) {
                if (w.start >= c.getTimeInMillis()) {
                    n++;
                    secs += w.durationSec;
                    dist += w.distance;
                    cal += w.calories;
                }
            }
            TextView sum = Ui.text(this, String.format(Locale.GERMANY,
                    "Letzte 30 Tage: %d Trainings · %s · %.1f %s · %d kcal",
                    n, duration(secs).replaceAll(":\\d\\d$", "") + (secs >= 3600 ? " Std." : " Min."), dist * f(), km(), cal), 16, Ui.TEXT, false);
            int p = Ui.dp(this, 10);
            sum.setPadding(p, p, p, p);
            sum.setBackground(Ui.round(Ui.PANEL_LIGHT, Ui.dp(this, 8)));
            v.addView(sum, Ui.fillWidth(this, 10));
            for (Workout w : all) v.addView(row(w), Ui.fillWidth(this, 8));
        }
        Button csv = Ui.button(this, "Als Tabelle speichern (für Excel)", Ui.BLUE);
        csv.setOnClickListener(x -> withStorage(() -> {
            try {
                File f = Store.exportCsv(this, AutoExport.miles(this));
                info("Gespeichert", "Die Tabelle liegt jetzt unter:\n\n" + Store.lastWhere
                        + "\n\nAm PC: Tablet per USB anschließen, „Dateien übertragen“ wählen, diesen Ordner öffnen.");
            } catch (Exception e) {
                toast("Fehler: " + e.getMessage());
            }
        }));
        v.addView(csv, Ui.fillWidth(this, 16));
        if (Folder.supported()) {
            String lbl = Folder.label(this);
            Button fold = Ui.button(this, lbl == null ? "Speicherordner wählen (z. B. Cloud oder SD-Karte)"
                    : "Speicherordner: " + lbl + "  (ändern)", Ui.PANEL_LIGHT);
            fold.setOnClickListener(x -> chooseFolder());
            v.addView(fold, Ui.fillWidth(this, 10));
            if (lbl != null) {
                v.addView(Ui.text(this, "Nach jedem Training landen die Tabellen automatisch auch in diesem Ordner.",
                        14, Ui.MUTED, false), Ui.fillWidth(this, 4));
            }
        }
        Button net = Ui.button(this, Sync.configured(this) ? "Netzwerkspeicher: eingerichtet (Abgleich)"
                : "Netzwerkspeicher einrichten (z. B. WD My Cloud)", Ui.PANEL_LIGHT);
        net.setOnClickListener(x -> show(Screen.SYNC));
        v.addView(net, Ui.fillWidth(this, 10));
        Button imp = Ui.button(this, "Alte Trainings aus LFconnect übernehmen", Ui.PANEL_LIGHT);
        imp.setOnClickListener(x -> askImport());
        v.addView(imp, Ui.fillWidth(this, 10));
        return scroll(v);
    }

    private View row(Workout w) {
        LinearLayout r = Ui.vbox(this);
        int p = Ui.dp(this, 12);
        r.setPadding(p, p, p, p);
        r.setBackground(Ui.round(Ui.PANEL, Ui.dp(this, 10)));
        r.addView(Ui.text(this, dayFmt.format(new Date(w.start)) + "  ·  " + w.device, 17, Ui.TEXT, true));
        StringBuilder sb = new StringBuilder();
        sb.append(duration(w.durationSec)).append(" Min.");
        if (w.distance > 0) sb.append("  ·  ").append(String.format(Locale.GERMANY, "%.2f %s", w.distance * f(), km()));
        if (w.calories > 0) sb.append("  ·  ").append(w.calories).append(" kcal");
        if (w.avgHr > 0) sb.append("  ·  Puls Ø ").append(w.avgHr);
        if (!"Konsole".equals(w.source)) sb.append("  ·  ").append(w.source);
        r.addView(Ui.text(this, sb.toString(), 16, Ui.MUTED, false));
        r.setClickable(true);
        r.setOnClickListener(x -> {
            detailId = w.id;
            detailBack = screen;
            show(Screen.DETAIL);
        });
        return r;
    }

    // ---------- Einzelansicht ----------

    private static final String[][] SUMMARY_NAMES = {
            {"duration", "Dauer (Sek.)"}, {"distance", "Strecke"}, {"calories", "Kalorien"},
            {"average-heart-rate", "Puls Durchschnitt"}, {"average-speed", "Tempo Durchschnitt"},
            {"average-pace", "Durchschnittliche Zeit je Einheit"}, {"average-incline", "Steigung Durchschnitt"},
            {"average-level", "Stufe Durchschnitt"}, {"average-watts", "Watt Durchschnitt"},
            {"average-mets", "METs Durchschnitt"}, {"distance-climbed", "Höhe/Stufen"}, {"units", "Einheiten-Kennung"}};

    private View buildDetail() {
        Workout w = Store.find(this, detailId);
        LinearLayout v = page("Training", true);
        if (w == null) {
            v.addView(Ui.text(this, "Nicht gefunden.", 18, Ui.MUTED, false));
            return scroll(v);
        }
        v.addView(Ui.text(this, dayFmt.format(new Date(w.start)) + " Uhr  ·  " + w.device + "  ·  " + w.source,
                18, Ui.TEXT, true), Ui.fillWidth(this, 10));
        GridLayout g = new GridLayout(this);
        g.setColumnCount(2);
        addPair(g, "Dauer", duration(w.durationSec) + " Min.");
        addPair(g, "Strecke", String.format(Locale.GERMANY, "%.2f %s", w.distance * f(), km()));
        addPair(g, "Kalorien", w.calories + " kcal");
        addPair(g, "Puls", w.avgHr > 0 ? "Ø " + w.avgHr + " · max " + w.maxHr : "–");
        addPair(g, "Tempo", w.avgSpeed > 0 ? String.format(Locale.GERMANY, "Ø %.1f · max %.1f %s", w.avgSpeed * f(), w.maxSpeed * f(), kmh()) : "–");
        if (w.avgRpm > 0) addPair(g, "U/min", "Ø " + w.avgRpm + " · max " + w.maxRpm);
        if (w.climbed > 0) addPair(g, "Höhe/Stufen", String.valueOf(w.climbed));
        if (!TextUtils.isEmpty(w.program)) addPair(g, "Programm", w.program);
        addPair(g, "Teilnehmer", Profiles.get(this, w.profile).name);
        if (!TextUtils.isEmpty(w.note)) addPair(g, "Notiz", w.note);
        v.addView(g, Ui.fillWidth(this, 8));

        if (w.samples.size() > 1) {
            v.addView(Ui.text(this, "Verlauf:  rot = Puls,  blau = Tempo,  grün = U/min", 15, Ui.MUTED, false), Ui.fillWidth(this, 12));
            Chart ch = new Chart(this, w.samples, kmh(), f());
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, Ui.dp(this, 200));
            lp.topMargin = Ui.dp(this, 4);
            ch.setBackground(Ui.round(Ui.PANEL, Ui.dp(this, 10)));
            ch.setOnClickListener(x -> show(Screen.GRAPH));
            v.addView(ch, lp);
            Button big = Ui.button(this, "Diagramm groß anzeigen", Ui.ACCENT);
            big.setOnClickListener(x -> show(Screen.GRAPH));
            v.addView(big, Ui.fillWidth(this, 8));
        }

        Map<String, String> sm = w.summary();
        if (!sm.isEmpty()) {
            v.addView(Ui.text(this, "Zusammenfassung der Konsole", 18, Ui.TEXT, true), Ui.fillWidth(this, 14));
            GridLayout g2 = new GridLayout(this);
            g2.setColumnCount(2);
            for (String[] kv : SUMMARY_NAMES) {
                String val = sm.get(kv[0]);
                if (val != null && !val.isEmpty()) addPair(g2, kv[1], val);
            }
            v.addView(g2, Ui.fillWidth(this, 4));
        }

        if (w.samples.size() > 1) {
            Button series = Ui.button(this, "Verlauf als Tabelle speichern (5-Sekunden-Mittel)", Ui.BLUE);
            series.setOnClickListener(x -> withStorage(() -> {
                try {
                    File file = Store.exportSeries(this, w, AutoExport.miles(this), 5);
                    info("Gespeichert", "Der Verlauf liegt jetzt unter:\n\n" + Store.lastWhere
                            + "\n\nDie Datei lässt sich mit Excel oder LibreOffice Calc öffnen und als Diagramm darstellen.");
                } catch (Exception e) {
                    toast("Fehler: " + e.getMessage());
                }
            }));
            v.addView(series, Ui.fillWidth(this, 18));
        }

        Button del = Ui.button(this, "Training löschen", Ui.RED);
        del.setOnClickListener(x -> new AlertDialog.Builder(this)
                .setTitle("Training löschen?")
                .setMessage("Das Training vom " + dayFmt.format(new Date(w.start)) + " wird endgültig gelöscht.")
                .setPositiveButton("Löschen", (d, i) -> {
                    Store.delete(this, w);
                    AutoExport.run(this);
                    show(Screen.LIST);
                })
                .setNegativeButton("Abbrechen", null)
                .show());
        v.addView(del, Ui.fillWidth(this, 18));
        return scroll(v);
    }

    private void addPair(GridLayout g, String k, String val) {
        TextView a = Ui.text(this, k, 17, Ui.MUTED, false);
        TextView b = Ui.text(this, val, 17, Ui.TEXT, true);
        int p = Ui.dp(this, 4);
        a.setPadding(0, p, Ui.dp(this, 20), p);
        b.setPadding(0, p, 0, p);
        g.addView(a);
        g.addView(b);
    }

    // ---------- Diagramm-Ansicht ----------

    private static final String[] GRAPH_NAMES = {"Puls", "Tempo", "U/min", "Watt", "Steigung", "Stufe"};
    private static final int PURPLE = android.graphics.Color.parseColor("#B07CE8");

    private List<SeriesChart.Series> graphSeries() {
        SeriesChart.Series[] all = {
                new SeriesChart.Series(1, "Puls", Ui.RED, "", 1, 0, true),
                new SeriesChart.Series(2, "Tempo", Ui.BLUE, kmh(), 0.1 * f(), 1, false),
                new SeriesChart.Series(6, "U/min", Ui.GREEN, "", 1, 0, false),
                new SeriesChart.Series(5, "Watt", Ui.YELLOW, "W", 1, 0, false),
                new SeriesChart.Series(3, "Steigung", Ui.ACCENT, "%", 0.1, 1, false),
                new SeriesChart.Series(4, "Stufe", PURPLE, "", 1, 0, false)};
        List<SeriesChart.Series> out = new ArrayList<>();
        for (int i = 0; i < all.length; i++) if ((graphMask & (1 << i)) != 0) out.add(all[i]);
        return out;
    }

    private View buildGraph() {
        Workout w = Store.find(this, detailId);
        LinearLayout v = page("Diagramm", true);
        if (w == null) {
            v.addView(Ui.text(this, "Nicht gefunden.", 18, Ui.MUTED, false));
            return v;
        }
        v.addView(Ui.text(this, dayFmt.format(new Date(w.start)) + " Uhr  ·  " + w.device + "  ·  "
                + duration(w.durationSec) + " Min.", 16, Ui.TEXT, true), Ui.fillWidth(this, 6));
        // Welche Größen hat das Training überhaupt?
        boolean[] has = new boolean[GRAPH_NAMES.length];
        int[] cols = {1, 2, 6, 5, 3, 4};
        for (int[] s : w.samples) {
            for (int i = 0; i < cols.length; i++) if (cols[i] < s.length && s[cols[i]] != 0) has[i] = true;
        }
        SeriesChart ch = new SeriesChart(this, w.samples);
        ch.setBackground(Ui.round(Ui.PANEL, Ui.dp(this, 10)));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f);
        lp.topMargin = Ui.dp(this, 8);
        v.addView(ch, lp);
        v.addView(Ui.text(this, "Mit dem Finger über das Diagramm fahren, um die genauen Werte zu sehen. "
                + "Jede Kurve hat ihren eigenen Maßstab (links die erste, rechts die zweite eingeschaltete).",
                14, Ui.MUTED, false), Ui.fillWidth(this, 6));

        boolean wide = getResources().getConfiguration().screenWidthDp > getResources().getConfiguration().screenHeightDp;
        GridLayout g = new GridLayout(this);
        int nCols = wide ? 6 : 3;
        g.setColumnCount(nCols);
        int[] colors = {Ui.RED, Ui.BLUE, Ui.GREEN, Ui.YELLOW, Ui.ACCENT, PURPLE};
        int m = Ui.dp(this, 3);
        for (int i = 0; i < GRAPH_NAMES.length; i++) {
            final int bit = 1 << i;
            boolean on = (graphMask & bit) != 0;
            Button b = Ui.button(this, (on ? "✓ " : "") + GRAPH_NAMES[i], on ? colors[i] : Ui.PANEL_LIGHT);
            b.setMinHeight(Ui.dp(this, 44));
            b.setMinimumHeight(Ui.dp(this, 44));
            if (!has[i]) b.setAlpha(0.45f);
            b.setOnClickListener(x -> {
                graphMask ^= bit;
                show(Screen.GRAPH);
            });
            GridLayout.LayoutParams gl = new GridLayout.LayoutParams(GridLayout.spec(i / nCols, 1f), GridLayout.spec(i % nCols, 1f));
            gl.width = 0;
            gl.setMargins(m, m, m, m);
            g.addView(b, gl);
        }
        v.addView(g, Ui.fillWidth(this, 6));

        LinearLayout r = Ui.hbox(this);
        r.addView(Ui.text(this, "Glätten:", 16, Ui.MUTED, false));
        int[] opts = {1, 5, 30, 60};
        String[] names = {"aus", "5 s", "30 s", "1 min"};
        for (int i = 0; i < opts.length; i++) {
            final int o = opts[i];
            Button b = Ui.button(this, names[i], graphSmooth == o ? Ui.BLUE : Ui.PANEL_LIGHT);
            b.setMinHeight(Ui.dp(this, 44));
            b.setMinimumHeight(Ui.dp(this, 44));
            b.setOnClickListener(x -> {
                graphSmooth = o;
                show(Screen.GRAPH);
            });
            LinearLayout.LayoutParams bl = Ui.weight(1);
            bl.leftMargin = Ui.dp(this, 6);
            r.addView(b, bl);
        }
        v.addView(r, Ui.fillWidth(this, 4));
        ch.setSeries(graphSeries(), graphSmooth);
        return v;
    }

    // ---------- Übersicht ----------

    private static final String[] METRIC_NAMES = {"Dauer", "Strecke", "Kalorien", "Anzahl"};

    private View buildStats() {
        LinearLayout v = page("Übersicht", true);
        v.addView(profileButton(), Ui.fillWidth(this, 8));
        List<Workout> all = Store.all(this, Profiles.activeId(this));
        LinearLayout pr = Ui.hbox(this);
        for (int i = 0; i < Stats.PERIOD_NAMES.length; i++) {
            final int p = i;
            Button b = Ui.button(this, Stats.PERIOD_NAMES[i], statsPeriod == i ? Ui.ACCENT : Ui.PANEL_LIGHT);
            b.setOnClickListener(x -> {
                if (p == statsPeriod) return;
                // beim Datum der ausgewählten Säule bleiben
                Stats.Bucket cur = statsCurrent;
                long anchor = System.currentTimeMillis();
                if (cur != null) {
                    anchor = cur.from;
                    if (p < statsPeriod && !cur.workouts.isEmpty()) {
                        anchor = cur.workouts.get(cur.workouts.size() - 1).start; // feiner: letztes Training darin
                    } else if (statsPeriod == Stats.WEEK && p > statsPeriod) {
                        anchor = cur.from + 3L * 24 * 3600 * 1000; // Donnerstag entscheidet über Monat/Jahr
                    }
                }
                int[] pos = Stats.locate(anchor, p);
                statsPeriod = p;
                statsPage = pos[0];
                statsSel = pos[1];
                show(Screen.STATS);
            });
            LinearLayout.LayoutParams bl = Ui.weight(1);
            if (i > 0) bl.leftMargin = Ui.dp(this, 6);
            pr.addView(b, bl);
        }
        v.addView(pr, Ui.fillWidth(this, 10));
        LinearLayout mr = Ui.hbox(this);
        for (int i = 0; i < METRIC_NAMES.length; i++) {
            final int mIdx = i;
            Button b = Ui.button(this, METRIC_NAMES[i], statsMetric == i ? Ui.BLUE : Ui.PANEL_LIGHT);
            b.setMinHeight(Ui.dp(this, 44));
            b.setMinimumHeight(Ui.dp(this, 44));
            b.setOnClickListener(x -> {
                statsMetric = mIdx;
                show(Screen.STATS);
            });
            LinearLayout.LayoutParams bl = Ui.weight(1);
            if (i > 0) bl.leftMargin = Ui.dp(this, 6);
            mr.addView(b, bl);
        }
        v.addView(mr, Ui.fillWidth(this, 6));

        List<Stats.Bucket> bs = Stats.buckets(all, statsPeriod, statsPage);
        if (statsSel < 0 || statsSel >= bs.size()) statsSel = bs.size() - 1;
        double[] vals = new double[bs.size()];
        String[] labels = new String[bs.size()];
        for (int i = 0; i < bs.size(); i++) {
            vals[i] = metric(bs.get(i));
            labels[i] = bs.get(i).label;
        }
        String unit = statsMetric == 0 ? (statsPeriod >= Stats.MONTH ? "Stunden" : "Minuten")
                : statsMetric == 1 ? km() : statsMetric == 2 ? "kcal" : "Trainings";
        LinearLayout nav = Ui.hbox(this);
        Button older = Ui.button(this, "‹ früher", Ui.PANEL_LIGHT);
        older.setEnabled(Stats.hasOlder(all, bs));
        older.setOnClickListener(x -> {
            statsPage++;
            statsSel = -1;
            show(Screen.STATS);
        });
        Button newer = Ui.button(this, "später ›", Ui.PANEL_LIGHT);
        newer.setEnabled(statsPage > 0);
        newer.setOnClickListener(x -> {
            statsPage--;
            statsSel = -1;
            show(Screen.STATS);
        });
        TextView mid = Ui.text(this, METRIC_NAMES[statsMetric] + " in " + unit, 16, Ui.TEXT, true);
        mid.setGravity(Gravity.CENTER);
        nav.addView(older);
        nav.addView(mid, Ui.weight(1));
        nav.addView(newer);
        v.addView(nav, Ui.fillWidth(this, 10));

        BarChart bc = new BarChart(this);
        bc.setBackground(Ui.round(Ui.PANEL, Ui.dp(this, 10)));
        boolean wide = getResources().getConfiguration().screenWidthDp > getResources().getConfiguration().screenHeightDp;
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, Ui.dp(this, wide ? 220 : 280));
        lp.topMargin = Ui.dp(this, 6);
        v.addView(bc, lp);

        LinearLayout detail = Ui.vbox(this);
        v.addView(detail, Ui.fillWidth(this, 10));
        int dec = statsMetric == 1 || (statsMetric == 0 && statsPeriod >= Stats.MONTH) ? 1 : 0;
        statsCurrent = bs.get(statsSel);
        bc.setData(vals, labels, dec, Ui.GREEN, statsSel, i -> {
            statsSel = i;
            statsCurrent = bs.get(i);
            fillBucket(detail, bs.get(i));
        });
        fillBucket(detail, bs.get(statsSel));

        // Summe über den ganzen sichtbaren Zeitraum
        Stats.Bucket total = new Stats.Bucket();
        for (Stats.Bucket b : bs) for (Workout w : b.workouts) totalAdd(total, w);
        TextView sum = Ui.text(this, "Gesamter Zeitraum (" + bs.get(0).label + " bis " + bs.get(bs.size() - 1).label + "):\n"
                + bucketText(total), 15, Ui.MUTED, false);
        v.addView(sum, Ui.fillWidth(this, 14));
        if (all.isEmpty()) {
            v.addView(Ui.text(this, "Noch keine Trainings gespeichert.", 17, Ui.MUTED, false), Ui.fillWidth(this, 10));
        }
        return scroll(v);
    }

    private static void totalAdd(Stats.Bucket b, Workout w) {
        b.workouts.add(w);
        b.count++;
        b.seconds += w.durationSec;
        b.calories += w.calories;
        b.km += w.distance;
    }

    private double metric(Stats.Bucket b) {
        switch (statsMetric) {
            case 0:
                return statsPeriod >= Stats.MONTH ? Math.round(b.seconds / 360.0) / 10.0 : Math.round(b.seconds / 60.0);
            case 1:
                return Math.round(b.km * f() * 10) / 10.0;
            case 2:
                return b.calories;
            default:
                return b.count;
        }
    }

    private String bucketText(Stats.Bucket b) {
        if (b.count == 0) return "kein Training";
        StringBuilder sb = new StringBuilder();
        sb.append(b.count).append(b.count == 1 ? " Training" : " Trainings");
        sb.append("  ·  ").append(duration(b.seconds).replaceAll(":\\d\\d$", "")).append(b.seconds >= 3600 ? " Std." : " Min.");
        if (b.km > 0) sb.append("  ·  ").append(String.format(Locale.GERMANY, "%.1f %s", b.km * f(), km()));
        if (b.calories > 0) sb.append("  ·  ").append(String.format(Locale.GERMANY, "%,d kcal", b.calories));
        if (b.avgHr() > 0) sb.append("  ·  Puls Ø ").append(b.avgHr());
        return sb.toString();
    }

    private void fillBucket(LinearLayout box, Stats.Bucket b) {
        box.removeAllViews();
        TextView head = Ui.text(this, b.title, 18, Ui.YELLOW, true);
        box.addView(head);
        box.addView(Ui.text(this, bucketText(b), 16, Ui.TEXT, false), Ui.fillWidth(this, 2));
        int shown = 0;
        for (int i = b.workouts.size() - 1; i >= 0 && shown < 31; i--, shown++) {
            box.addView(row(b.workouts.get(i)), Ui.fillWidth(this, 6));
        }
    }

    // ---------- Teilnehmer ----------

    /** Knopf oben auf den Seiten: zeigt das aktive Profil, Antippen wechselt es. */
    private View profileButton() {
        Profiles.Profile p = Profiles.active(this);
        Button b = Ui.button(this, "Teilnehmer: " + p.name + "   (wechseln)", Ui.PANEL_LIGHT);
        b.setOnClickListener(x -> chooseProfile());
        return b;
    }

    private void chooseProfile() {
        List<Profiles.Profile> list = Profiles.all(this);
        String[] items = new String[list.size() + 1];
        int act = Profiles.activeId(this);
        for (int i = 0; i < list.size(); i++) items[i] = (list.get(i).id == act ? "✓ " : "    ") + list.get(i).name;
        items[list.size()] = "Teilnehmer verwalten …";
        new AlertDialog.Builder(this)
                .setTitle("Wer trainiert?")
                .setItems(items, (d, i) -> {
                    if (i == list.size()) {
                        show(Screen.PROFILES);
                    } else {
                        Profiles.setActive(this, list.get(i).id);
                        statsSel = -1;
                        show(screen == Screen.PROGRAM_EDIT || screen == Screen.DETAIL || screen == Screen.GRAPH ? Screen.HOME : screen);
                    }
                })
                .show();
    }

    private View buildProfiles() {
        LinearLayout v = page("Teilnehmer", true);
        v.addView(Ui.text(this, "Vor dem Training oben den Teilnehmer wählen. Das Training wird dann bei ihm gespeichert. "
                + "Alter, Gewicht und Geschlecht bekommt die Konsole mit dem Programm, damit sie die Kalorien richtig berechnet.",
                15, Ui.MUTED, false), Ui.fillWidth(this, 6));
        List<Profiles.Profile> list = Profiles.all(this);
        List<Workout> all = Store.all(this);
        List<Profiles.Program> progs = Profiles.programs(this);
        int act = Profiles.activeId(this);
        for (Profiles.Profile p : list) {
            int n = 0, np = 0;
            for (Workout w : all) if (w.profile == p.id) n++;
            for (Profiles.Program pr : progs) if (pr.profile == p.id) np++;
            LinearLayout r = Ui.vbox(this);
            int pad = Ui.dp(this, 12);
            r.setPadding(pad, pad, pad, pad);
            r.setBackground(Ui.round(p.id == act ? Ui.PANEL_LIGHT : Ui.PANEL, Ui.dp(this, 10)));
            r.addView(Ui.text(this, (p.id == act ? "✓ " : "") + p.name, 19, Ui.TEXT, true));
            r.addView(Ui.text(this, String.format(Locale.GERMANY, "%d Jahre · %.0f kg · %s · %d Trainings · %d Programme",
                    p.age, p.weightKg, p.male ? "männlich" : "weiblich", n, np), 15, Ui.MUTED, false));
            r.setClickable(true);
            r.setOnClickListener(x -> editProfile(p, false));
            v.addView(r, Ui.fillWidth(this, 8));
        }
        Button add = Ui.button(this, "Neuen Teilnehmer anlegen", Ui.GREEN);
        add.setEnabled(list.size() < Profiles.MAX);
        add.setOnClickListener(x -> {
            Profiles.Profile p = new Profiles.Profile();
            p.id = Profiles.nextId(list);
            editProfile(p, true);
        });
        v.addView(add, Ui.fillWidth(this, 14));
        if (list.size() >= Profiles.MAX) {
            v.addView(Ui.text(this, "Es sind schon " + Profiles.MAX + " Teilnehmer angelegt (das Höchste).", 14, Ui.MUTED, false));
        }
        return scroll(v);
    }

    private void editProfile(Profiles.Profile p, boolean isNew) {
        LinearLayout f = Ui.vbox(this);
        int pad = Ui.dp(this, 18);
        f.setPadding(pad, Ui.dp(this, 8), pad, 0);
        EditText name = field(f, "Name", p.name, false);
        EditText age = field(f, "Alter (Jahre)", isNew ? "" : String.valueOf(p.age), true);
        EditText weight = field(f, "Gewicht (kg)", isNew ? "" : String.format(Locale.GERMANY, "%.0f", p.weightKg), true);
        final boolean[] male = {p.male};
        Button g = Ui.button(this, male[0] ? "männlich" : "weiblich", Ui.PANEL_LIGHT);
        g.setOnClickListener(x -> {
            male[0] = !male[0];
            g.setText(male[0] ? "männlich" : "weiblich");
        });
        f.addView(g, Ui.fillWidth(this, 10));
        AlertDialog.Builder b = new AlertDialog.Builder(this)
                .setTitle(isNew ? "Neuer Teilnehmer" : "Teilnehmer bearbeiten")
                .setView(f)
                .setNegativeButton("Abbrechen", null)
                .setPositiveButton("Speichern", (d, i) -> {
                    String n = name.getText().toString().trim();
                    if (n.isEmpty()) {
                        toast("Bitte einen Namen eingeben.");
                        return;
                    }
                    p.name = n;
                    int a = (int) Math.round(Workout.num(age.getText().toString()));
                    if (a >= 5 && a <= 110) p.age = a;
                    double kg = Workout.num(weight.getText().toString());
                    if (kg >= 15 && kg <= 250) p.weightKg = kg;
                    p.male = male[0];
                    List<Profiles.Profile> list = Profiles.all(this);
                    boolean found = false;
                    for (int k = 0; k < list.size(); k++) {
                        if (list.get(k).id == p.id) {
                            list.set(k, p);
                            found = true;
                        }
                    }
                    if (!found) list.add(p);
                    Profiles.saveAll(this, list);
                    if (isNew) Profiles.setActive(this, p.id);
                    show(Screen.PROFILES);
                });
        if (!isNew && p.id != Profiles.FIRST) b.setNeutralButton("Löschen", (d, i) -> deleteProfile(p));
        b.show();
    }

    private void deleteProfile(Profiles.Profile p) {
        List<Workout> ws = Store.all(this, p.id);
        new AlertDialog.Builder(this)
                .setTitle(p.name + " löschen?")
                .setMessage("Dabei werden auch " + ws.size() + " Trainings und alle Programme von " + p.name
                        + " endgültig gelöscht.")
                .setNegativeButton("Abbrechen", null)
                .setPositiveButton("Löschen", (d, i) -> {
                    for (Workout w : ws) Store.delete(this, w);
                    List<Profiles.Program> progs = Profiles.programs(this);
                    for (int k = progs.size() - 1; k >= 0; k--) if (progs.get(k).profile == p.id) progs.remove(k);
                    Profiles.savePrograms(this, progs);
                    List<Profiles.Profile> list = Profiles.all(this);
                    for (int k = list.size() - 1; k >= 0; k--) if (list.get(k).id == p.id) list.remove(k);
                    Profiles.saveAll(this, list);
                    if (Profiles.activeId(this) == p.id) Profiles.setActive(this, Profiles.FIRST);
                    show(Screen.PROFILES);
                })
                .show();
    }

    // ---------- Eigene Programme ----------

    private View buildPrograms() {
        Profiles.Profile pr = Profiles.active(this);
        LinearLayout v = page("Programme von " + pr.name, true);
        v.addView(profileButton(), Ui.fillWidth(this, 8));
        v.addView(Ui.text(this, "Ist das Tablet mit der Konsole verbunden, bekommt die Konsole die Programme aller "
                + "Teilnehmer (zuerst die von " + pr.name + "). Dort steht der Name des Teilnehmers vor dem Programmnamen. "
                + "Wählt man an der Konsole ein Programm, wird das Training bei diesem Teilnehmer gespeichert.",
                15, Ui.MUTED, false), Ui.fillWidth(this, 6));
        List<Profiles.Program> list = Profiles.programs(this, pr.id);
        if (list.isEmpty()) {
            v.addView(Ui.text(this, "Noch keine Programme.", 17, Ui.MUTED, false), Ui.fillWidth(this, 12));
        }
        for (Profiles.Program p : list) {
            LinearLayout r = Ui.vbox(this);
            int pad = Ui.dp(this, 12);
            r.setPadding(pad, pad, pad, pad);
            r.setBackground(Ui.round(Ui.PANEL, Ui.dp(this, 10)));
            r.addView(Ui.text(this, p.name + "  ·  " + Profiles.Program.TYPE_NAMES[p.type], 18, Ui.TEXT, true));
            r.addView(Ui.text(this, p.describe(f(), km()), 15, Ui.MUTED, false));
            r.setClickable(true);
            r.setOnClickListener(x -> {
                editing = p.copy();
                show(Screen.PROGRAM_EDIT);
            });
            v.addView(r, Ui.fillWidth(this, 8));
        }
        Button add = Ui.button(this, "Neues Programm", Ui.GREEN);
        add.setOnClickListener(x -> {
            Profiles.Program p = new Profiles.Program();
            p.id = System.currentTimeMillis();
            p.profile = pr.id;
            p.name = "Programm " + (list.size() + 1);
            editing = p;
            show(Screen.PROGRAM_EDIT);
        });
        v.addView(add, Ui.fillWidth(this, 14));
        return scroll(v);
    }

    /** Eingabefeld, das seinen Wert sofort ins bearbeitete Programm schreibt. */
    private EditText liveField(LinearLayout v, String label, String value, boolean number, StrSink to) {
        EditText e = field(v, label, value, number);
        e.addTextChangedListener(new SimpleWatcher(to));
        return e;
    }

    private interface StrSink {
        void accept(String s);
    }

    private static String plain(double d) {
        return d == Math.rint(d) ? String.valueOf((long) d) : String.format(Locale.GERMANY, "%.1f", d);
    }

    private View buildProgramEdit() {
        Profiles.Program p = editing;
        LinearLayout v = page("Programm", true);
        if (p == null) return scroll(v);
        liveField(v, "Name (kurz, erscheint an der Konsole)", p.name, false, s -> p.name = s.trim());
        Button type = Ui.button(this, "Art: " + Profiles.Program.TYPE_NAMES[p.type], Ui.BLUE);
        type.setOnClickListener(x -> new AlertDialog.Builder(this)
                .setTitle("Art des Programms")
                .setItems(Profiles.Program.TYPE_NAMES, (d, i) -> {
                    p.type = i;
                    if ((i == Profiles.Program.LEVEL_INTERVALS || i == Profiles.Program.HR_INTERVALS) && p.segments.isEmpty()) {
                        boolean hr = i == Profiles.Program.HR_INTERVALS;
                        int[][] def = hr ? new int[][]{{300, 100}, {240, 125}, {120, 140}, {240, 125}, {120, 140}, {300, 105}}
                                : new int[][]{{300, 3}, {180, 8}, {120, 12}, {180, 8}, {120, 12}, {300, 4}};
                        for (int[] s : def) p.segments.add(s.clone());
                    }
                    show(Screen.PROGRAM_EDIT);
                })
                .show());
        v.addView(type, Ui.fillWidth(this, 12));
        int t = p.type;
        String[] help = {
                "Feste Trainingszeit. Gelände und Stufe bestimmen, wie schwer es wird.",
                "Ziel ist eine Strecke. Die Konsole zählt herunter, bis sie geschafft ist.",
                "Ziel ist eine Menge Kalorien.",
                "Die Konsole regelt die Stufe so, dass der Puls beim Zielwert bleibt (Brustgurt oder Handpuls nötig).",
                "Sie legen Abschnitte mit eigener Dauer und Stufe fest, z. B. Aufwärmen, Berg, Erholung.",
                "Sie legen Abschnitte mit eigener Dauer und Zielpuls fest. Die Konsole passt die Stufe an."};
        v.addView(Ui.text(this, help[t], 15, Ui.MUTED, false), Ui.fillWidth(this, 6));
        if (t == Profiles.Program.TIME || t == Profiles.Program.HEART) {
            liveField(v, "Dauer in Minuten (10–99)", String.valueOf(p.minutes), true,
                    s -> p.minutes = (int) Math.round(Workout.num(s)));
        }
        if (t == Profiles.Program.DISTANCE) {
            liveField(v, "Strecke in " + km(), plain(Math.round(p.km * f() * 10) / 10.0), true,
                    s -> p.km = Workout.num(s) / f());
        }
        if (t == Profiles.Program.CALORIES) {
            liveField(v, "Kalorien (100–2000)", String.valueOf(p.kcal), true, s -> p.kcal = (int) Math.round(Workout.num(s)));
        }
        if (t == Profiles.Program.HEART) {
            liveField(v, "Zielpuls (79–180)", String.valueOf(p.targetHr), true, s -> p.targetHr = (int) Math.round(Workout.num(s)));
            Button mode = Ui.button(this, p.vigorous ? "Ausdauer (höherer Puls)" : "Fettverbrennung (ruhiger Puls)", Ui.PANEL_LIGHT);
            mode.setOnClickListener(x -> {
                p.vigorous = !p.vigorous;
                mode.setText(p.vigorous ? "Ausdauer (höherer Puls)" : "Fettverbrennung (ruhiger Puls)");
            });
            v.addView(mode, Ui.fillWidth(this, 10));
        }
        if (t == Profiles.Program.TIME || t == Profiles.Program.DISTANCE || t == Profiles.Program.CALORIES) {
            String[] tn = {"Hügel", "Zufall", "Flach"};
            int[] tv = {Profiles.Program.HILL, Profiles.Program.RANDOM, Profiles.Program.FLAT};
            LinearLayout r = Ui.hbox(this);
            r.addView(Ui.text(this, "Gelände:", 16, Ui.MUTED, false));
            for (int i = 0; i < tn.length; i++) {
                final int val = tv[i];
                Button b = Ui.button(this, tn[i], p.terrain == val ? Ui.ACCENT : Ui.PANEL_LIGHT);
                b.setOnClickListener(x -> {
                    p.terrain = val;
                    show(Screen.PROGRAM_EDIT);
                });
                LinearLayout.LayoutParams bl = Ui.weight(1);
                bl.leftMargin = Ui.dp(this, 6);
                r.addView(b, bl);
            }
            v.addView(r, Ui.fillWidth(this, 12));
        }
        if (t <= Profiles.Program.HEART) {
            liveField(v, t == Profiles.Program.HEART ? "Start-Stufe (1–20)" : "Stufe (1–20)", String.valueOf(p.level), true,
                    s -> p.level = (int) Math.round(Workout.num(s)));
        }
        if (t == Profiles.Program.LEVEL_INTERVALS || t == Profiles.Program.HR_INTERVALS) {
            boolean hr = t == Profiles.Program.HR_INTERVALS;
            BarChart preview = new BarChart(this);
            preview.setBackground(Ui.round(Ui.PANEL, Ui.dp(this, 10)));
            LinearLayout.LayoutParams pl = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, Ui.dp(this, 150));
            pl.topMargin = Ui.dp(this, 10);
            v.addView(preview, pl);
            Runnable refresh = () -> {
                // Säulen je 30 Sekunden, damit lange Abschnitte breiter sind
                List<Double> vals = new ArrayList<>();
                List<String> labs = new ArrayList<>();
                int tSec = 0;
                for (int[] s : p.segments) {
                    for (int k = 0; k < Math.max(1, s[0] / 30); k++) {
                        vals.add((double) s[1]);
                        labs.add((tSec / 60) + "'");
                        tSec += 30;
                    }
                }
                double[] va = new double[vals.size()];
                for (int k = 0; k < va.length; k++) va[k] = vals.get(k);
                preview.setData(va, labs.toArray(new String[0]), 0, hr ? Ui.RED : Ui.ACCENT, -1, null);
            };
            refresh.run();
            TextView total = Ui.text(this, "", 16, Ui.TEXT, true);
            v.addView(total, Ui.fillWidth(this, 6));
            Runnable sum = () -> {
                int s = p.totalSeconds();
                total.setText(String.format(Locale.GERMANY, "Gesamt: %d:%02d Min. in %d Abschnitten", s / 60, s % 60, p.segments.size()));
            };
            sum.run();
            for (int i = 0; i < p.segments.size(); i++) {
                final int idx = i;
                int[] seg = p.segments.get(i);
                LinearLayout r = Ui.hbox(this);
                r.addView(Ui.text(this, (i + 1) + ".", 16, Ui.MUTED, true), new LinearLayout.LayoutParams(Ui.dp(this, 32), -2));
                EditText dur = Ui.edit(this, plain(seg[0] / 60.0), "Min.", true);
                EditText val = Ui.edit(this, String.valueOf(seg[1]), hr ? "Puls" : "Stufe", true);
                dur.addTextChangedListener(new SimpleWatcher(s -> {
                    double m = Workout.num(s);
                    seg[0] = Math.max(30, (int) Math.round(m * 2) * 30); // in halben Minuten
                    sum.run();
                    refresh.run();
                }));
                val.addTextChangedListener(new SimpleWatcher(s -> {
                    seg[1] = (int) Math.round(Workout.num(s));
                    refresh.run();
                }));
                LinearLayout.LayoutParams a = Ui.weight(1);
                a.rightMargin = Ui.dp(this, 6);
                r.addView(Ui.text(this, "Min.", 14, Ui.MUTED, false));
                r.addView(dur, a);
                r.addView(Ui.text(this, hr ? "Puls" : "Stufe", 14, Ui.MUTED, false));
                LinearLayout.LayoutParams b2 = Ui.weight(1);
                b2.rightMargin = Ui.dp(this, 6);
                r.addView(val, b2);
                Button del = Ui.button(this, "✕", Ui.PANEL_LIGHT);
                del.setOnClickListener(x -> {
                    p.segments.remove(idx);
                    show(Screen.PROGRAM_EDIT);
                });
                r.addView(del);
                v.addView(r, Ui.fillWidth(this, 6));
            }
            Button addSeg = Ui.button(this, "Abschnitt hinzufügen", Ui.PANEL_LIGHT);
            addSeg.setEnabled(p.segments.size() < 30);
            addSeg.setOnClickListener(x -> {
                int[] last = p.segments.isEmpty() ? new int[]{120, hr ? 120 : 5} : p.segments.get(p.segments.size() - 1);
                p.segments.add(new int[]{last[0], last[1]});
                show(Screen.PROGRAM_EDIT);
            });
            v.addView(addSeg, Ui.fillWidth(this, 8));
        }

        LinearLayout r = Ui.hbox(this);
        Button save = Ui.button(this, "Speichern", Ui.GREEN);
        save.setOnClickListener(x -> {
            String err = checkProgram(p);
            if (err != null) {
                info("Bitte prüfen", err);
                return;
            }
            Profiles.saveProgram(this, p);
            toast("Gespeichert");
            show(Screen.PROGRAMS);
        });
        Button del = Ui.button(this, "Löschen", Ui.RED);
        del.setOnClickListener(x -> new AlertDialog.Builder(this)
                .setTitle("Programm löschen?")
                .setMessage("„" + p.name + "“ wird gelöscht.")
                .setNegativeButton("Abbrechen", null)
                .setPositiveButton("Löschen", (d, i) -> {
                    Profiles.deleteProgram(this, p.id);
                    show(Screen.PROGRAMS);
                })
                .show());
        LinearLayout.LayoutParams sl = Ui.weight(2);
        sl.rightMargin = Ui.dp(this, 8);
        r.addView(save, sl);
        r.addView(del, Ui.weight(1));
        v.addView(r, Ui.fillWidth(this, 18));
        return scroll(v);
    }

    private String checkProgram(Profiles.Program p) {
        if (p.name.isEmpty()) return "Bitte einen Namen eingeben.";
        int t = p.type;
        if ((t == Profiles.Program.TIME || t == Profiles.Program.HEART) && (p.minutes < 10 || p.minutes > 99))
            return "Die Dauer muss zwischen 10 und 99 Minuten liegen.";
        if (t == Profiles.Program.DISTANCE && (p.km < 0.2 || p.km > 100))
            return "Die Strecke muss zwischen 0,2 und 100 km liegen.";
        if (t == Profiles.Program.CALORIES && (p.kcal < 100 || p.kcal > 2000))
            return "Die Kalorien müssen zwischen 100 und 2000 liegen.";
        if (t == Profiles.Program.HEART && (p.targetHr < 79 || p.targetHr > 180))
            return "Der Zielpuls muss zwischen 79 und 180 liegen.";
        if (t <= Profiles.Program.HEART && (p.level < 1 || p.level > 20))
            return "Die Stufe muss zwischen 1 und 20 liegen.";
        if (t == Profiles.Program.LEVEL_INTERVALS || t == Profiles.Program.HR_INTERVALS) {
            if (p.segments.isEmpty()) return "Bitte mindestens einen Abschnitt anlegen.";
            int s = p.totalSeconds();
            if (s < 600 || s > 99 * 60) return "Alle Abschnitte zusammen müssen zwischen 10 und 99 Minuten dauern.";
            for (int i = 0; i < p.segments.size(); i++) {
                int val = p.segments.get(i)[1];
                if (t == Profiles.Program.LEVEL_INTERVALS && (val < 1 || val > 20))
                    return "Abschnitt " + (i + 1) + ": Die Stufe muss zwischen 1 und 20 liegen.";
                if (t == Profiles.Program.HR_INTERVALS && (val < 79 || val > 180))
                    return "Abschnitt " + (i + 1) + ": Der Puls muss zwischen 79 und 180 liegen.";
            }
        }
        return null;
    }

    private static final class SimpleWatcher implements android.text.TextWatcher {
        private final StrSink to;

        SimpleWatcher(StrSink to) {
            this.to = to;
        }

        @Override
        public void beforeTextChanged(CharSequence s, int a, int b, int c) {
        }

        @Override
        public void onTextChanged(CharSequence s, int a, int b, int c) {
        }

        @Override
        public void afterTextChanged(android.text.Editable s) {
            to.accept(s.toString());
        }
    }

    // ---------- Netzwerkspeicher (Windows-Freigabe/SMB oder WebDAV) ----------

    private void autoSync() {
        if (!Sync.due(this)) return;
        new Thread(() -> {
            Sync.Result r = Sync.run(getApplicationContext());
            runOnUiThread(() -> {
                if (isFinishing()) return;
                if (r.ok && (r.down > 0 || r.deleted > 0 || r.settingsDown)
                        && (screen == Screen.HOME || screen == Screen.LIST || screen == Screen.STATS)) show(screen);
            });
        }, "Abgleich").start();
    }

    private View buildSync() {
        LinearLayout v = page("Netzwerkspeicher", true);
        v.addView(Ui.text(this, "Damit sehen alle Tablets dieselben Trainings, Teilnehmer und Programme. Jedes Tablet legt "
                + "seine Daten in einem Ordner auf dem Netzwerkspeicher (z. B. WD My Cloud) ab und holt die der anderen. "
                + "Die Verbindung läuft nur im Heimnetz über die Windows-Freigabe (SMB). "
                + "Abgeglichen wird beim Öffnen der App und nach jedem Training.",
                15, Ui.MUTED, false), Ui.fillWidth(this, 6));
        EditText url = field(v, "Freigabe, z. B. \\\\192.168.178.20\\Training", Sync.url(this), false);
        url.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_VARIATION_URI);
        EditText user = field(v, "Benutzername am Speicher", Sync.user(this), false);
        user.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        EditText pass = field(v, "Passwort am Speicher", Sync.pass(this), false);
        pass.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD);
        pass.setTypeface(android.graphics.Typeface.DEFAULT);
        LinearLayout r = Ui.hbox(this);
        Button save = Ui.button(this, "Speichern und testen", Ui.GREEN);
        save.setOnClickListener(x -> {
            Sync.configure(this, url.getText().toString(), user.getText().toString(), pass.getText().toString());
            runSyncTask(true);
        });
        Button now = Ui.button(this, "Jetzt abgleichen", Ui.BLUE);
        now.setEnabled(Sync.configured(this));
        now.setOnClickListener(x -> runSyncTask(false));
        LinearLayout.LayoutParams a = Ui.weight(1);
        a.rightMargin = Ui.dp(this, 8);
        r.addView(save, a);
        r.addView(now, Ui.weight(1));
        v.addView(r, Ui.fillWidth(this, 14));
        String last = Sync.lastText(this);
        v.addView(Ui.text(this, last.isEmpty() ? "Noch kein Abgleich." : "Letzter Abgleich " + last, 15, Ui.TEXT, false),
                Ui.fillWidth(this, 10));
        if (Sync.configured(this)) {
            Button off = Ui.button(this, "Abgleich ausschalten", Ui.PANEL_LIGHT);
            off.setOnClickListener(x -> {
                Sync.configure(this, "", "", "");
                show(Screen.SYNC);
            });
            v.addView(off, Ui.fillWidth(this, 14));
        }
        v.addView(Ui.text(this, "Tipp WD My Cloud: Im Browser die Oberfläche der My Cloud öffnen. Unter „Freigaben“ eine "
                + "Freigabe „Training“ anlegen, „Öffentlich“ ausschalten und einem eigenen Benutzer (z. B. „training“) "
                + "Lese- und Schreibzugriff geben. Unter Einstellungen → Netzwerk muss „Windows-Dienste (SMB)“ an sein, "
                + "WebDAV und Fernzugriff (Cloud-Zugang) können aus bleiben. Als Freigabe hier eintragen: "
                + "\\\\<Adresse der My Cloud>\\Training (Adresse steht in der Fritzbox, z. B. 192.168.178.20). "
                + "Benutzer und Passwort sind die des My-Cloud-Benutzers. Das Passwort bleibt nur auf diesem Tablet."
                + (android.os.Build.VERSION.SDK_INT < 24 ? "\n\nAchtung: Dieses Tablet hat Android 6 oder älter, darauf "
                + "geht die Windows-Freigabe nicht. Hier geht nur eine Adresse mit http:// (WebDAV)." : ""),
                14, Ui.MUTED, false), Ui.fillWidth(this, 14));
        return scroll(v);
    }

    private void runSyncTask(boolean testFirst) {
        android.app.ProgressDialog pd = android.app.ProgressDialog.show(this, "Bitte warten",
                testFirst ? "Verbindung wird geprüft …" : "Abgleich läuft …", true);
        new Thread(() -> {
            String test = testFirst ? Sync.test(getApplicationContext()) : null;
            boolean testOk = test == null || test.startsWith("Verbindung klappt");
            Sync.Result r = testOk ? Sync.run(getApplicationContext()) : null;
            runOnUiThread(() -> {
                try {
                    pd.dismiss();
                } catch (Exception ignored) {
                }
                if (isFinishing()) return;
                String msg = (test != null ? test + "\n\n" : "") + (r != null ? (r.ok ? "Abgleich: " : "") + r.text() : "");
                info(r != null && r.ok ? "Abgleich fertig" : "Hat nicht geklappt", msg.trim());
                show(Screen.SYNC);
            });
        }, "Abgleich").start();
    }

    // ---------- Speicherordner ----------

    private void chooseFolder() {
        if (Folder.get(this) == null) {
            pickFolder();
            return;
        }
        new AlertDialog.Builder(this)
                .setTitle("Speicherordner")
                .setMessage("Zurzeit: " + Folder.label(this))
                .setPositiveButton("Anderen Ordner wählen", (d, i) -> pickFolder())
                .setNeutralButton("Nicht mehr verwenden", (d, i) -> {
                    Folder.clear(this);
                    show(Screen.LIST);
                })
                .setNegativeButton("Abbrechen", null)
                .show();
    }

    private void pickFolder() {
        try {
            startActivityForResult(Folder.pickIntent(), REQ_FOLDER);
        } catch (Exception e) {
            info("Keine Ordnerauswahl", "Auf diesem Gerät gibt es keine Ordnerauswahl.");
        }
    }

    // ---------- Update über GitHub ----------

    private void autoCheckUpdate() {
        if (updateRunning || !Updater.shouldCheck(this)) return;
        updateRunning = true;
        new Thread(() -> {
            Updater.Result r = Updater.check();
            Updater.remember(getApplicationContext(), r);
            runOnUiThread(() -> {
                updateRunning = false;
                if (r.ok && Updater.newerVersion(this) != null && screen == Screen.HOME && !isFinishing()) show(Screen.HOME);
            });
        }, "Update-Pruefung").start();
    }

    private void checkUpdateNow() {
        android.app.ProgressDialog pd = android.app.ProgressDialog.show(this, "Bitte warten", "Frage bei GitHub nach …", true);
        new Thread(() -> {
            Updater.Result r = Updater.check();
            Updater.remember(getApplicationContext(), r);
            runOnUiThread(() -> {
                try {
                    pd.dismiss();
                } catch (Exception ignored) {
                }
                if (isFinishing()) return;
                if (!r.ok) {
                    info("Keine Verbindung", r.error);
                } else if (r.code > BuildConfig.VERSION_CODE) {
                    new AlertDialog.Builder(this)
                            .setTitle("Neue Version " + r.name)
                            .setMessage("Installiert ist Version " + BuildConfig.VERSION_NAME + ". Auf GitHub gibt es Version "
                                    + r.name + ".\n\nJetzt herunterladen und installieren? Ihre Trainings bleiben erhalten.")
                            .setPositiveButton("Aktualisieren", (d, i) -> startUpdate())
                            .setNegativeButton("Später", null)
                            .show();
                } else {
                    info("Alles aktuell", "Sie haben schon die neueste Version (" + BuildConfig.VERSION_NAME + ").");
                }
            });
        }, "Update-Pruefung").start();
    }

    private void startUpdate() {
        android.app.ProgressDialog pd = new android.app.ProgressDialog(this);
        pd.setTitle("Neue Version wird geladen");
        pd.setProgressStyle(android.app.ProgressDialog.STYLE_HORIZONTAL);
        pd.setMax(100);
        pd.setCancelable(false);
        pd.show();
        new Thread(() -> {
            try {
                File f = Updater.download(getApplicationContext(), pct -> runOnUiThread(() -> pd.setProgress(Math.max(pct, 0))));
                runOnUiThread(() -> {
                    try {
                        pd.dismiss();
                    } catch (Exception ignored) {
                    }
                    installApk(f);
                });
            } catch (Exception e) {
                runOnUiThread(() -> {
                    try {
                        pd.dismiss();
                    } catch (Exception ignored) {
                    }
                    info("Herunterladen fehlgeschlagen", e.getMessage() + "\n\nSie können die App auch hier laden:\n" + Updater.RELEASE_PAGE);
                });
            }
        }, "Update-Download").start();
    }

    private void installApk(File f) {
        Intent i;
        if (Build.VERSION.SDK_INT >= 24) {
            i = new Intent(Intent.ACTION_INSTALL_PACKAGE);
            i.setData(ApkProvider.URI);
            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        } else {
            i = new Intent(Intent.ACTION_VIEW);
            i.setDataAndType(android.net.Uri.fromFile(f), "application/vnd.android.package-archive");
        }
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            startActivity(i);
        } catch (Exception e) {
            try {
                startActivity(new Intent(Intent.ACTION_VIEW, android.net.Uri.parse(Updater.RELEASE_PAGE)));
            } catch (Exception e2) {
                info("Installation nicht möglich", "Bitte die App hier laden:\n" + Updater.RELEASE_PAGE);
            }
        }
    }

    // ---------- Bluetooth-Suche ----------

    private View buildBluetooth() {
        LinearLayout v = page("Bluetooth-Suche", true);
        v.addView(Ui.text(this, "Damit lässt sich prüfen, ob die Konsole per Bluetooth erreichbar ist. Konsole einschalten, "
                + "Tablet in ihre Nähe legen und die Suche starten. Danach bitte „Protokoll speichern“ und mir die Datei schicken.",
                15, Ui.MUTED, false), Ui.fillWidth(this, 6));
        LinearLayout r = Ui.hbox(this);
        Button go = Ui.button(this, "Suche starten (20 Sekunden)", Ui.GREEN);
        go.setOnClickListener(x -> startBtScan());
        Button save = Ui.button(this, "Protokoll speichern", Ui.PANEL_LIGHT);
        save.setOnClickListener(x -> withStorage(() -> {
            try {
                File f = Store.exportLog(this, link.logText());
                info("Gespeichert", "Das Protokoll liegt auf dem Tablet unter:\n\n" + Store.lastWhere);
            } catch (Exception e) {
                toast("Fehler: " + e.getMessage());
            }
        }));
        LinearLayout.LayoutParams a = Ui.weight(2);
        a.rightMargin = Ui.dp(this, 8);
        r.addView(go, a);
        r.addView(save, Ui.weight(1));
        v.addView(r, Ui.fillWidth(this, 10));
        btState = Ui.text(this, "", 16, Ui.TEXT, true);
        v.addView(btState, Ui.fillWidth(this, 10));
        btList = Ui.vbox(this);
        v.addView(btList, Ui.fillWidth(this, 4));
        if (BtScan.adapter() == null) {
            go.setEnabled(false);
            btState.setText("Dieses Gerät hat kein Bluetooth.");
        } else {
            fillBtList();
        }
        return scroll(v);
    }

    private void startBtScan() {
        android.bluetooth.BluetoothAdapter a = BtScan.adapter();
        if (a == null) return;
        if (btScan != null && btScan.running) return;
        if (!a.isEnabled()) {
            try {
                startActivityForResult(new Intent(android.bluetooth.BluetoothAdapter.ACTION_REQUEST_ENABLE), REQ_BT_ON);
            } catch (Exception e) {
                toast("Bitte Bluetooth in den Einstellungen einschalten.");
            }
            return;
        }
        if (Build.VERSION.SDK_INT >= 23 && checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION)
                != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.ACCESS_COARSE_LOCATION}, REQ_LOCATION);
            return;
        }
        boolean locOff = false;
        if (Build.VERSION.SDK_INT >= 23) {
            try {
                locOff = android.provider.Settings.Secure.getInt(getContentResolver(), android.provider.Settings.Secure.LOCATION_MODE)
                        == android.provider.Settings.Secure.LOCATION_MODE_OFF;
            } catch (Exception ignored) {
            }
        }
        if (btScan == null) {
            btScan = new BtScan(this, new BtScan.Listener() {
                @Override
                public void onUpdate() {
                    if (screen == Screen.BLUETOOTH) fillBtList();
                }

                @Override
                public void onFinished() {
                    if (screen == Screen.BLUETOOTH) fillBtList();
                }
            });
        }
        btScan.start(20);
        if (locOff) info("Standort ist aus", "Android findet Bluetooth-LE-Geräte oft nur, wenn der Standort eingeschaltet ist "
                + "(Schnelleinstellungen oben oder Einstellungen → Standort). Die Suche läuft trotzdem.");
        fillBtList();
    }

    private void fillBtList() {
        if (btList == null || btState == null) return;
        btList.removeAllViews();
        if (btScan == null) {
            btState.setText("Noch nicht gesucht.");
            return;
        }
        List<BtScan.Found> list;
        synchronized (btScan.found) {
            list = new ArrayList<>(btScan.found.values());
        }
        java.util.Collections.sort(list, (x, y) -> {
            if (x.likelyConsole() != y.likelyConsole()) return x.likelyConsole() ? -1 : 1;
            return Integer.compare(y.rssi, x.rssi);
        });
        int consoles = 0;
        for (BtScan.Found f : list) if (f.likelyConsole()) consoles++;
        btState.setText((btScan.running ? "Suche läuft … " : "Suche beendet. ") + list.size() + " Geräte gefunden"
                + (consoles > 0 ? ", davon " + consoles + " mögliche Konsole(n)." : ", keine Konsole erkannt."));
        for (BtScan.Found f : list) {
            LinearLayout r = Ui.vbox(this);
            int pad = Ui.dp(this, 10);
            r.setPadding(pad, pad, pad, pad);
            r.setBackground(Ui.round(f.likelyConsole() ? Ui.GREEN : Ui.PANEL, Ui.dp(this, 8)));
            r.addView(Ui.text(this, f.name.isEmpty() ? "(ohne Namen)" : f.name, 17, Ui.TEXT, true));
            StringBuilder sb = new StringBuilder(f.address);
            if (f.le) sb.append("  ·  Bluetooth LE");
            if (f.classic) sb.append("  ·  klassisch");
            if (f.rssi > Short.MIN_VALUE && f.rssi != 0) sb.append("  ·  Signal ").append(f.rssi).append(" dBm");
            if (!f.services.isEmpty()) sb.append("\nDienste: ").append(TextUtils.join(", ", f.services));
            if (!f.hint.isEmpty()) sb.append("\n→ ").append(f.hint);
            r.addView(Ui.text(this, sb.toString(), 14, Ui.TEXT, false));
            btList.addView(r, Ui.fillWidth(this, 6));
        }
    }

    // ---------- Alte Daten übernehmen ----------

    private void askImport() {
        new AlertDialog.Builder(this)
                .setTitle("Alte Trainings übernehmen")
                .setMessage("So kommen die Trainings aus der LFconnect-App (z. B. vom Motorola-Handy) herüber:\n\n"
                        + "1. Am PC eine Sicherung der LFconnect-App machen (Anleitung unter „Hilfe“). "
                        + "Dabei kein Passwort eingeben.\n"
                        + "2. Die Datei lfconnect.ab auf dieses Tablet kopieren, z. B. in den Ordner Download.\n"
                        + "3. Hier auf „Datei auswählen“ tippen und die Datei antippen.\n\n"
                        + "Übernommen werden Datum, Gerät, Dauer, Strecke, Kalorien und Puls. "
                        + "Trainings, die schon da sind, werden nicht doppelt angelegt.")
                .setPositiveButton("Datei auswählen", (d, i) -> pickImportFile())
                .setNegativeButton("Abbrechen", null)
                .show();
    }

    private void pickImportFile() {
        Intent i = new Intent(Build.VERSION.SDK_INT >= 19 ? Intent.ACTION_OPEN_DOCUMENT : Intent.ACTION_GET_CONTENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("*/*");
        try {
            startActivityForResult(i, REQ_IMPORT);
        } catch (Exception e) {
            try {
                Intent g = new Intent(Intent.ACTION_GET_CONTENT);
                g.addCategory(Intent.CATEGORY_OPENABLE);
                g.setType("*/*");
                startActivityForResult(g, REQ_IMPORT);
            } catch (Exception e2) {
                info("Keine Dateiauswahl", "Auf diesem Tablet gibt es keine Dateiauswahl. Bitte die Datei "
                        + "lfconnect.ab in den Ordner Download legen und mir Bescheid geben.");
            }
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_FOLDER) {
            if (resultCode == RESULT_OK && data != null && data.getData() != null) {
                Folder.set(this, data);
                try {
                    File f = Store.exportCsv(this, AutoExport.miles(this));
                    info("Ordner eingestellt", "Ab jetzt speichert die App die Tabellen auch hier:\n\n" + Folder.label(this)
                            + "\n\nDie Gesamttabelle liegt schon dort.");
                } catch (Exception e) {
                    info("Ordner eingestellt", "Der Ordner ist gewählt, aber die Probe-Datei ließ sich nicht schreiben: "
                            + e.getMessage());
                }
            }
            show(screen);
            return;
        }
        if (requestCode == REQ_BT_ON) {
            if (resultCode == RESULT_OK) startBtScan();
            else toast("Ohne Bluetooth kann nicht gesucht werden.");
            return;
        }
        if (requestCode != REQ_IMPORT || resultCode != RESULT_OK || data == null || data.getData() == null) return;
        try {
            startImport(getContentResolver().openInputStream(data.getData()));
        } catch (Exception e) {
            info("Fehler", "Die Datei ließ sich nicht öffnen: " + e.getMessage());
        }
    }

    private void startImport(java.io.InputStream in) {
        android.app.ProgressDialog pd = android.app.ProgressDialog.show(this, "Bitte warten", "Trainings werden übernommen …", true);
        new Thread(() -> {
            Importer.Result r = Importer.run(getApplicationContext(), in);
            runOnUiThread(() -> {
                try {
                    pd.dismiss();
                } catch (Exception ignored) {
                }
                if (isFinishing()) return;
                if (r.error != null) {
                    info("Übernahme nicht möglich", r.error);
                    return;
                }
                SimpleDateFormat df = new SimpleDateFormat("dd.MM.yyyy", Locale.GERMANY);
                String span = r.found > 0 ? "\n\nZeitraum: " + df.format(new Date(r.first)) + " bis " + df.format(new Date(r.last)) : "";
                info("Fertig", r.found == 0 ? "In der Datei stehen keine Trainings."
                        : r.imported + " Trainings übernommen"
                        + (r.skipped > 0 ? ", " + r.skipped + " waren schon vorhanden." : ".") + span);
                if (r.imported > 0) AutoExport.run(this);
                show(Screen.LIST);
            });
        }, "Import").start();
    }

    // ---------- Von Hand eintragen ----------

    private View buildManual() {
        LinearLayout v = page("Training eintragen", true);
        SimpleDateFormat f = new SimpleDateFormat("dd.MM.yyyy HH:mm", Locale.GERMANY);
        EditText date = field(v, "Datum und Uhrzeit", f.format(new Date()), false);
        final String[] devices = {"Laufband", "Fahrrad", "Crosstrainer", "Sonstiges"};
        final int[] dev = {0};
        Button devBtn = Ui.button(this, "Gerät: " + devices[0], Ui.PANEL_LIGHT);
        devBtn.setOnClickListener(x -> {
            dev[0] = (dev[0] + 1) % devices.length;
            devBtn.setText("Gerät: " + devices[dev[0]]);
        });
        v.addView(devBtn, Ui.fillWidth(this, 10));
        EditText min = field(v, "Dauer in Minuten", "", true);
        EditText dist = field(v, "Strecke in " + km(), "", true);
        EditText cal = field(v, "Kalorien", "", true);
        EditText hr = field(v, "Puls Durchschnitt", "", true);
        EditText note = field(v, "Notiz (freiwillig)", "", false);
        Button save = Ui.button(this, "Speichern", Ui.GREEN);
        save.setOnClickListener(x -> {
            Workout w = new Workout();
            try {
                w.start = f.parse(date.getText().toString().trim()).getTime();
            } catch (Exception e) {
                toast("Bitte Datum so eingeben: 13.12.2026 15:30");
                return;
            }
            w.id = w.start;
            w.source = "von Hand";
            w.profile = Profiles.activeId(this);
            w.device = devices[dev[0]];
            w.durationSec = (int) Math.round(Workout.num(min.getText().toString()) * 60);
            w.distance = Workout.num(dist.getText().toString()) / f(); // intern immer km
            w.calories = (int) Math.round(Workout.num(cal.getText().toString()));
            w.avgHr = (int) Math.round(Workout.num(hr.getText().toString()));
            w.maxHr = w.avgHr;
            w.note = note.getText().toString().trim();
            if (w.durationSec <= 0) {
                toast("Bitte die Dauer eintragen.");
                return;
            }
            Store.save(this, w);
            AutoExport.run(this);
            toast("Gespeichert");
            show(Screen.LIST);
        });
        v.addView(save, Ui.fillWidth(this, 16));
        return scroll(v);
    }

    private EditText field(LinearLayout v, String label, String value, boolean number) {
        v.addView(Ui.text(this, label, 16, Ui.MUTED, false), Ui.fillWidth(this, 10));
        EditText e = Ui.edit(this, value, "", number);
        v.addView(e, Ui.fillWidth(this, 4));
        return e;
    }

    // ---------- Protokoll ----------

    private View buildLog() {
        LinearLayout v = page("Verbindungsprotokoll", true);
        v.addView(Ui.text(this, "Hier steht, was Tablet und Konsole austauschen. Falls etwas nicht klappt, "
                + "speichern Sie das Protokoll und schicken Sie mir die Datei.", 15, Ui.MUTED, false), Ui.fillWidth(this, 8));
        LinearLayout r = Ui.hbox(this);
        Button save = Ui.button(this, "Protokoll speichern", Ui.BLUE);
        save.setOnClickListener(x -> withStorage(() -> {
            try {
                File f = Store.exportLog(this, link.logText());
                info("Gespeichert", "Das Protokoll liegt auf dem Tablet unter:\n\n" + Store.lastWhere);
            } catch (Exception e) {
                toast("Fehler: " + e.getMessage());
            }
        }));
        Button demo = Ui.button(this, "Probelauf", Ui.PANEL_LIGHT);
        demo.setOnClickListener(x -> {
            if (link.connected) {
                toast("Es besteht schon eine Verbindung.");
            } else {
                link.startDemo(this, 120, 250);
                show(Screen.HOME);
            }
        });
        Button clear = Ui.button(this, "Leeren", Ui.PANEL_LIGHT);
        clear.setOnClickListener(x -> {
            link.clearLog();
            onLinkChanged();
        });
        LinearLayout.LayoutParams a = Ui.weight(2);
        a.rightMargin = Ui.dp(this, 8);
        LinearLayout.LayoutParams b = Ui.weight(1);
        b.rightMargin = Ui.dp(this, 8);
        r.addView(save, a);
        r.addView(demo, b);
        r.addView(clear, Ui.weight(1));
        v.addView(r, Ui.fillWidth(this, 8));
        logView = Ui.text(this, "", 12, Ui.TEXT, false);
        logView.setTypeface(Typeface.MONOSPACE);
        logView.setTextIsSelectable(true);
        v.addView(logView, Ui.fillWidth(this, 10));
        return scroll(v);
    }

    // ---------- Hilfe ----------

    private View buildHelp() {
        LinearLayout v = page("Hilfe", true);
        String t = "So funktioniert es\n\n"
                + "1. Tablet mit dem USB-Kabel an die USB-Buchse der Konsole stecken.\n"
                + "2. Das Tablet fragt, ob „Trainingsbuch“ geöffnet werden soll. Haken bei „Standardmäßig verwenden“ setzen und OK tippen.\n"
                + "3. Oben erscheint ein grüner Balken „Konsole verbunden“. Jetzt ganz normal an der Konsole das Training starten.\n"
                + "4. Sobald die Zeit an der Konsole läuft, zeichnet die App auf („● Aufnahme läuft“).\n"
                + "5. Am Ende des Trainings speichert die App automatisch. Sie finden es unter „Meine Trainings“.\n\n"
                + "Wichtig\n\n"
                + "• Ist auf dem Tablet noch „LFconnect“ installiert, öffnet sich womöglich diese App. Dann LFconnect "
                + "deinstallieren oder unter Einstellungen → Apps → LFconnect → „Standardmäßig öffnen“ → „Standardeinstellungen löschen“.\n"
                + "• Trainings werden nur auf diesem Tablet gespeichert. Mit „Als Tabelle speichern“ landet eine Excel-Tabelle im Ordner Download.\n"
                + "• Zeigt die Konsole Meilen, oben auf der Startseite „Einheit“ umstellen.\n"
                + "• Klappt etwas nicht: „Verbindungsprotokoll“ → „Protokoll speichern“ und die Datei schicken.\n"
                + "• „Probelauf“ im Protokoll zeigt mit einer nachgebauten Konsole, wie ein Training aussieht.\n\n"
                + "Teilnehmer\n\n"
                + "• Oben auf der Startseite „Teilnehmer“ antippen und auswählen, wer trainiert. Das Training wird bei "
                + "diesem Teilnehmer gespeichert. Liste und Übersicht zeigen immer die Trainings des gewählten Teilnehmers.\n"
                + "• Unter „Teilnehmer“ lassen sich bis zu 10 weitere Personen anlegen (Name, Alter, Gewicht, Geschlecht).\n\n"
                + "Eigene Programme\n\n"
                + "• Unter „Meine Programme“ legt jeder Teilnehmer eigene Programme an: feste Zeit, Strecke, Kalorien, "
                + "Puls halten oder Intervalle mit eigener Stufe bzw. eigenem Puls je Abschnitt.\n"
                + "• Ist das Tablet verbunden, fragt die Konsole die Programme ab. Sie erscheinen dort mit dem Namen des "
                + "Teilnehmers davor. Wählt man eines aus, wird das Training automatisch bei diesem Teilnehmer gespeichert.\n"
                + "• Fehlt ein neues Programm an der Konsole, das Kabel kurz ab- und wieder anstecken.\n\n"
                + "Diagramme\n\n"
                + "• In einem Training auf „Diagramm groß anzeigen“ tippen. Unten lassen sich Puls, Tempo, U/min, Watt, "
                + "Steigung und Stufe ein- und ausschalten. Mit dem Finger über das Diagramm fahren zeigt die Werte.\n"
                + "• „Übersicht“ auf der Startseite zeigt Säulen je Tag, Woche, Monat oder Jahr. Eine Säule antippen "
                + "zeigt die Trainings dieses Zeitraums.\n\n"
                + "Alte Trainings aus LFconnect übernehmen (z. B. vom Motorola-Handy)\n\n"
                + "1. Am Handy USB-Debugging einschalten und das Handy per USB an den PC stecken.\n"
                + "2. Am PC im Terminal eingeben:\n"
                + "   adb backup -f lfconnect.ab com.lf.lfconnect.basic\n"
                + "3. Am Handy erscheint „Vollständige Sicherung“. Kein Passwort eingeben, auf „Meine Daten sichern“ tippen.\n"
                + "4. Die Datei lfconnect.ab auf dieses Tablet kopieren, z. B. mit\n"
                + "   adb push lfconnect.ab /sdcard/Download/\n"
                + "5. Hier unter „Meine Trainings“ ganz unten „Alte Trainings aus LFconnect übernehmen“ antippen "
                + "und die Datei auswählen.\n"
                + "Die LFconnect-App auf dem Handy bleibt dabei unverändert.";
        v.addView(Ui.text(this, t, 17, Ui.TEXT, false), Ui.fillWidth(this, 10));
        Button upd = Ui.button(this, "Nach neuer Version suchen", Ui.GREEN);
        upd.setOnClickListener(x -> checkUpdateNow());
        v.addView(upd, Ui.fillWidth(this, 14));
        Button bt = Ui.button(this, "Bluetooth-Suche (kann die Konsole Bluetooth?)", Ui.BLUE);
        bt.setOnClickListener(x -> show(Screen.BLUETOOTH));
        v.addView(bt, Ui.fillWidth(this, 8));
        v.addView(Ui.text(this, "Version " + BuildConfig.VERSION_NAME + " · Diese App ist eine eigene Entwicklung "
                + "und stammt nicht vom Hersteller der Konsole.", 14, Ui.MUTED, false), Ui.fillWidth(this, 16));
        return scroll(v);
    }

    // ---------- Hilfsfunktionen ----------

    private static String shortPath(File f) {
        String p = f.getAbsolutePath();
        int i = p.indexOf("/0/");
        return i >= 0 ? "Interner Speicher/" + p.substring(i + 3) : p;
    }

    private void toast(String s) {
        Toast.makeText(this, s, Toast.LENGTH_LONG).show();
    }

    private void info(String title, String msg) {
        new AlertDialog.Builder(this).setTitle(title).setMessage(msg).setPositiveButton("OK", null).show();
    }

    private void withStorage(Runnable r) {
        if (AutoExport.allowed(this) || Folder.get(this) != null) {
            r.run();
        } else if (Build.VERSION.SDK_INT >= 23) {
            afterPermission = r;
            requestPermissions(new String[]{Manifest.permission.WRITE_EXTERNAL_STORAGE}, REQ_STORAGE);
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        if (requestCode == REQ_LOCATION) {
            if (Build.VERSION.SDK_INT >= 23 && checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION)
                    == android.content.pm.PackageManager.PERMISSION_GRANTED) startBtScan();
            else toast("Android erlaubt die Bluetooth-Suche nur mit der Standort-Erlaubnis.");
            return;
        }
        if (requestCode == REQ_STORAGE) {
            if (AutoExport.allowed(this) && afterPermission != null) afterPermission.run();
            else toast("Ohne Erlaubnis kann nichts im Download-Ordner gespeichert werden.");
            afterPermission = null;
        }
    }

    /** Beispiel-Teilnehmer und -Programme für den Test. */
    private void seedProfiles() {
        List<Profiles.Profile> list = Profiles.all(this);
        if (list.size() == 1) {
            String[] names = {"Mama", "Lena"};
            int[] ages = {48, 14};
            double[] kg = {64, 50};
            for (int i = 0; i < names.length; i++) {
                Profiles.Profile p = new Profiles.Profile();
                p.id = Profiles.nextId(list);
                p.name = names[i];
                p.age = ages[i];
                p.weightKg = kg[i];
                p.male = false;
                list.add(p);
            }
            Profiles.saveAll(this, list);
        }
        if (Profiles.programs(this).isEmpty()) {
            Profiles.Program a = new Profiles.Program();
            a.id = 1;
            a.name = "Berg 30";
            a.type = Profiles.Program.TIME;
            a.minutes = 30;
            a.terrain = Profiles.Program.HILL;
            a.level = 6;
            Profiles.saveProgram(this, a);
            Profiles.Program b = new Profiles.Program();
            b.id = 2;
            b.name = "Intervalle";
            b.type = Profiles.Program.LEVEL_INTERVALS;
            int[][] segs = {{300, 3}, {180, 8}, {120, 12}, {180, 8}, {120, 12}, {300, 4}};
            for (int[] x : segs) b.segments.add(x);
            Profiles.saveProgram(this, b);
            Profiles.Program c = new Profiles.Program();
            c.id = 3;
            c.profile = list.get(list.size() - 1).id;
            c.name = "Puls 130";
            c.type = Profiles.Program.HEART;
            c.minutes = 25;
            c.targetHr = 130;
            Profiles.saveProgram(this, c);
        }
    }

    /** Beispieldaten für Bildschirmfotos im Test. */
    private void seedExamples() {
        long now = System.currentTimeMillis();
        for (int k = 1; k <= 4; k++) {
            Workout w = new Workout();
            w.start = now - k * 2L * 24 * 3600 * 1000 - 3600 * 1000L * k;
            w.id = w.start;
            w.device = k % 2 == 0 ? "Fahrrad" : "Laufband";
            int dur = 1200 + 300 * k;
            double dist = 0;
            for (int t = 1; t <= dur; t++) {
                double ph = (double) t / dur;
                double spd = 6 + 3 * Math.sin(Math.PI * ph) + (k % 2);
                int hr = (int) (100 + 50 * Math.sin(Math.PI * ph * 0.9) + 4 * Math.sin(t / 30.0));
                dist += spd / 3600;
                w.addSample(t, hr, spd, ph > 0.5 ? 3 : 1, 3 + (int) (ph * 5), 100 + (int) (spd * 8),
                        (int) (60 + spd * 4), dist, t / 9);
            }
            w.durationSec = dur;
            w.distance = Math.round(dist * 100) / 100.0;
            w.calories = dur / 9;
            Store.save(this, w);
        }
        Workout m = new Workout();
        m.start = now - 9L * 24 * 3600 * 1000;
        m.id = m.start;
        m.source = "von Hand";
        m.device = "Crosstrainer";
        m.durationSec = 1800;
        m.distance = 3.2;
        m.calories = 260;
        m.avgHr = 118;
        m.note = "im Fitnessstudio";
        Store.save(this, m);
    }
}
