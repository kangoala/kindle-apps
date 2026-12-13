package de.bb6.europafracht.net;

import android.content.Context;
import android.net.nsd.NsdManager;
import android.net.nsd.NsdServiceInfo;
import android.net.wifi.WifiManager;
import android.os.Handler;
import android.os.Looper;

import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Findet Spiele im WLAN automatisch (Android "Network Service Discovery", braucht keine Google-Dienste).
 * Klappt das nicht, kann man die IP-Adresse des Gastgebers auch von Hand eintippen.
 */
public class NsdHelper {

    public static final String TYPE = "_bb6fracht._tcp.";

    public interface FoundListener {
        void onGamesChanged(Map<String, String> games); // Name -> Adresse:Port
    }

    private final NsdManager nsd;
    private final Context ctx;
    private final Handler main = new Handler(Looper.getMainLooper());
    private NsdManager.RegistrationListener regListener;
    private NsdManager.DiscoveryListener discListener;
    private WifiManager.MulticastLock lock;
    private final Map<String, String> found = new LinkedHashMap<>();
    private final List<NsdServiceInfo> resolveQueue = new ArrayList<>();
    private boolean resolving = false;
    private FoundListener foundListener;

    public NsdHelper(Context c) {
        ctx = c.getApplicationContext();
        nsd = (NsdManager) ctx.getSystemService(Context.NSD_SERVICE);
    }

    private void acquireLock() {
        try {
            WifiManager wm = (WifiManager) ctx.getSystemService(Context.WIFI_SERVICE);
            if (wm != null && lock == null) {
                lock = wm.createMulticastLock("europafracht");
                lock.setReferenceCounted(false);
                lock.acquire();
            }
        } catch (Exception ignored) {
        }
    }

    private void releaseLock() {
        try {
            if (lock != null) lock.release();
        } catch (Exception ignored) {
        }
        lock = null;
    }

    // ---------------------------------------------------------------- Gastgeber

    public void register(String gameName, int port) {
        if (nsd == null) return;
        acquireLock();
        NsdServiceInfo info = new NsdServiceInfo();
        info.setServiceName(gameName);
        info.setServiceType(TYPE);
        info.setPort(port);
        regListener = new NsdManager.RegistrationListener() {
            @Override
            public void onRegistrationFailed(NsdServiceInfo s, int e) {
            }

            @Override
            public void onUnregistrationFailed(NsdServiceInfo s, int e) {
            }

            @Override
            public void onServiceRegistered(NsdServiceInfo s) {
            }

            @Override
            public void onServiceUnregistered(NsdServiceInfo s) {
            }
        };
        try {
            nsd.registerService(info, NsdManager.PROTOCOL_DNS_SD, regListener);
        } catch (Exception e) {
            regListener = null;
        }
    }

    public void unregister() {
        if (nsd != null && regListener != null) {
            try {
                nsd.unregisterService(regListener);
            } catch (Exception ignored) {
            }
        }
        regListener = null;
        if (discListener == null) releaseLock();
    }

    // ---------------------------------------------------------------- Suchen

    public void discover(FoundListener l) {
        if (nsd == null) return;
        stopDiscovery();
        foundListener = l;
        acquireLock();
        found.clear();
        discListener = new NsdManager.DiscoveryListener() {
            @Override
            public void onStartDiscoveryFailed(String t, int e) {
            }

            @Override
            public void onStopDiscoveryFailed(String t, int e) {
            }

            @Override
            public void onDiscoveryStarted(String t) {
            }

            @Override
            public void onDiscoveryStopped(String t) {
            }

            @Override
            public void onServiceFound(final NsdServiceInfo s) {
                main.post(new Runnable() {
                    @Override
                    public void run() {
                        resolveQueue.add(s);
                        resolveNext();
                    }
                });
            }

            @Override
            public void onServiceLost(final NsdServiceInfo s) {
                main.post(new Runnable() {
                    @Override
                    public void run() {
                        found.remove(s.getServiceName());
                        publish();
                    }
                });
            }
        };
        try {
            nsd.discoverServices(TYPE, NsdManager.PROTOCOL_DNS_SD, discListener);
        } catch (Exception e) {
            discListener = null;
        }
    }

    /** Android 7 kann immer nur einen Dienst gleichzeitig auflösen – daher eine Warteschlange. */
    private void resolveNext() {
        if (resolving || resolveQueue.isEmpty() || nsd == null) return;
        resolving = true;
        NsdServiceInfo s = resolveQueue.remove(0);
        try {
            nsd.resolveService(s, new NsdManager.ResolveListener() {
                @Override
                public void onResolveFailed(NsdServiceInfo si, int e) {
                    main.post(new Runnable() {
                        @Override
                        public void run() {
                            resolving = false;
                            resolveNext();
                        }
                    });
                }

                @Override
                public void onServiceResolved(final NsdServiceInfo si) {
                    main.post(new Runnable() {
                        @Override
                        public void run() {
                            resolving = false;
                            InetAddress h = si.getHost();
                            if (h != null) {
                                String addr = h.getHostAddress();
                                if (h instanceof Inet4Address || !addr.contains(":")) {
                                    found.put(si.getServiceName(), addr + ":" + si.getPort());
                                    publish();
                                }
                            }
                            resolveNext();
                        }
                    });
                }
            });
        } catch (Exception e) {
            resolving = false;
        }
    }

    private void publish() {
        if (foundListener != null) foundListener.onGamesChanged(new LinkedHashMap<>(found));
    }

    public void stopDiscovery() {
        if (nsd != null && discListener != null) {
            try {
                nsd.stopServiceDiscovery(discListener);
            } catch (Exception ignored) {
            }
        }
        discListener = null;
        foundListener = null;
        resolveQueue.clear();
        resolving = false;
        if (regListener == null) releaseLock();
    }

    /** Eigene IPv4-Adresse im WLAN (für die Anzeige beim Gastgeber). */
    public static String localIp() {
        try {
            String fallback = null;
            for (NetworkInterface ni : Collections.list(NetworkInterface.getNetworkInterfaces())) {
                if (!ni.isUp() || ni.isLoopback()) continue;
                for (InetAddress a : Collections.list(ni.getInetAddresses())) {
                    if (a instanceof Inet4Address && !a.isLoopbackAddress()) {
                        String ip = a.getHostAddress();
                        if (ni.getName().startsWith("wlan")) return ip;
                        if (fallback == null && a.isSiteLocalAddress()) fallback = ip;
                    }
                }
            }
            return fallback;
        } catch (Exception e) {
            return null;
        }
    }
}
