package com.nokoding.visorlink;

import android.content.Context;
import android.net.nsd.NsdManager;
import android.net.nsd.NsdServiceInfo;
import android.net.wifi.WifiManager;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;

import java.net.Inet4Address;
import java.net.InetAddress;
import java.util.ArrayDeque;
import java.util.Deque;

/**
 * Finds the TV's Wireless debugging ports with NsdManager: _adb-tls-pairing._tcp (only while the "Pair device with
 * pairing code" pop up is open on the TV) and _adb-tls-connect._tcp (the connect port, which changes every time
 * Wireless debugging is switched on). Same shape as Discovery: a multicast lock while it runs, a 30 second limit,
 * IPv4 on a home network only. Unverified on a real TV.
 */
@SuppressWarnings("deprecation") // resolveService and getHost are deprecated from API 34, still the way on API 28 to 33
final class AdbDiscovery {
    static final String PAIRING = "_adb-tls-pairing._tcp";
    static final String CONNECT = "_adb-tls-connect._tcp";
    static final long MAX_RUN_MS = 30000;

    interface Listener {
        void onFound(String type, String name, String host, int port);
        void onStopped();
    }

    private final Context app;
    private final Listener out;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Deque<NsdServiceInfo> pending = new ArrayDeque<>();
    private NsdManager nsd;
    private WifiManager.MulticastLock lock;
    private NsdManager.DiscoveryListener current;
    private String type = "";
    private boolean resolving;
    private final Runnable autoStop = new Runnable() {
        @Override public void run() { stop(); }
    };

    AdbDiscovery(Context c, Listener l) {
        app = c.getApplicationContext();
        out = l;
    }

    synchronized boolean running() {
        return current != null;
    }

    synchronized boolean start(String serviceType) {
        if (current != null) stop();
        nsd = (NsdManager) app.getSystemService(Context.NSD_SERVICE);
        if (nsd == null) return false;
        try {
            WifiManager wm = (WifiManager) app.getSystemService(Context.WIFI_SERVICE);
            if (wm != null) {
                lock = wm.createMulticastLock("visorlink-adb");
                lock.setReferenceCounted(false);
                lock.acquire();
            }
            type = serviceType;
            final NsdManager.DiscoveryListener l = new NsdManager.DiscoveryListener() {
                @Override public void onStartDiscoveryFailed(String t, int err) { stopIf(this); }
                @Override public void onStopDiscoveryFailed(String t, int err) { stopIf(this); }
                @Override public void onDiscoveryStarted(String t) { }
                @Override public void onDiscoveryStopped(String t) { }
                @Override public void onServiceFound(NsdServiceInfo info) { found(this, info); }
                @Override public void onServiceLost(NsdServiceInfo info) { }
            };
            current = l;
            pending.clear();
            resolving = false;
            nsd.discoverServices(serviceType, NsdManager.PROTOCOL_DNS_SD, l);
            main.postDelayed(autoStop, MAX_RUN_MS);
            return true;
        } catch (RuntimeException e) {
            current = null;
            releaseLock();
            return false;
        }
    }

    synchronized void stop() {
        main.removeCallbacks(autoStop);
        NsdManager.DiscoveryListener l = current;
        current = null;
        pending.clear();
        resolving = false;
        releaseLock();
        if (l == null) return;
        try {
            if (nsd != null) nsd.stopServiceDiscovery(l);
        } catch (RuntimeException ignored) {
            // not running any more
        }
        out.onStopped();
    }

    private void releaseLock() {
        if (lock != null) {
            try {
                if (lock.isHeld()) lock.release();
            } catch (RuntimeException ignored) {
                // already released
            }
            lock = null;
        }
    }

    private synchronized void stopIf(NsdManager.DiscoveryListener l) {
        if (current == l) stop();
    }

    private synchronized void found(NsdManager.DiscoveryListener l, NsdServiceInfo info) {
        if (current != l || info == null) return;
        pending.add(info);
        resolveNext(l);
    }

    private synchronized void resolveNext(final NsdManager.DiscoveryListener l) {
        if (current != l || resolving || pending.isEmpty() || nsd == null) return;
        final NsdServiceInfo next = pending.poll();
        resolving = true;
        try {
            nsd.resolveService(next, new NsdManager.ResolveListener() {
                @Override public void onResolveFailed(NsdServiceInfo i, int err) { done(l); }
                @Override public void onServiceResolved(NsdServiceInfo i) {
                    reportResolved(l, i);
                    done(l);
                }
            });
        } catch (RuntimeException e) {
            resolving = false;
        }
    }

    /** The TV announces IPv6 too, and from Android 14 the one address getHost gives can be that one. */
    private static InetAddress ipv4(NsdServiceInfo i) {
        if (Build.VERSION.SDK_INT >= 34) {
            for (InetAddress a : i.getHostAddresses()) {
                if (a instanceof Inet4Address) return a;
            }
        }
        InetAddress a = i.getHost();
        return a instanceof Inet4Address ? a : null;
    }

    private synchronized void done(NsdManager.DiscoveryListener l) {
        resolving = false;
        resolveNext(l);
    }

    private void reportResolved(NsdManager.DiscoveryListener l, NsdServiceInfo i) {
        String t;
        synchronized (this) {
            if (current != l) return;
            t = type;
        }
        InetAddress a = ipv4(i);
        if (a == null) return;
        String host = a.getHostAddress();
        int port = i.getPort();
        if (host == null || port < 1 || port > 65535 || !Address.isPrivateHost(host)) return;
        out.onFound(t, i.getServiceName() == null ? host : i.getServiceName(), host, port);
    }
}
