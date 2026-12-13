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
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import de.bb6.trainingsbuch.proto.StreamData;
import de.bb6.trainingsbuch.ui.Chart;
import de.bb6.trainingsbuch.ui.Ui;

public class MainActivity extends Activity implements Link.Observer {
    private static final String ACTION_PERMISSION = "de.bb6.trainingsbuch.USB_ERLAUBNIS";
    private static final int REQ_STORAGE = 7;

    private enum Screen {HOME, LIST, DETAIL, MANUAL, LOG, HELP}

    private Screen screen = Screen.HOME;
    private long detailId;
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
        handleIntent(getIntent());
        show(Screen.HOME);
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
            } else if (demo.equals("stop")) {
                link.disconnect("Test beendet");
            }
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        link.addObserver(this);
        checkAccessory();
        onLinkChanged();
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
            default:
                v = buildHome();
        }
        root.addView(v);
        onLinkChanged();
    }

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        if (keyCode == KeyEvent.KEYCODE_BACK && screen != Screen.HOME) {
            show(screen == Screen.DETAIL ? Screen.LIST : Screen.HOME);
            return true;
        }
        return super.onKeyDown(keyCode, event);
    }

    private LinearLayout page(String title, boolean back) {
        LinearLayout v = Ui.vbox(this);
        int p = Ui.dp(this, 14);
        v.setPadding(p, p, p, p);
        LinearLayout head = Ui.hbox(this);
        if (back) {
            Button b = Ui.button(this, "‹ Zurück", Ui.PANEL_LIGHT);
            b.setOnClickListener(x -> show(screen == Screen.DETAIL ? Screen.LIST : Screen.HOME));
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

        int count = Store.all(this).size();
        Button list = Ui.button(this, "Meine Trainings (" + count + ")", Ui.ACCENT);
        list.setOnClickListener(x -> show(Screen.LIST));
        v.addView(list, Ui.fillWidth(this, 14));

        LinearLayout r2 = Ui.hbox(this);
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
        LinearLayout v = page("Meine Trainings", true);
        List<Workout> all = Store.all(this);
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
                    "Letzte 30 Tage: %d Trainings · %s Std. · %.1f %s · %d kcal",
                    n, duration(secs).replaceAll(":\\d\\d$", ""), dist * f(), km(), cal), 16, Ui.TEXT, false);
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
                info("Gespeichert", "Die Tabelle liegt jetzt auf dem Tablet unter:\n\n" + shortPath(f)
                        + "\n\nAm PC: Tablet per USB anschließen, „Dateien übertragen“ wählen, diesen Ordner öffnen.");
            } catch (Exception e) {
                toast("Fehler: " + e.getMessage());
            }
        }));
        v.addView(csv, Ui.fillWidth(this, 16));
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
        if (!TextUtils.isEmpty(w.note)) addPair(g, "Notiz", w.note);
        v.addView(g, Ui.fillWidth(this, 8));

        if (w.samples.size() > 1) {
            v.addView(Ui.text(this, "Verlauf:  rot = Puls,  blau = Tempo,  grün = U/min", 15, Ui.MUTED, false), Ui.fillWidth(this, 12));
            Chart ch = new Chart(this, w.samples, kmh(), f());
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, Ui.dp(this, 200));
            lp.topMargin = Ui.dp(this, 4);
            ch.setBackground(Ui.round(Ui.PANEL, Ui.dp(this, 10)));
            v.addView(ch, lp);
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
                    info("Gespeichert", "Der Verlauf liegt jetzt auf dem Tablet unter:\n\n" + shortPath(file)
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
                info("Gespeichert", "Das Protokoll liegt auf dem Tablet unter:\n\n" + shortPath(f));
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
                + "• „Probelauf“ im Protokoll zeigt mit einer nachgebauten Konsole, wie ein Training aussieht.";
        v.addView(Ui.text(this, t, 17, Ui.TEXT, false), Ui.fillWidth(this, 10));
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
        if (AutoExport.allowed(this)) {
            r.run();
        } else if (Build.VERSION.SDK_INT >= 23) {
            afterPermission = r;
            requestPermissions(new String[]{Manifest.permission.WRITE_EXTERNAL_STORAGE}, REQ_STORAGE);
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        if (requestCode == REQ_STORAGE) {
            if (AutoExport.allowed(this) && afterPermission != null) afterPermission.run();
            else toast("Ohne Erlaubnis kann nichts im Download-Ordner gespeichert werden.");
            afterPermission = null;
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
