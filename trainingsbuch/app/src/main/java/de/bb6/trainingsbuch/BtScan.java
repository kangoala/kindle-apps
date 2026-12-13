package de.bb6.trainingsbuch;

import android.annotation.SuppressLint;
import android.annotation.TargetApi;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.le.BluetoothLeScanner;
import android.bluetooth.le.ScanCallback;
import android.bluetooth.le.ScanRecord;
import android.bluetooth.le.ScanResult;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.ParcelUuid;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * Sucht Bluetooth-Geräte in der Nähe (klassisch und Bluetooth LE) und markiert solche,
 * die wie eine Trainingskonsole aussehen. Nur zur Prüfung, ob die Konsole Bluetooth kann.
 */
public final class BtScan {

    /** Standard-Dienst „Fitness Machine“ (Bluetooth SIG, 0x1826). */
    static final UUID FTMS = UUID.fromString("00001826-0000-1000-8000-00805f9b34fb");
    /** Kennungen, nach denen die Hersteller-App sucht. */
    static final UUID LF_A = UUID.fromString("fb694b90-f49e-4597-8306-171bba78f846");
    static final UUID LF_B = UUID.fromString("a026ee07-0a7d-4ab3-97fa-f1500f9feb8b");
    /** Puls-Dienst (Brustgurt), 0x180D. */
    static final UUID HEART = UUID.fromString("0000180d-0000-1000-8000-00805f9b34fb");

    public static final class Found {
        public String address, name = "";
        public int rssi;
        public boolean le, classic;
        public final List<String> services = new ArrayList<>();
        public String hint = "";

        public boolean likelyConsole() {
            return !hint.isEmpty() && !hint.startsWith("Pulsgurt");
        }
    }

    public interface Listener {
        void onUpdate();

        void onFinished();
    }

    private final Context ctx;
    private final Listener listener;
    private final Handler main = new Handler(Looper.getMainLooper());
    public final Map<String, Found> found = new LinkedHashMap<>();
    public volatile boolean running;
    private Object leCallback;

    public BtScan(Context c, Listener l) {
        ctx = c.getApplicationContext();
        listener = l;
    }

    public static BluetoothAdapter adapter() {
        return BluetoothAdapter.getDefaultAdapter();
    }

