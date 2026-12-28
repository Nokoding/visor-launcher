package com.nokoding.deck;

import android.annotation.SuppressLint;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.wifi.WifiManager;
import android.os.Build;
import android.os.Handler;
import android.os.PowerManager;
import android.os.SystemClock;

/**
 * 2.29 LINK KEEP ALIVE: owns the phone receiver (NoteServer) and everything that keeps it answering while the box is idle. Before 2.29
 * the receiver lived inside the notification listener service and nothing held the box awake, so after hours of standby the box could
 * be asleep, the Wi-Fi in power save, or the process frozen, and a note from the phone was served late or never.
 *
 * What it does, always on the main thread (NoteHub.h):
 *  - starts, restarts and stops the receiver to match PHONE LINK, LINK PORT and the INTERNET permission (LinkKeepPlan.plan decides),
 *  - while LINK KEEP ALIVE is on: holds a Wi-Fi lock, a bounded partial wake lock (10 minutes, renewed by the watchdog) and a quiet
 *    foreground service (LinkKeepService),
 *  - a watchdog every minute: renews the wake lock, checks the receiver is really answering (every 3 minutes it connects to itself),
 *    restarts it with a growing wait when it is not, and writes a line when it woke up late or after the CPU slept,
 *  - watches the network (a callback on the default network) and announces the service again when the address changes,
 *  - writes all of this to the LINK LOG.
 * Entry points that start it: the notification listener, the boot and update receiver, the keep alive service, Deck's home screen, and
 * every change of PHONE LINK, LINK PORT and LINK KEEP ALIVE. Every part is safe to lose: without the locks and the service the
 * receiver still runs, only the standby behaviour is weaker. Nothing here has run on a TV. Docs: docs/link-keepalive.md.
 */
final class LinkKeep {
    @SuppressLint("StaticFieldLeak")
    private static LinkKeep inst;

    static synchronized LinkKeep get(Context c) {
        if (inst == null) inst = new LinkKeep(c.getApplicationContext());
        return inst;
    }

    static synchronized LinkKeep peek() { return inst; }

    /** An entry point of Deck calls this first thing: the LINK LOG notes why the process started (only the first call in a process writes). */
    static void entry(Context c, String what) { LinkLog.processStart(c, what); }

    private final Context app;
    private final NoteHub hub;
    private final Handler h;
    private final SharedPreferences prefs;
    private NoteServer server;
    private PowerManager.WakeLock cpu;
    private WifiManager.WifiLock wifi;
    private long cpuAt;
    private volatile boolean fgs;
    private long fgsTryAt = -1;
    private int failures;
    private long lastUp = -1, lastEl = -1, lastBeatAt = -1, lastSelfAt = -1;
    private String lastAddr = "";
    private boolean watching, netWatch;
    private ConnectivityManager.NetworkCallback netCb;
    private final SharedPreferences.OnSharedPreferenceChangeListener prefListener = (sp, key) -> {
        if (key == null) return;
        if (key.equals(NoteHub.P_LINK) || key.equals(NoteHub.P_PORT) || key.equals(LinkKeepPlan.P_KEEP)
                || key.equals(IosDoor.PREF_ON) || key.equals(IosDoor.PREF_DEVICE)) request("setting " + key + " changed");
    };

    private LinkKeep(Context c) {
        app = c;
        hub = NoteHub.get(c);
        h = hub.h;
        prefs = hub.prefs;
        prefs.registerOnSharedPreferenceChangeListener(prefListener);
    }

    // ------------------------------------------------------------------ settings

    static boolean keepOn(SharedPreferences p) { return p.getBoolean(LinkKeepPlan.P_KEEP, LinkKeepPlan.KEEP_DEFAULT); }

    private boolean hasNet() { return app.checkSelfPermission(android.Manifest.permission.INTERNET) == PackageManager.PERMISSION_GRANTED; }

