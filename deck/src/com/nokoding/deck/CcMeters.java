package com.nokoding.deck;

import android.app.ActivityManager;
import android.content.Context;
import android.os.Environment;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Process;
import android.os.StatFs;
import android.os.SystemClock;

import java.io.RandomAccessFile;

/**
 * 2.37: the readings behind the control center's meters, taken on a background thread every 5 seconds (MeterPlan, 2.40) and
 * after an app close, only between start() and stop(). The same sources as the home stats panel (StatsView), plus a thermal zone when Android lets the app
 * read one. A value that can't be read stays at -1 and its meter is left out.
 */
final class CcMeters {
    /** One set of readings. Filled by copyTo, so the UI thread allocates nothing. */
    static final class Snapshot {
        float cpu = -1f, ram = -1f, sto = -1f;
        int temp = MeterMath.NO_TEMP;
        long ramUsed, ramTotal, stoUsed, stoTotal;
        /** True when cpu is the whole box, false when it is only Deck's own share. */
        boolean wholeCpu;
    }

    private final Snapshot now = new Snapshot();
    private final int cores = Math.max(1, Runtime.getRuntime().availableProcessors());
    private HandlerThread thread;
    private Handler handler;
    private volatile boolean running;
    private Sampler sampler;
    /** An app was closed: read again, soon. */
    private final Runnable refresh = this::refresh;

    int cores() { return cores; }

    boolean running() { return running; }

    /** Starts sampling. onSample runs on the worker thread after each reading. */
    synchronized void start(Context c, Runnable onSample) {
        if (running) return;
        running = true;
        thread = new HandlerThread("deck-meters", Process.THREAD_PRIORITY_BACKGROUND);
        thread.start();
        handler = new Handler(thread.getLooper());
        sampler = new Sampler(c.getApplicationContext(), handler, onSample);
        handler.post(sampler);
        MeterPlan.listen(refresh);
    }

    /** Reads again shortly, instead of waiting for the next 5 seconds. */
    synchronized void refresh() {
        if (!running) return;
        handler.removeCallbacks(sampler);
        handler.postDelayed(sampler, MeterPlan.SETTLE_MS);
    }

    synchronized void stop() {
        if (!running) return;
        running = false;
        MeterPlan.unlisten(refresh);
        sampler = null;
        handler.removeCallbacksAndMessages(null);
        // the last message closes the files on the thread that uses them
        final HandlerThread t = thread;
        handler.post(t::quit);
        thread = null;
        handler = null;
    }

    synchronized void copyTo(Snapshot s) {
        s.cpu = now.cpu; s.ram = now.ram; s.sto = now.sto; s.temp = now.temp;
        s.ramUsed = now.ramUsed; s.ramTotal = now.ramTotal; s.stoUsed = now.stoUsed; s.stoTotal = now.stoTotal;
        s.wholeCpu = now.wholeCpu;
    }

    /** Everything here belongs to the worker thread. */
    private final class Sampler implements Runnable {
        private final Handler h;
        private final Runnable onSample;
        private final ActivityManager am;
        private final ActivityManager.MemoryInfo mi = new ActivityManager.MemoryInfo();
        private final String dataPath = Environment.getDataDirectory().getPath();
        private final byte[] buf = new byte[512];
        private final long[] times = new long[2];
        private StatFs fs;
        private RandomAccessFile stat, zone;
        private boolean opened, first = true;
        private long lastTotal = -1, lastIdle, lastOwn = -1, lastAt;

        Sampler(Context app, Handler h, Runnable onSample) {
            this.h = h;
            this.onSample = onSample;
            am = (ActivityManager) app.getSystemService(Context.ACTIVITY_SERVICE);
        }

        private void open() {
            opened = true;
            try { fs = new StatFs(dataPath); } catch (Throwable ignored) {}
            try { stat = new RandomAccessFile("/proc/stat", "r"); } catch (Throwable ignored) { stat = null; }
            // the first zone that reads as a sensible temperature; most Android boxes refuse all of them
            for (int i = 0; i < 10 && zone == null; i++) {
                RandomAccessFile f = null;
                try {
                    f = new RandomAccessFile("/sys/class/thermal/thermal_zone" + i + "/temp", "r");
                    if (MeterMath.temperature(MeterMath.number(buf, f.read(buf))) != MeterMath.NO_TEMP) { zone = f; f = null; }
                } catch (Throwable ignored) {
                    // not readable
                } finally {
                    close(f);
                }
            }
        }

        private void close(RandomAccessFile f) {
            try { if (f != null) f.close(); } catch (Throwable ignored) {}
        }

        @Override public void run() {
            if (!running) return;
            h.removeCallbacks(this);   // one pending run at a time; a refresh that lands during this one still gets its own
            if (!opened) open();
            long at = SystemClock.elapsedRealtime();
            float cpu = -1f, ram = -1f, sto = -1f;
            int temp = MeterMath.NO_TEMP;
            long ramUsed = 0, ramTotal = 0, stoUsed = 0, stoTotal = 0;
            boolean whole = false;
            // a refresh right after a reading: too little time has passed for a CPU share, the last one stays
            boolean cpuDue = lastAt == 0 || at - lastAt >= MeterPlan.MIN_CPU_MS;
            if (stat != null && cpuDue) {
                try {
                    stat.seek(0);
                    if (MeterMath.cpuTimes(buf, stat.read(buf), times)) {
                        whole = true;
                        cpu = MeterMath.cpuBusy(lastTotal, lastIdle, times[0], times[1]);
                        lastTotal = times[0];
                        lastIdle = times[1];
                    }
                } catch (Throwable ignored) {}
                if (!whole) { close(stat); stat = null; }
            }
            if (!whole && cpuDue) {
                long own = Process.getElapsedCpuTime();
                cpu = MeterMath.ownCpu(lastOwn, own, at - lastAt, cores);
                lastOwn = own;
            }
            if (cpuDue) lastAt = at;
            try {
                am.getMemoryInfo(mi);
                ramTotal = mi.totalMem;
                ramUsed = mi.totalMem - mi.availMem;
                if (ramTotal > 0) ram = MeterMath.share(ramUsed, ramTotal);
            } catch (Throwable ignored) {}
            try {
                if (fs != null) {
                    fs.restat(dataPath);
                    stoTotal = fs.getTotalBytes();
                    stoUsed = stoTotal - fs.getAvailableBytes();
                    if (stoTotal > 0) sto = MeterMath.share(stoUsed, stoTotal);
                }
            } catch (Throwable ignored) {}
            if (zone != null) {
                try {
                    zone.seek(0);
                    temp = MeterMath.temperature(MeterMath.number(buf, zone.read(buf)));
                } catch (Throwable ignored) {}
            }
            synchronized (CcMeters.this) {
                if (cpu >= 0) now.wholeCpu = whole;
                now.cpu = MeterPlan.keep(now.cpu, cpu);
                if (ram >= 0) { now.ramUsed = ramUsed; now.ramTotal = ramTotal; }
                if (sto >= 0) { now.stoUsed = stoUsed; now.stoTotal = stoTotal; }
                now.ram = MeterPlan.keep(now.ram, ram);
                now.sto = MeterPlan.keep(now.sto, sto);
                now.temp = MeterPlan.keepTemp(now.temp, temp);
            }
            onSample.run();
            if (running) {
                h.postDelayed(this, MeterPlan.delay(first));
                first = false;
            }
        }
    }
}
