package de.bb6.spielesammlung;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.ProgressDialog;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.text.InputType;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.text.DateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;

/** Startseite der Spielesammlung: Spiele nach Kategorien, Details mit Versionen, Updates von GitHub. */
public class MainActivity extends Activity {
    private static final int BG = Color.rgb(15, 27, 51), TILE = Color.rgb(28, 43, 74), TILE2 = Color.rgb(38, 56, 94);
    private static final int TEXT2 = Color.rgb(184, 196, 220), GOLD = Color.rgb(242, 177, 52);
    private static final int GREEN = Color.rgb(46, 158, 91), ORANGE = Color.rgb(230, 126, 34), BLUE = Color.rgb(58, 123, 213);
    private static final long AUTO_CHECK_MS = 6L * 60 * 60 * 1000;

    private SharedPreferences prefs;
    private FrameLayout content;
    private TextView statusLine;
    private Button sortButton, checkButton;
    private Updater.Result result;
    private boolean checking;
    private GameInfo shownGame; // null = Liste
    private boolean showingAbout;
    private float dp;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        dp = getResources().getDisplayMetrics().density;
        prefs = getSharedPreferences("spielesammlung", MODE_PRIVATE);
        result = Updater.Result.fromJson(prefs.getString("lastCheck", null));
        buildFrame();
        showList();
        if (getIntent().getStringExtra("demo") == null
                && (result == null || System.currentTimeMillis() - result.time > AUTO_CHECK_MS)) {
            check(false);
        }
        String demo = getIntent().getStringExtra("demo");
        // Nur für den automatischen Test: "detail:<spiel>" oder "launch:<spiel>[:<demo des Spiels>]"
        if (demo != null && demo.startsWith("detail:")) {
            for (GameInfo g : GameCatalog.GAMES) if (g.id.equals(demo.substring(7))) showDetail(g);
        } else if (demo != null && demo.startsWith("launch:")) {
            String[] parts = demo.split(":", 3);
            for (GameInfo g : GameCatalog.GAMES) {
                if (g.id.equals(parts[1])) {
                    Intent i = new Intent();
                    i.setClassName(this, g.activity);
                    if (parts.length > 2) i.putExtra("demo", parts[2]);
                    startActivity(i);
                }
            }
        }
    }

    // ---------------------------------------------------------------- Rahmen

    private void buildFrame() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(BG);

        boolean narrow = getResources().getConfiguration().screenWidthDp < 700;
        LinearLayout bar = new LinearLayout(this);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(px(16), px(10), px(16), px(6));
        TextView title = text("🎲 Spielesammlung", narrow ? 24 : 28, Color.WHITE, true);
        title.setOnClickListener(v -> showAbout());
        bar.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
        LinearLayout buttons = new LinearLayout(this);
        buttons.setGravity(Gravity.CENTER_VERTICAL);
        sortButton = button("", v -> {
            prefs.edit().putBoolean("sortByName", !prefs.getBoolean("sortByName", false)).apply();
            showList();
        });
        buttons.addView(sortButton);
        checkButton = button("🔄 Nach Updates suchen", v -> check(true));
        buttons.addView(checkButton);
        Button about = button("ℹ Über", v -> showAbout());
        buttons.addView(about);
        root.addView(bar);
        if (narrow) {
            HorizontalScrollView hs = new HorizontalScrollView(this);
            hs.setPadding(px(12), 0, px(12), 0);
            hs.addView(buttons);
            root.addView(hs);
        } else {
            bar.addView(buttons);
        }

        statusLine = text("", 15, TEXT2, false);
        statusLine.setPadding(px(18), 0, px(18), px(6));
        statusLine.setOnClickListener(v -> {
            if (collectionUpdate()) askInstall();
        });
        root.addView(statusLine);

        content = new FrameLayout(this);
        root.addView(content, new LinearLayout.LayoutParams(-1, 0, 1));
        setContentView(root);
    }

    private void refreshBar() {
        boolean byName = prefs.getBoolean("sortByName", false);
        sortButton.setText(byName ? "📂 Nach Kategorien" : "🔤 Nach Namen (A–Z)");
        sortButton.setVisibility(shownGame == null && !showingAbout ? View.VISIBLE : View.GONE);
        checkButton.setText(checking ? "⏳ Prüfe …" : "🔄 Nach Updates suchen");
        checkButton.setEnabled(!checking);
        String s;
        int color = TEXT2;
        if (checking) {
            s = "Frage bei GitHub nach den neuesten Versionen …";
        } else if (result == null) {
            s = "Noch nicht nach Updates gesucht.";
        } else if (!result.ok) {
            s = "❔ " + result.error;
        } else if (collectionUpdate()) {
            s = "⬆ Eine neue Spielesammlung (Version " + result.collectionName + ") ist da – hier tippen zum Installieren.";
            color = GOLD;
        } else {
            s = "✓ Alles aktuell. Zuletzt geprüft: " + when(result.time);
        }
        statusLine.setText(s);
        statusLine.setTextColor(color);
        statusLine.setTypeface(null, color == GOLD ? Typeface.BOLD : Typeface.NORMAL);
    }

    @Override
    public void onConfigurationChanged(android.content.res.Configuration c) {
        super.onConfigurationChanged(c);
        redraw(); // Spaltenzahl an neue Bildschirmbreite anpassen
    }

    @Override
    public void onBackPressed() {
        if (shownGame != null || showingAbout) showList();
        else super.onBackPressed();
    }

    // ---------------------------------------------------------------- Liste

    private void showList() {
        shownGame = null;
        showingAbout = false;
        refreshBar();
        LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setPadding(px(12), 0, px(12), px(16));
        int w = getResources().getConfiguration().screenWidthDp;
        int cols = w >= 840 ? 3 : w >= 560 ? 2 : 1;

        Map<String, List<GameInfo>> groups = new LinkedHashMap<>();
        if (prefs.getBoolean("sortByName", false)) {
            List<GameInfo> all = new ArrayList<>(Arrays.asList(GameCatalog.GAMES));
            Collections.sort(all, (a, b) -> a.name.compareToIgnoreCase(b.name));
            groups.put("Alle Spiele von A bis Z", all);
        } else {
            for (String c : categories()) groups.put(c, new ArrayList<>());
            for (GameInfo g : GameCatalog.GAMES) groups.get(category(g)).add(g);
            for (List<GameInfo> l : groups.values()) Collections.sort(l, (a, b) -> a.name.compareToIgnoreCase(b.name));
        }
        for (Map.Entry<String, List<GameInfo>> e : groups.entrySet()) {
            if (e.getValue().isEmpty()) continue;
            // Kategorie-Überschrift: antippen klappt sie zu bzw. auf
            final String key = "zu_" + e.getKey();
            boolean closed = prefs.getBoolean(key, false);
            TextView h = text((closed ? "▶  " : "▼  ") + e.getKey() + "  (" + e.getValue().size() + ")", 21, GOLD, true);
            h.setPadding(px(10), px(12), px(10), px(12));
            h.setBackground(round(Color.rgb(22, 35, 62), 10));
            LinearLayout.LayoutParams hp = new LinearLayout.LayoutParams(-1, -2);
            hp.setMargins(px(5), px(10), px(5), px(4));
            h.setOnClickListener(v -> {
                prefs.edit().putBoolean(key, !prefs.getBoolean(key, false)).apply();
                showList();
            });
            list.addView(h, hp);
            if (closed) continue;
            LinearLayout row = null;
            for (int i = 0; i < e.getValue().size(); i++) {
                if (i % cols == 0) {
                    row = new LinearLayout(this);
                    row.setOrientation(LinearLayout.HORIZONTAL);
                    list.addView(row, new LinearLayout.LayoutParams(-1, -2));
                }
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1);
                lp.setMargins(px(5), px(5), px(5), px(5));
                row.addView(tile(e.getValue().get(i)), lp);
            }
            for (int i = e.getValue().size() % cols; i > 0 && i < cols; i++) {
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1);
                lp.setMargins(px(5), px(5), px(5), px(5));
                row.addView(new View(this), lp);
            }
        }
        show(list);
    }

    private View tile(GameInfo g) {
        LinearLayout t = new LinearLayout(this);
        t.setOrientation(LinearLayout.VERTICAL);
        t.setPadding(px(14), px(12), px(14), px(10));
        t.setBackground(round(TILE, 14));
        boolean runs = Build.VERSION.SDK_INT >= g.minSdk;

        LinearLayout top = new LinearLayout(this);
        top.setGravity(Gravity.CENTER_VERTICAL);
        TextView icon = text(g.emoji, 40, Color.WHITE, false);
        top.addView(icon);
        LinearLayout names = new LinearLayout(this);
        names.setOrientation(LinearLayout.VERTICAL);
        names.setPadding(px(12), 0, 0, 0);
        names.addView(text(g.name, 22, Color.WHITE, true));
        names.addView(text("Version " + g.versionName, 14, TEXT2, false));
        top.addView(names, new LinearLayout.LayoutParams(0, -2, 1));
        t.addView(top);

        TextView d = text(g.description, 15, TEXT2, false);
        d.setPadding(0, px(6), 0, px(6));
        d.setMinLines(2);
        t.addView(d, new LinearLayout.LayoutParams(-1, -2));

        Status s = status(g);
        TextView st = text(runs ? s.text : "⚠ Gemacht für Android " + android(g.minSdk) + " – Versuch möglich", 14, runs ? s.color : ORANGE, true);
        st.setPadding(0, 0, 0, px(6));
        t.addView(st);

        LinearLayout buttons = new LinearLayout(this);
        Button play = button("▶ Starten", v -> launch(g));
        play.setAlpha(runs ? 1f : 0.6f);
        buttons.addView(play, new LinearLayout.LayoutParams(0, -2, 1));
        buttons.addView(button("ⓘ Details", v -> showDetail(g)), new LinearLayout.LayoutParams(0, -2, 1));
        t.addView(buttons);
        t.setOnClickListener(v -> launch(g));
        t.setOnLongClickListener(v -> {
            showDetail(g);
            return true;
        });
        return t;
    }

    // ---------------------------------------------------------------- Details

    private void showDetail(GameInfo g) {
        shownGame = g;
        showingAbout = false;
        refreshBar();
        LinearLayout p = page();

        LinearLayout head = new LinearLayout(this);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.addView(text(g.emoji, 56, Color.WHITE, false));
        LinearLayout n = new LinearLayout(this);
        n.setOrientation(LinearLayout.VERTICAL);
        n.setPadding(px(16), 0, 0, 0);
        n.addView(text(g.name, 30, Color.WHITE, true));
        n.addView(text(g.description, 17, TEXT2, false));
        head.addView(n, new LinearLayout.LayoutParams(0, -2, 1));
        p.addView(head);
        Status s = status(g);
        p.addView(gap());
        LinearLayout b = new LinearLayout(this);
        Button play = button("▶ Starten", v -> launch(g));
        b.addView(play);
        b.addView(button("📂 Kategorie ändern", v -> chooseCategory(g)));
        if (s.kind == Status.UPDATE || collectionUpdate()) {
            b.addView(button("⬆ Update installieren", v -> askInstall()));
        }
        b.addView(button("🌐 Auf GitHub ansehen", v -> openUrl("https://github.com/" + Updater.REPO + "/tree/" + g.branch + "/" + g.id)));
        b.addView(button("← Zurück", v -> showList()));
        HorizontalScrollView bs = new HorizontalScrollView(this);
        bs.addView(b);
        p.addView(bs);

        Updater.Remote r = result != null && result.ok ? result.games.get(g.id) : null;
        p.addView(gap());
        p.addView(row("Kategorie", category(g)));
        p.addView(row("Eingebaute Version", g.versionName + "  (Nr. " + g.versionCode + ")"));
        p.addView(row("Neueste fertige Version auf GitHub",
                r == null || r.releaseCode < 0 ? "–" : r.releaseName + "  (Nr. " + r.releaseCode + ")"));
        p.addView(row("Neuester Stand im Spiele-Code",
                r == null || r.sourceCode < 0 ? "–" : r.sourceName + "  (Nr. " + r.sourceCode + ")"));
        p.addView(row("Stand", s.text));
        ((TextView) ((LinearLayout) p.getChildAt(p.getChildCount() - 1)).getChildAt(1)).setTextColor(s.color);
        if (result != null) p.addView(row("Zuletzt geprüft", when(result.time)));
        p.addView(row("Braucht mindestens", "Android " + android(g.minSdk)
                + (Build.VERSION.SDK_INT >= g.minSdk ? "  ✓ dieses Tablet passt" : "  ⚠ dieses Tablet ist zu alt")));
        p.addView(row("Herkunft", "Ordner „" + g.id + "“, Zweig " + g.branch + ", Stand " + g.commit));

        show(p);
    }

    private void showAbout() {
        shownGame = null;
        showingAbout = true;
        refreshBar();
        LinearLayout p = page();
        p.addView(text("🎲 Spielesammlung", 30, Color.WHITE, true));
        p.addView(text("Alle Spiele und das Trainingsbuch in einer App. Jedes Spiel funktioniert wie die einzelne App: an einem Tablet, "
                + "im WLAN mit mehreren Tablets, gemischt und mit Computer-Mitspielern. Läuft ab Android 4.4 bis zu aktuellen Handys und Tablets.", 17, TEXT2, false));
        p.addView(gap());
        p.addView(row("Version der Sammlung", ownVersionName() + "  (Nr. " + ownVersionCode() + ")"));
        p.addView(row("Neueste Sammlung auf GitHub", result != null && result.ok
                ? result.collectionName + "  (Nr. " + result.collectionCode + ")" : "–"));
        p.addView(row("Enthaltene Spiele", String.valueOf(GameCatalog.GAMES.length)));
        p.addView(row("Dieses Tablet", "Android " + Build.VERSION.RELEASE + " (API " + Build.VERSION.SDK_INT + ")"));
        p.addView(gap());
        p.addView(text("So kommen Updates: Wenn ein Spiel verbessert wurde, baut GitHub automatisch eine neue "
                + "Spielesammlung. Die App fragt etwa alle 6 Stunden nach (oder sofort mit „Nach Updates suchen“) "
                + "und bietet die neue Version zum Installieren an. Spielstände bleiben dabei erhalten.", 16, TEXT2, false));
        p.addView(gap());
        LinearLayout b = new LinearLayout(this);
        if (collectionUpdate()) b.addView(button("⬆ Update installieren", v -> askInstall()));
        b.addView(button("🌐 Downloadseite öffnen", v -> openUrl(Updater.RELEASE_PAGE)));
        b.addView(button("← Zurück", v -> showList()));
        p.addView(b);
        show(p);
    }

    private void chooseCategory(GameInfo g) {
        List<String> cats = categories();
        final List<String> items = new ArrayList<>(cats);
        items.add("➕ Neue Kategorie …");
        if (prefs.contains("cat_" + g.id)) items.add("↺ Zurück auf „" + g.category + "“");
        new AlertDialog.Builder(this)
                .setTitle("Kategorie für " + g.name)
                .setItems(items.toArray(new String[0]), (d, which) -> {
                    if (which < cats.size()) {
                        setCategory(g, cats.get(which));
                    } else if (which == cats.size()) {
                        EditText e = new EditText(this);
                        e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_WORDS);
                        e.setHint("z. B. Für die Kinder");
                        new AlertDialog.Builder(this).setTitle("Neue Kategorie").setView(e)
                                .setPositiveButton("OK", (d2, w2) -> {
                                    String name = e.getText().toString().trim();
                                    if (!name.isEmpty()) setCategory(g, name);
                                })
                                .setNegativeButton("Abbrechen", null).show();
                    } else {
                        prefs.edit().remove("cat_" + g.id).apply();
                        showDetail(g);
                    }
                })
                .setNegativeButton("Abbrechen", null)
                .show();
    }

    private void setCategory(GameInfo g, String c) {
        if (c.equals(g.category)) prefs.edit().remove("cat_" + g.id).apply();
        else prefs.edit().putString("cat_" + g.id, c).apply();
        showDetail(g);
    }

    private String category(GameInfo g) {
        return prefs.getString("cat_" + g.id, g.category);
    }

    /** Erst die mitgelieferten Kategorien (in fester Reihenfolge), dann eigene. */
    private List<String> categories() {
        List<String> out = new ArrayList<>();
        TreeSet<String> own = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
        for (GameInfo g : GameCatalog.GAMES) if (!out.contains(g.category)) out.add(g.category);
        for (GameInfo g : GameCatalog.GAMES) if (!out.contains(category(g))) own.add(category(g));
        out.addAll(own);
        return out;
    }

    // ---------------------------------------------------------------- Starten

    private void launch(GameInfo g) {
        if (Build.VERSION.SDK_INT < g.minSdk) {
            new AlertDialog.Builder(this).setTitle(g.name)
                    .setMessage("Dieses Spiel ist für Android " + android(g.minSdk) + " und neuer gemacht. "
                            + "Auf diesem Tablet läuft Android " + Build.VERSION.RELEASE + ". "
                            + "Es kann trotzdem klappen, vielleicht sieht aber manches anders aus.")
                    .setPositiveButton("Trotzdem versuchen", (d, w) -> start(g))
                    .setNegativeButton("Abbrechen", null).show();
            return;
        }
        start(g);
    }

    private void start(GameInfo g) {
        try {
            Intent i = new Intent();
            i.setClassName(this, g.activity);
            startActivity(i);
        } catch (ActivityNotFoundException e) {
            Toast.makeText(this, g.name + " ist in dieser Sammlung nicht enthalten.", Toast.LENGTH_LONG).show();
        }
    }

    // ---------------------------------------------------------------- Updates

    private static final class Status {
        static final int UNKNOWN = 0, OK = 1, UPDATE = 2, IN_WORK = 3;
        final int kind, color;
        final String text;

        Status(int kind, String text, int color) {
            this.kind = kind;
            this.text = text;
            this.color = color;
        }
    }

    private Status status(GameInfo g) {
        if (result == null) return new Status(Status.UNKNOWN, "Noch nicht auf Updates geprüft", TEXT2);
        if (!result.ok) return new Status(Status.UNKNOWN, "❔ Prüfen gerade nicht möglich", TEXT2);
        Updater.Remote r = result.games.get(g.id);
        if (r == null) return new Status(Status.UNKNOWN, "❔ Auf GitHub nicht gefunden", TEXT2);
        if (r.releaseCode > g.versionCode) {
            return new Status(Status.UPDATE, "⬆ Neue Version " + r.releaseName + " zum Installieren bereit", GOLD);
        }
        if (r.sourceCode > g.versionCode) {
            return new Status(Status.IN_WORK, "🛠 Version " + r.sourceName + " wird gerade gebaut – später nochmal prüfen", BLUE);
        }
        return new Status(Status.OK, "✓ Neueste Version", GREEN);
    }

    private boolean collectionUpdate() {
        return result != null && result.ok && result.collectionCode > ownVersionCode();
    }

    private void check(boolean byHand) {
        if (checking) return;
        checking = true;
        refreshBar();
        new Thread(() -> {
            Updater.Result r = Updater.check();
            runOnUiThread(() -> {
                checking = false;
                if (r.ok || result == null || byHand) {
                    result = r;
                    prefs.edit().putString("lastCheck", r.toJson()).apply();
                }
                redraw();
                if (byHand && r.ok && !collectionUpdate()) {
                    Toast.makeText(this, "Alles aktuell – keine neue Spielesammlung.", Toast.LENGTH_LONG).show();
                } else if (collectionUpdate() && (byHand || !prefs.getString("offered", "").equals(r.collectionName))) {
                    prefs.edit().putString("offered", r.collectionName).apply();
                    askInstall();
                }
            });
        }).start();
    }

    private void redraw() {
        if (shownGame != null) showDetail(shownGame);
        else if (showingAbout) showAbout();
        else showList();
    }

    private void askInstall() {
        if (!collectionUpdate()) return;
        StringBuilder sb = new StringBuilder();
        for (GameInfo g : GameCatalog.GAMES) {
            Updater.Remote r = result.games.get(g.id);
            if (r != null && r.releaseCode > g.versionCode) {
                sb.append("\n• ").append(g.name).append(": ").append(g.versionName).append(" → ").append(r.releaseName);
            }
        }
        for (Map.Entry<String, Updater.Remote> e : result.games.entrySet()) {
            boolean known = false;
            for (GameInfo g : GameCatalog.GAMES) known |= g.id.equals(e.getKey());
            if (!known) sb.append("\n• Neues Spiel dabei!");
        }
        String msg = "Die Spielesammlung " + result.collectionName + " ist da (installiert ist " + ownVersionName() + ")."
                + (sb.length() > 0 ? "\n\nNeu:" + sb : "\n\nDie Sammlung selbst wurde verbessert.")
                + "\n\nJetzt herunterladen und installieren? Spielstände bleiben erhalten.";
        new AlertDialog.Builder(this).setTitle("⬆ Update verfügbar").setMessage(msg)
                .setPositiveButton("Jetzt installieren", (d, w) -> downloadAndInstall())
                .setNegativeButton("Später", null).show();
    }

    @SuppressWarnings("deprecation")
    private void downloadAndInstall() {
        ProgressDialog pd = new ProgressDialog(this);
        pd.setTitle("Lade die neue Spielesammlung …");
        pd.setProgressStyle(ProgressDialog.STYLE_HORIZONTAL);
        pd.setMax(100);
        pd.setCancelable(false);
        pd.show();
        new Thread(() -> {
            try {
                File f = Updater.download(this, pct -> runOnUiThread(() -> {
                    if (pct >= 0) pd.setProgress(pct);
                    else pd.setIndeterminate(true);
                }));
                runOnUiThread(() -> {
                    pd.dismiss();
                    install(f);
                });
            } catch (Exception e) {
                runOnUiThread(() -> {
                    pd.dismiss();
                    new AlertDialog.Builder(this).setTitle("Download hat nicht geklappt")
                            .setMessage("Bitte Internet prüfen und nochmal versuchen.\n\nOder die Datei über den Browser laden:\n"
                                    + Updater.RELEASE_PAGE)
                            .setPositiveButton("Browser öffnen", (d, w) -> openUrl(Updater.RELEASE_PAGE))
                            .setNegativeButton("Schließen", null).show();
                });
            }
        }).start();
    }

    private void install(File f) {
        if (Build.VERSION.SDK_INT >= 26 && !getPackageManager().canRequestPackageInstalls()) {
            pendingInstall = f;
            new AlertDialog.Builder(this).setTitle("Einmal erlauben")
                    .setMessage("Android fragt jetzt, ob die Spielesammlung Updates installieren darf. "
                            + "Bitte „Dieser Quelle vertrauen“ bzw. „Zulassen“ einschalten und dann zurückkommen.")
                    .setPositiveButton("Weiter", (d, w) -> {
                        try {
                            startActivity(new Intent(android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                                    Uri.parse("package:" + getPackageName())));
                        } catch (Exception e) {
                            install2(f);
                        }
                    })
                    .setNegativeButton("Abbrechen", null).show();
            return;
        }
        install2(f);
    }

    private File pendingInstall;

    @Override
    protected void onResume() {
        super.onResume();
        if (pendingInstall != null && Build.VERSION.SDK_INT >= 26 && getPackageManager().canRequestPackageInstalls()) {
            File f = pendingInstall;
            pendingInstall = null;
            install2(f);
        }
    }

    private void install2(File f) {
        Intent i;
        if (Build.VERSION.SDK_INT >= 24) {
            i = new Intent(Intent.ACTION_INSTALL_PACKAGE);
            i.setData(ApkProvider.URI);
            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        } else {
            i = new Intent(Intent.ACTION_VIEW);
            i.setDataAndType(Uri.fromFile(f), "application/vnd.android.package-archive");
        }
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            startActivity(i);
        } catch (Exception e) {
            openUrl(Updater.RELEASE_PAGE);
        }
    }

    private void openUrl(String url) {
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
        } catch (ActivityNotFoundException e) {
            Toast.makeText(this, "Kein Browser gefunden: " + url, Toast.LENGTH_LONG).show();
        }
    }

    // ---------------------------------------------------------------- Hilfen

    private int ownVersionCode() {
        try {
            return getPackageManager().getPackageInfo(getPackageName(), 0).versionCode;
        } catch (Exception e) {
            return 0;
        }
    }

    private String ownVersionName() {
        try {
            return getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
        } catch (Exception e) {
            return "?";
        }
    }

    private static String android(int sdk) {
        switch (sdk) {
            case 19: return "4.4";
            case 21: return "5.0";
            case 22: return "5.1";
            case 23: return "6.0";
            case 24: return "7.0";
            case 25: return "7.1";
            default: return "(API " + sdk + ")";
        }
    }

    private String when(long t) {
        return DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(new Date(t));
    }

    private void show(View v) {
        ScrollView sv = new ScrollView(this);
        sv.addView(v);
        content.removeAllViews();
        content.addView(sv, new FrameLayout.LayoutParams(-1, -1));
    }

    private LinearLayout page() {
        LinearLayout p = new LinearLayout(this);
        p.setOrientation(LinearLayout.VERTICAL);
        p.setPadding(px(24), px(12), px(24), px(24));
        return p;
    }

    private View gap() {
        View v = new View(this);
        v.setLayoutParams(new LinearLayout.LayoutParams(1, px(16)));
        return v;
    }

    private LinearLayout row(String label, String value) {
        LinearLayout r = new LinearLayout(this);
        r.setPadding(px(12), px(8), px(12), px(8));
        r.setBackground(round(TILE, 8));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.setMargins(0, px(3), 0, px(3));
        r.setLayoutParams(lp);
        TextView l = text(label, 17, TEXT2, false);
        l.setPadding(0, 0, px(10), 0);
        r.addView(l, new LinearLayout.LayoutParams(0, -2, 0.4f));
        TextView v = text(value, 17, Color.WHITE, true);
        v.setEllipsize(null);
        r.addView(v, new LinearLayout.LayoutParams(0, -2, 0.6f));
        return r;
    }

    private TextView text(String s, int sp, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        if (bold) t.setTypeface(null, Typeface.BOLD);
        t.setEllipsize(TextUtils.TruncateAt.END);
        return t;
    }

    private Button button(String s, View.OnClickListener l) {
        Button b = new Button(this);
        b.setText(s);
        b.setAllCaps(false);
        b.setTextSize(16);
        b.setTextColor(Color.WHITE);
        b.setBackground(round(TILE2, 10));
        b.setPadding(px(14), px(6), px(14), px(6));
        b.setOnClickListener(l);
        ViewGroup.MarginLayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.setMargins(px(4), px(4), px(4), px(4));
        b.setLayoutParams(lp);
        return b;
    }

    private GradientDrawable round(int color, int radiusDp) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(px(radiusDp));
        return d;
    }

    private int px(int v) {
        return Math.round(v * dp);
    }
}
