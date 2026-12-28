package com.nokoding.deck;

import android.app.ActivityManager;
import android.app.ApplicationExitInfo;
import android.content.Context;
import android.os.Build;
import android.os.Process;
import android.os.SystemClock;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.TimeZone;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/**
 * 2.29: the LINK LOG of the phone receiver. One line per event, kept in memory and in a small file in Deck's own storage
 * (Android/data/com.nokoding.deck/files/linklog.txt, or the app's private files when that is not available), so it survives a
 * restart of the process and of the box. It records receiver starts and stops, every request (path, sender address, time since the
 * previous one, how long it took), every wake with the screen before and after, the locks, power state hints, network changes and
 * why the process started. Never a token, a note text or a request body. Nothing is sent anywhere: the log shows on screen
 * (Setup, NOTIFICATIONS, LINK LOG) and sits in that file. Pure parts: LinkLogRing, LinkLogFmt, LinkLogStore, LinkLogGate, LinkLatency.
 *
 * Writing a line never blocks the caller: the line goes into the memory ring at once and the file write runs on one small worker.
 */
final class LinkLog {
    static final String FILE = "linklog.txt";

    @android.annotation.SuppressLint("StaticFieldLeak")
    private static LinkLog inst;

    static synchronized LinkLog get(Context c) {
        if (inst == null) inst = new LinkLog(c.getApplicationContext());
        return inst;
    }

    private final Context app;
    final LinkLogStore store;
    final LinkLatency latency = new LinkLatency();
    private final LinkLogGate reqGate = new LinkLogGate();
    private final ThreadPoolExecutor io;
    private final File file;
    private static boolean started;

    private LinkLog(Context c) {
        app = c;
        File dir = null;
        try { dir = c.getExternalFilesDir(null); } catch (Throwable ignored) {}
        if (dir == null) dir = c.getFilesDir();
        file = new File(dir, FILE);
        store = new LinkLogStore(file, LinkLogRing.DEFAULT_MAX);
        io = new ThreadPoolExecutor(1, 1, 20, TimeUnit.SECONDS, new LinkedBlockingQueue<Runnable>(512), r -> {
            Thread t = new Thread(r, "deck-linklog");
            t.setDaemon(true);
            return t;
        }, new ThreadPoolExecutor.DiscardPolicy());
        io.allowCoreThreadTimeOut(true);
    }

    String path() { return file.getPath(); }

    /** One event. kind is one of the LinkLogFmt.K_ names. Safe from any thread. */
    void add(String kind, String text) {
        try {
            long now = System.currentTimeMillis();
            String line = LinkLogFmt.line(now, TimeZone.getDefault().getOffset(now), kind, text);
            final String stored = store.add(line);
            if (stored == null) return;
            io.execute(() -> store.persist(stored));
        } catch (Throwable ignored) {
            // the log must never hurt the receiver
        }
    }

    /** A request line. Throttled: a flood is counted, not listed. */
    void request(String line) {
        if (!reqGate.allow(SystemClock.elapsedRealtime())) return;
        int d = reqGate.takeDropped();
        if (d > 0) add(LinkLogFmt.K_REQ, d + " MORE REQUESTS IN THE LAST SECONDS WERE NOT LISTED");
        add(LinkLogFmt.K_REQ, line);
    }

    ArrayList<String> lines(int n) { return store.newestFirst(n); }

    void clear() {
        store.clear();
        latency.clear();
    }

    /**
     * The first call in a process writes one PROC line: which part of Deck started it, and what the last process of Deck died of
     * (Android keeps that record from Android 11). Later calls do nothing. Call it at the start of every entry point.
     */
    static void processStart(Context c, String entry) {
        // the public build (no INTERNET permission, no receiver) keeps no log
        if (c.checkSelfPermission(android.Manifest.permission.INTERNET) != android.content.pm.PackageManager.PERMISSION_GRANTED) return;
        synchronized (LinkLog.class) {
            if (started) return;
            started = true;
        }
        try {
            final LinkLog l = get(c);
            l.add(LinkLogFmt.K_PROC, "PROCESS START  PID " + Process.myPid() + "  FIRST PART TO RUN: " + entry);
            final Context ctx = c.getApplicationContext();
            l.io.execute(() -> l.exitLine(ctx));
        } catch (Throwable ignored) {}
    }

    private void exitLine(Context ctx) {
        if (Build.VERSION.SDK_INT < 30) return;   // Android 11 added the record of why a process ended
        try {
            ActivityManager am = (ActivityManager) ctx.getSystemService(Context.ACTIVITY_SERVICE);
            List<ApplicationExitInfo> list = am == null ? null : am.getHistoricalProcessExitReasons(ctx.getPackageName(), 0, 4);
            if (list == null) return;
            for (ApplicationExitInfo e : list) {
                if (e.getPid() == Process.myPid()) continue;
                long ts = e.getTimestamp();
                add(LinkLogFmt.K_PROC, LinkLogFmt.exitLine(e.getReason(), e.getImportance(), ts, TimeZone.getDefault().getOffset(ts), e.getDescription()));
                return;
            }
        } catch (Throwable ignored) {}
    }
}