    private boolean locksHeld() {
        PowerManager.WakeLock c = cpu;
        return c != null && c.isHeld();
    }

    // ------------------------------------------------------------------ entry

    /** From any thread: look at the settings and do what the plan says. why goes to the LINK LOG. */
    void request(final String why) {
        h.post(() -> { try { syncNow(why); } catch (Throwable t) { LinkLog.get(app).add(LinkLogFmt.K_START, "LINK KEEP ERROR " + t.getClass().getSimpleName()); } });
    }

    /** The keep alive service says it is up or down. */
    void serviceUp(boolean up) { fgs = up; }

    private void syncNow(String why) {
        boolean linkOn = prefs.getBoolean(NoteHub.P_LINK, false);
        boolean keep = keepOn(prefs);
        boolean net = hasNet();
        int port = hub.port();
        NoteServer s = server;
        if (s != null && s.port() != port && linkOn) {
            LinkLog.get(app).add(LinkLogFmt.K_STOP, "RESTARTING THE RECEIVER: PORT CHANGED FROM " + s.port() + " TO " + port);
            stopServer();
            s = null;
        }
        boolean serverUp = s != null && (s.starting() || (s.running() && s.alive()));
        int a = LinkKeepPlan.plan(linkOn, keep, net, serverUp, locksHeld(), fgs);
        // 2.64: the iPhone and iPad link lives in this process too, with or without the phone link, and needs no locks
        IosDoor ios = IosDoors.get();
        if (ios != null) {
            ios.sync(app);
            if (ios.wanted(app)) {
                a &= ~LinkKeepPlan.A_STOP_FGS;
                if (!fgs) a |= LinkKeepPlan.A_START_FGS;
            }
        }
        if (s != null && s.failed() && linkOn && net) {
            // the last start failed (port busy): try again after a growing wait, not in a tight loop
            long wait = LinkKeepPlan.backoffMs(failures++);
            LinkLog.get(app).add(LinkLogFmt.K_START, "RECEIVER START FAILED, TRYING AGAIN IN " + LinkLogFmt.since(wait));
            stopServer();
            h.postDelayed(() -> request("retry after a failed start"), wait);
            a &= ~LinkKeepPlan.A_RUN_SERVER;
        } else if (s != null && s.running()) {
            failures = 0;
        }
        if (a != 0) LinkLog.get(app).add(LinkLogFmt.K_START, "LINK KEEP (" + LinkLogRing.clean(why) + "): " + LinkKeepPlan.planText(a)
                + "  [PHONE LINK " + (linkOn ? "ON" : "OFF") + ", KEEP ALIVE " + (keep ? "ON" : "OFF") + (net ? "" : ", NO INTERNET PERMISSION") + "]");
        if ((a & LinkKeepPlan.A_STOP_SERVER) != 0) { stopServer(); hub.linkStatus = net ? "OFF" : "NO INTERNET PERMISSION IN THIS BUILD"; }
        if ((a & LinkKeepPlan.A_RUN_SERVER) != 0) startServer();
        if ((a & LinkKeepPlan.A_DROP_LOCKS) != 0) dropLocks(why);
        if ((a & LinkKeepPlan.A_HOLD_LOCKS) != 0) holdLocks();
        if ((a & LinkKeepPlan.A_STOP_FGS) != 0) stopService();
        if ((a & LinkKeepPlan.A_START_FGS) != 0) startService();
        boolean want = linkOn && net;
        watch(want);
        netWatch(want);
    }

    // ------------------------------------------------------------------ the receiver

    private void startServer() {
        final NoteServer s = new NoteServer(app, hub, hub.port());
        server = s;
        hub.linkStatus = "STARTING";
        lastAddr = NoteNet.address(app);
        Thread t = new Thread(() -> {
            s.start();   // binding a socket is not main thread work
            h.post(() -> { if (server == s && s.running()) { logPower("RECEIVER UP"); hub.prewarmSounds(); } });
        }, "deck-link-start");
        t.setDaemon(true);
        t.start();
    }