    private final BroadcastReceiver receiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context c, Intent i) {
            if (BluetoothDevice.ACTION_FOUND.equals(i.getAction())) {
                BluetoothDevice d = i.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE);
                short rssi = i.getShortExtra(BluetoothDevice.EXTRA_RSSI, Short.MIN_VALUE);
                if (d != null) add(d, rssi, false, null);
            } else if (BluetoothAdapter.ACTION_DISCOVERY_FINISHED.equals(i.getAction())) {
                Link.get().log("Bluetooth: klassische Suche beendet");
            }
        }
    };

    @SuppressLint("MissingPermission")
    public void start(int seconds) {
        BluetoothAdapter a = adapter();
        if (a == null || running) return;
        running = true;
        found.clear();
        Link.get().log("Bluetooth: Suche gestartet (" + seconds + " s)");
        IntentFilter f = new IntentFilter(BluetoothDevice.ACTION_FOUND);
        f.addAction(BluetoothAdapter.ACTION_DISCOVERY_FINISHED);
        ctx.registerReceiver(receiver, f);
        // Bekannte (gekoppelte) Geräte gleich mit aufführen
        try {
            for (BluetoothDevice d : a.getBondedDevices()) add(d, Short.MIN_VALUE, false, null);
        } catch (Exception ignored) {
        }
        try {
            a.startDiscovery();
        } catch (Exception e) {
            Link.get().log("Bluetooth: klassische Suche nicht möglich: " + e);
        }
        startLe(a);
        main.postDelayed(this::stop, seconds * 1000L);
    }

    @SuppressLint("MissingPermission")
    public void stop() {
        if (!running) return;
        running = false;
        BluetoothAdapter a = adapter();
        try {
            ctx.unregisterReceiver(receiver);
        } catch (Exception ignored) {
        }
        try {
            if (a != null) a.cancelDiscovery();
        } catch (Exception ignored) {
        }
        stopLe(a);
        Link.get().log("Bluetooth: Suche beendet, " + found.size() + " Geräte gefunden");
        for (Found x : found.values()) {
            Link.get().log("  " + x.address + "  " + (x.name.isEmpty() ? "(ohne Namen)" : x.name)
                    + (x.le ? "  LE" : "") + (x.classic ? "  klassisch" : "")
                    + (x.rssi > Short.MIN_VALUE ? "  " + x.rssi + " dBm" : "")
                    + (x.services.isEmpty() ? "" : "  Dienste " + x.services)
                    + (x.hint.isEmpty() ? "" : "  → " + x.hint));
        }
        listener.onFinished();
    }

    @SuppressLint("MissingPermission")
    private void startLe(BluetoothAdapter a) {
        try {
            if (Build.VERSION.SDK_INT >= 21) {
                startLe21(a);
            } else if (Build.VERSION.SDK_INT >= 18) {
                BluetoothAdapter.LeScanCallback cb = (d, rssi, rec) -> add(d, rssi, true, parseUuids(rec));
                leCallback = cb;
                //noinspection deprecation
                a.startLeScan(cb);
            }
        } catch (Exception e) {
            Link.get().log("Bluetooth LE: Suche nicht möglich: " + e);
        }
    }

    @SuppressLint("MissingPermission")
    private void stopLe(BluetoothAdapter a) {
        if (a == null || leCallback == null) return;
        try {
            if (Build.VERSION.SDK_INT >= 21) {
                stopLe21(a);
            } else if (Build.VERSION.SDK_INT >= 18) {
                //noinspection deprecation
                a.stopLeScan((BluetoothAdapter.LeScanCallback) leCallback);
            }
        } catch (Exception ignored) {
        }
        leCallback = null;
    }

    @TargetApi(21)
    @SuppressLint("MissingPermission")
    private void startLe21(BluetoothAdapter a) {
        BluetoothLeScanner s = a.getBluetoothLeScanner();
        if (s == null) {
            Link.get().log("Bluetooth LE: kein Scanner (Bluetooth aus?)");
            return;
        }
        ScanCallback cb = new ScanCallback() {
            @Override
            public void onScanResult(int type, ScanResult r) {
                List<UUID> ids = new ArrayList<>();
                ScanRecord rec = r.getScanRecord();
                if (rec != null && rec.getServiceUuids() != null) {
                    for (ParcelUuid p : rec.getServiceUuids()) ids.add(p.getUuid());
                }
                String advName = rec != null ? rec.getDeviceName() : null;
                Found f = add(r.getDevice(), r.getRssi(), true, ids);
                if (f != null && f.name.isEmpty() && advName != null) {
                    f.name = advName;
                    classify(f);
                }
            }

            @Override
            public void onScanFailed(int code) {
                Link.get().log("Bluetooth LE: Suche fehlgeschlagen, Code " + code);
            }
        };
        leCallback = cb;
        s.startScan(cb);
    }

    @TargetApi(21)
    @SuppressLint("MissingPermission")
    private void stopLe21(BluetoothAdapter a) {
        BluetoothLeScanner s = a.getBluetoothLeScanner();
        if (s != null) s.stopScan((ScanCallback) leCallback);
    }

    @SuppressLint("MissingPermission")
    private Found add(BluetoothDevice d, int rssi, boolean le, List<UUID> uuids) {
        if (d == null) return null;
        final Found[] out = new Found[1];
        synchronized (found) {
            Found f = found.get(d.getAddress());
            if (f == null) {
                f = new Found();
                f.address = d.getAddress();
                found.put(f.address, f);
            }
            String n = null;
            try {
                n = d.getName();
            } catch (Exception ignored) {
            }
            if (n != null && !n.isEmpty()) f.name = n;
            if (rssi != Short.MIN_VALUE) f.rssi = rssi;
            else if (f.rssi == 0) f.rssi = Short.MIN_VALUE;
            if (le) f.le = true;
            else f.classic = true;
            if (uuids != null) {
                for (UUID u : uuids) {
                    String s = describe(u);
                    if (!f.services.contains(s)) f.services.add(s);
                }
            }
            classify(f);
            out[0] = f;
        }
        main.post(listener::onUpdate);
        return out[0];
    }

    static void classify(Found f) {
        String n = f.name.toLowerCase(Locale.ROOT);
        if (f.services.contains("LFopen") ) f.hint = "Konsole (LFopen, wie Hersteller-App)";
        else if (f.services.contains("Fitness-Gerät (FTMS)")) f.hint = "Trainingsgerät mit Standard-Bluetooth (FTMS)";
        else if (n.contains("lfopen") || n.contains("life") || n.contains("track") || n.startsWith("lf")
                || n.contains("lifecycle") || n.contains("console"))
            f.hint = "Name passt zu einer Konsole";
        else if (f.services.contains("Puls")) f.hint = "Pulsgurt";
        else f.hint = "";
    }

    static String describe(UUID u) {
        if (u.equals(FTMS)) return "Fitness-Gerät (FTMS)";
        if (u.equals(LF_A) || u.equals(LF_B)) return "LFopen";
        if (u.equals(HEART)) return "Puls";
        String s = u.toString();
        if (s.endsWith("-0000-1000-8000-00805f9b34fb")) return "0x" + s.substring(4, 8).toUpperCase(Locale.ROOT);
        return s;
    }

    /** Dienst-Kennungen aus den Rohdaten der Werbung (für Android 4.4). */
    static List<UUID> parseUuids(byte[] rec) {
        List<UUID> out = new ArrayList<>();
        if (rec == null) return out;
        int i = 0;
        while (i < rec.length - 1) {
            int len = rec[i] & 0xFF;
            if (len == 0 || i + len >= rec.length) break;
            int type = rec[i + 1] & 0xFF;
            if (type == 0x02 || type == 0x03) {
                for (int k = i + 2; k + 1 <= i + len; k += 2) {
                    int v = (rec[k] & 0xFF) | ((rec[k + 1] & 0xFF) << 8);
                    out.add(UUID.fromString(String.format("%08x-0000-1000-8000-00805f9b34fb", v)));
                }
            } else if (type == 0x06 || type == 0x07) {
                for (int k = i + 2; k + 15 <= i + len; k += 16) {
                    long lsb = 0, msb = 0;
                    for (int b = 0; b < 8; b++) lsb |= (long) (rec[k + b] & 0xFF) << (8 * b);
                    for (int b = 0; b < 8; b++) msb |= (long) (rec[k + 8 + b] & 0xFF) << (8 * b);
                    out.add(new UUID(msb, lsb));
                }
            }
            i += len + 1;
        }
        return out;
    }
}
