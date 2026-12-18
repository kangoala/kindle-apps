package de.bb6.trainingsbuch;

import android.annotation.TargetApi;
import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.provider.DocumentsContract;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.Charset;

/**
 * Vom Benutzer gewählter Speicherordner (über die Android-Ordnerauswahl, ab Android 5).
 * Das kann ein Ordner auf dem Tablet, der SD-Karte oder in einer Cloud-App sein,
 * sofern diese App Ordner zur Auswahl anbietet.
 */
public final class Folder {
    private Folder() {
    }

    private static final String KEY = "zielOrdner";

    public static boolean supported() {
        return Build.VERSION.SDK_INT >= 21;
    }

    public static Uri get(Context c) {
        String s = AutoExport.prefs(c).getString(KEY, null);
        return s == null ? null : Uri.parse(s);
    }

    /** Lesbarer Name des Ordners, z. B. „Download/Training“. */
    public static String label(Context c) {
        Uri u = get(c);
        if (u == null || !supported()) return null;
        try {
            String id = DocumentsContract.getTreeDocumentId(u);
            String host = u.getAuthority() == null ? "" : u.getAuthority();
            String place = host.contains("externalstorage") ? "" : appName(host) + ": ";
            int colon = id.indexOf(':');
            String path = colon >= 0 ? id.substring(colon + 1) : id;
            String vol = colon >= 0 ? id.substring(0, colon) : "";
            if (host.contains("externalstorage")) {
                place = "primary".equals(vol) ? "Interner Speicher/" : "SD-Karte/";
            }
            return place + (path.isEmpty() ? "" : path);
        } catch (Exception e) {
            return u.toString();
        }
    }

    private static String appName(String authority) {
        String a = authority.toLowerCase(java.util.Locale.ROOT);
        if (a.contains("nextcloud")) return "Nextcloud";
        if (a.contains("google.android.apps.docs")) return "Google Drive";
        if (a.contains("dropbox")) return "Dropbox";
        if (a.contains("onedrive") || a.contains("skydrive")) return "OneDrive";
        if (a.contains("owncloud")) return "ownCloud";
        return authority;
    }

    public static Intent pickIntent() {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE);
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
        return i;
    }

    @TargetApi(21)
    public static void set(Context c, Intent data) {
        Uri tree = data.getData();
        if (tree == null) return;
        try {
            c.getContentResolver().takePersistableUriPermission(tree,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
        } catch (Exception e) {
            Link.get().log("! Ordnerrecht nicht dauerhaft: " + e);
        }
        AutoExport.prefs(c).edit().putString(KEY, tree.toString()).apply();
    }

    public static void clear(Context c) {
        Uri u = get(c);
        if (u != null && supported()) {
            try {
                c.getContentResolver().releasePersistableUriPermission(u,
                        Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
            } catch (Exception ignored) {
            }
        }
        AutoExport.prefs(c).edit().remove(KEY).apply();
    }

    /** Datei im gewählten Ordner anlegen oder überschreiben. Gibt false zurück, wenn kein Ordner gewählt ist. */
    public static boolean write(Context c, String name, String text, String mime) throws IOException {
        Uri tree = get(c);
        if (tree == null || !supported()) return false;
        return write21(c, tree, name, text, mime);
    }

    @TargetApi(21)
    private static boolean write21(Context c, Uri tree, String name, String text, String mime) throws IOException {
        ContentResolver cr = c.getContentResolver();
        String treeId = DocumentsContract.getTreeDocumentId(tree);
        Uri dir = DocumentsContract.buildDocumentUriUsingTree(tree, treeId);
        Uri file = find(cr, tree, treeId, name);
        if (file == null) {
            try {
                file = DocumentsContract.createDocument(cr, dir, mime, name);
            } catch (Exception e) {
                throw new IOException("Datei im Ordner nicht anlegbar: " + e.getMessage());
            }
            if (file == null) throw new IOException("Datei im Ordner nicht anlegbar (Ordner noch erreichbar?)");
        }
        OutputStream o = cr.openOutputStream(file, "wt");
        if (o == null) throw new IOException("Ordner nicht beschreibbar");
        try {
            o.write(text.getBytes(Charset.forName("UTF-8")));
        } finally {
            o.close();
        }
        return true;
    }

    @TargetApi(21)
    private static Uri find(ContentResolver cr, Uri tree, String treeId, String name) {
        Uri children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, treeId);
        try (Cursor cur = cr.query(children, new String[]{DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                DocumentsContract.Document.COLUMN_DISPLAY_NAME}, null, null, null)) {
            if (cur == null) return null;
            while (cur.moveToNext()) {
                if (name.equals(cur.getString(1))) return DocumentsContract.buildDocumentUriUsingTree(tree, cur.getString(0));
            }
        } catch (Exception e) {
            Link.get().log("! Ordner nicht lesbar: " + e);
        }
        return null;
    }
}