    private void stopServer() {
        NoteServer s = server;
        server = null;
        if (s != null) s.stop();
    }

    // ------------------------------------------------------------------ locks and the service

    @SuppressWarnings("deprecation")
    private void holdLocks() {
        try {
            PowerManager pm = (PowerManager) app.getSystemService(Context.POWER_SERVICE);
            if (pm != null) {
                if (cpu == null) { cpu = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "deck:link"); cpu.setReferenceCounted(false); }
                // bounded: it ends by itself after 10 minutes unless the watchdog renews it
                cpu.acquire(LinkKeepPlan.wakeLockMs());
                cpuAt = SystemClock.elapsedRealtime();
            }
        } catch (Throwable t) {
            LinkLog.get(app).add(LinkLogFmt.K_LOCK, "WAKE LOCK FAILED: " + t.getClass().getSimpleName());
        }
        try {
            WifiManager wm = (WifiManager) app.getSystemService(Context.WIFI_SERVICE);
            if (wm != null) {
                if (wifi == null) { wifi = wm.createWifiLock(LinkKeepPlan.wifiMode(Build.VERSION.SDK_INT), "deck:link"); wifi.setReferenceCounted(false); }
                if (!wifi.isHeld()) wifi.acquire();
            }
        } catch (Throwable t) {
            LinkLog.get(app).add(LinkLogFmt.K_LOCK, "WIFI LOCK FAILED: " + t.getClass().getSimpleName());
        }
        LinkLog.get(app).add(LinkLogFmt.K_LOCK, lockText());
    }

    private void dropLocks(String why) {
        try { if (cpu != null && cpu.isHeld()) cpu.release(); } catch (Throwable ignored) {}
        try { if (wifi != null && wifi.isHeld()) wifi.release(); } catch (Throwable ignored) {}
        cpuAt = 0;
        LinkLog.get(app).add(LinkLogFmt.K_LOCK, "LOCKS RELEASED (" + LinkLogRing.clean(why) + ")");
    }

    private String lockText() {
        boolean w = false, f = false;
        try { w = cpu != null && cpu.isHeld(); } catch (Throwable ignored) {}
        try { f = wifi != null && wifi.isHeld(); } catch (Throwable ignored) {}
        return "WAKE LOCK " + (w ? "HELD (BOUNDED TO 10 MIN, RENEWED BY THE WATCHDOG)" : "NOT HELD") + "  WIFI LOCK " + (f ? (Build.VERSION.SDK_INT >= 29 ? "HELD (LOW LATENCY)" : "HELD (HIGH PERFORMANCE)") : "NOT HELD")
                + "  SERVICE " + (fgs ? "UP" : "DOWN");
    }

    private void startService() {
        long now = SystemClock.elapsedRealtime();
        if (fgsTryAt >= 0 && now - fgsTryAt < 60_000) return;   // do not ask again at once after a refusal
        fgsTryAt = now;
        try {
            app.startForegroundService(new Intent(app, LinkKeepService.class));
        } catch (Throwable t) {
            // Android 12 and newer refuse a foreground service started from the background in some states. The receiver runs anyway.
            LinkLog.get(app).add(LinkLogFmt.K_LOCK, "KEEP ALIVE SERVICE START REFUSED: " + t.getClass().getSimpleName() + ". THE RECEIVER RUNS WITHOUT IT, THE WATCHDOG TRIES AGAIN");
        }
    }

    private void stopService() {
        try { app.stopService(new Intent(app, LinkKeepService.class)); } catch (Throwable ignored) {}
        fgs = false;
        fgsTryAt = -1;
    }

    // ------------------------------------------------------------------ the watchdog

    private final Runnable tick = new Runnable() {
        @Override public void run() {
            try { watchdog(); } catch (Throwable t) { LinkLog.get(app).add(LinkLogFmt.K_WATCH, "WATCHDOG ERROR " + t.getClass().getSimpleName()); }
            if (watching) h.postDelayed(this, LinkKeepPlan.WATCHDOG_MS);
        }
    };

    private void watch(boolean on) {
        if (on == watching) return;
        watching = on;
        h.removeCallbacks(tick);
        if (on) {
            lastUp = SystemClock.uptimeMillis();
            lastEl = SystemClock.elapsedRealtime();
            h.postDelayed(tick, LinkKeepPlan.WATCHDOG_MS);
        }
    }

    private void watchdog() {
        long up = SystemClock.uptimeMillis(), el = SystemClock.elapsedRealtime();
        long dEl = lastEl < 0 ? 0 : el - lastEl, dUp = lastUp < 0 ? 0 : up - lastUp;
        long slept = LinkKeepPlan.sleptMs(dEl, dUp);
        long late = LinkKeepPlan.lateByMs(dEl, LinkKeepPlan.WATCHDOG_MS);
        if (late > 0) {
            LinkLog.get(app).add(LinkLogFmt.K_WATCH, "THE WATCHDOG RAN " + LinkLogFmt.since(late) + " LATE. CPU DEEP SLEEP IN THAT TIME: " + LinkLogFmt.since(slept)
                    + ". THE BOX WAS ASLEEP OR THIS PROCESS WAS FROZEN, SO A REQUEST IN THAT TIME WAS NOT ANSWERED UNTIL NOW");
            logPower("AFTER A LATE WATCHDOG");
        }
        lastUp = up;
        lastEl = el;
        boolean keep = keepOn(prefs);
        if (keep) {
            if (!locksHeld() || LinkKeepPlan.renewWakeLock(el, cpuAt)) {
                boolean lost = !locksHeld() && cpuAt > 0;
                holdLockQuiet();
                if (lost) LinkLog.get(app).add(LinkLogFmt.K_LOCK, "THE WAKE LOCK WAS NOT HELD ANY MORE (IT RAN OUT OR ANDROID RELEASED IT). TAKEN AGAIN. " + lockText());
            }
            if (!fgs) startService();
        }
        NoteServer s = server;
        if (s == null || !(s.starting() || s.alive())) {
            LinkLog.get(app).add(LinkLogFmt.K_WATCH, "THE RECEIVER IS NOT RUNNING. STARTING IT AGAIN");
            request("watchdog found the receiver down");
        } else if (s.running() && (lastSelfAt < 0 || el - lastSelfAt >= LinkKeepPlan.SELF_CHECK_MS)) {
            lastSelfAt = el;
            final NoteServer chk = s;
            Thread t = new Thread(() -> {
                boolean ok = chk.selfCheck();
                if (!ok) h.post(() -> {
                    if (server != chk) return;
                    LinkLog.get(app).add(LinkLogFmt.K_WATCH, "THE RECEIVER DID NOT ANSWER A CONNECTION FROM THIS BOX. RESTARTING IT");
                    stopServer();
                    request("self check failed");
                });
            }, "deck-link-check");
            t.setDaemon(true);
            t.start();
        }
        if (LinkKeepPlan.heartbeatDue(el, lastBeatAt)) {
            lastBeatAt = el;
            LinkLog.get(app).add(LinkLogFmt.K_WATCH, "STILL RUNNING. " + lockText() + "  LAST REQUEST " + NoteServer.lastRequestText());
            logPower("HEARTBEAT");
        }
    }

    @SuppressWarnings("deprecation")
    private void holdLockQuiet() {
        try {
            if (cpu != null) { cpu.acquire(LinkKeepPlan.wakeLockMs()); cpuAt = SystemClock.elapsedRealtime(); }
            else holdLocks();
            if (wifi != null && !wifi.isHeld()) wifi.acquire();
        } catch (Throwable ignored) {}
    }

    // ------------------------------------------------------------------ the network

    private final Runnable netTask = this::netChanged;

    private void netWatch(boolean on) {
        if (on == netWatch) return;
        netWatch = on;
        try {
            ConnectivityManager cm = (ConnectivityManager) app.getSystemService(Context.CONNECTIVITY_SERVICE);
            if (cm == null) return;
            if (on) {
                netCb = new ConnectivityManager.NetworkCallback() {
                    @Override public void onAvailable(Network n) { poke(); }
                    @Override public void onLost(Network n) { poke(); }
                    @Override public void onLinkPropertiesChanged(Network n, android.net.LinkProperties lp) { poke(); }
                    private void poke() { h.removeCallbacks(netTask); h.postDelayed(netTask, LinkKeepPlan.NET_DEBOUNCE_MS); }
                };
                cm.registerDefaultNetworkCallback(netCb, h);
            } else if (netCb != null) {
                cm.unregisterNetworkCallback(netCb);
                netCb = null;
            }
        } catch (Throwable t) {
            netWatch = false;
            LinkLog.get(app).add(LinkLogFmt.K_NET, "NETWORK WATCH FAILED: " + t.getClass().getSimpleName());
        }
    }

    private String netType() {
        try {
            ConnectivityManager cm = (ConnectivityManager) app.getSystemService(Context.CONNECTIVITY_SERVICE);
            Network n = cm == null ? null : cm.getActiveNetwork();
            NetworkCapabilities nc = n == null ? null : cm.getNetworkCapabilities(n);
            if (nc == null) return "NO NETWORK";
            if (nc.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) return "WIFI";
            if (nc.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)) return "ETHERNET";
            return "OTHER";
        } catch (Throwable t) {
            return "?";
        }
    }

    private void netChanged() {
        String now = NoteNet.address(app);
        String type = netType();
        boolean changed = LinkKeepPlan.reannounce(lastAddr, now);
        LinkLog.get(app).add(LinkLogFmt.K_NET, LinkKeepPlan.netLine(now.isEmpty() ? "NETWORK LOST OR CHANGED" : "NETWORK UP", now, type));
        if (changed && !lastAddr.isEmpty()) {
            LinkLog.get(app).add(LinkLogFmt.K_NET, "THE ADDRESS OF THIS BOX CHANGED FROM " + LinkLogFmt.safePeer(lastAddr) + " TO " + LinkLogFmt.safePeer(now)
                    + ". A PHONE THAT SAVED THE OLD ADDRESS WILL NOT REACH THE TV. GIVE THE BOX A FIXED ADDRESS IN THE ROUTER");
        }
        if (!now.isEmpty()) lastAddr = now;
        NoteServer s = server;
        if (changed && s != null && s.running()) s.reannounce();
        if (!now.isEmpty() && (s == null || !s.alive())) request("network came back");
    }

    // ------------------------------------------------------------------ log helpers

    private void logPower(String what) {
        try {
            long slept = lastBeatSlept();
            LinkLog.get(app).add(LinkLogFmt.K_POWER, what + "  " + LinkPower.line(app, slept));
        } catch (Throwable ignored) {}
    }

    private long beatEl = -1, beatUp = -1;

    /** The CPU deep sleep time since the last power line, or a negative number the first time. */
    private long lastBeatSlept() {
        long el = SystemClock.elapsedRealtime(), up = SystemClock.uptimeMillis();
        long r = beatEl < 0 ? -1 : LinkKeepPlan.sleptMs(el - beatEl, up - beatUp);
        beatEl = el;
        beatUp = up;
        return r;
    }

    /** One line for the LINK HEALTH row. */
    static String stateText(Context c) {
        LinkKeep k = peek();
        if (k == null) return "LINK KEEP ALIVE HAS NOT STARTED IN THIS PROCESS YET";
        return "KEEP ALIVE " + (keepOn(k.prefs) ? "ON" : "OFF") + ".  " + k.lockText() + "  NETWORK " + (k.lastAddr.isEmpty() ? "NO ADDRESS" : k.lastAddr);
    }
}
