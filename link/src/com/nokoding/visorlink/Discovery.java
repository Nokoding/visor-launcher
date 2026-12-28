package com.nokoding.visorlink;

import android.content.Context;
import android.net.nsd.NsdManager;
import android.net.nsd.NsdServiceInfo;
import android.net.wifi.WifiManager;
import android.os.Handler;
import android.os.Looper;

import java.net.Inet4Address;
import java.net.InetAddress;
import java.util.ArrayDeque;
import java.util.Deque;

/**
 * FIND TV: looks for _visorlink._tcp services with NsdManager. While it runs it holds a Wi-Fi
 * multicast lock (some phones drop mDNS packets without it). The lock is released by stop(), which
 * the screen calls on pause, and by a 30 second timer. Callbacks come on NsdManager's own threads.
 * Only IPv4 addresses on a private LAN are reported.
 */
@SuppressWarnings("deprecation") // resolveService and getHost are deprecated from API 34, still the way on API 28 to 33
final class Discovery {
    static final String SERVICE_TYPE = "_visorlink._tcp";
    static final long MAX_RUN_MS = 30000;

    interface Listener {
        void onFound(String name, String host, int port);
        void onLost(String name);
        /** Called once when discovery has stopped, for any reason. */
        void onStopped();
    }

    private final Context app;
    private final Listener out;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Deque<NsdServiceInfo> pending = new ArrayDeque<>();
    private NsdManager nsd;
    private WifiManager.MulticastLock lock;
    private NsdManager.DiscoveryListener current;
    private boolean resolving;
    private final Runnable autoStop = new Runnable() {
        @Override public void run() { stop(); }
    };

    Discovery(Context c, Listener l) {
        app = c.getApplicationContext();
        out = l;
    }

    synchronized boolean running() {
        return current != null;
    }

    /** Starts looking. Returns false when Android refused (no NsdManager, or discovery failed to start). */
    synchronized boolean start() {
        if (current != null) return true;
        nsd = (NsdManager) app.getSystemService(Context.NSD_SERVICE);
        if (nsd == null) return false;
        try {
            WifiManager wm = (WifiManager) app.getSystemService(Context.WIFI_SERVICE);
            if (wm != null) {
                lock = wm.createMulticastLock("visorlink-find");
                lock.setReferenceCounted(false);
                lock.acquire();
            }
            final NsdManager.DiscoveryListener l = new NsdManager.DiscoveryListener() {
                @Override public void onStartDiscoveryFailed(String type, int err) { stopIf(this); }
                @Override public void onStopDiscoveryFailed(String type, int err) { stopIf(this); }
                @Override public void onDiscoveryStarted(String type) { }
                @Override public void onDiscoveryStopped(String type) { }
                @Override public void onServiceFound(NsdServiceInfo info) { found(this, info); }
                @Override public void onServiceLost(NsdServiceInfo info) {
                    if (info != null && info.getServiceName() != null) out.onLost(info.getServiceName());
                }
            };
            current = l;
            pending.clear();
            resolving = false;
            nsd.discoverServices(SERVICE_TYPE, NsdManager.PROTOCOL_DNS_SD, l);
            main.postDelayed(autoStop, MAX_RUN_MS);
            return true;
        } catch (RuntimeException e) {
            current = null;
            releaseLock();
            return false;
        }
    }

    /** Stops looking and releases the multicast lock. Safe to call at any time, more than once. */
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
        String type = info.getServiceType();
        if (type != null && !type.contains("_visorlink")) return;
        pending.add(info);
        resolveNext(l);
    }

    // NsdManager before API 34 allows one resolve at a time, so the finds wait in a queue.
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

    private synchronized void done(NsdManager.DiscoveryListener l) {
        resolving = false;
        resolveNext(l);
    }

    private void reportResolved(NsdManager.DiscoveryListener l, NsdServiceInfo i) {
        synchronized (this) {
            if (current != l) return;
        }
        InetAddress a = i.getHost();
        if (!(a instanceof Inet4Address)) return;
        String host = a.getHostAddress();
        int port = i.getPort();
        if (host == null || port < 1 || port > 65535 || !Address.isPrivateHost(host)) return;
        out.onFound(i.getServiceName() == null ? host : i.getServiceName(), host, port);
    }
}
