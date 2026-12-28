package com.nokoding.deck;

import android.content.Context;
import android.os.Handler;
import android.os.PowerManager;
import android.os.SystemClock;

import java.util.TimeZone;

/**
 * 2.29: the wake request of a note, with a check. It does what Deck did before (a SCREEN_BRIGHT wake lock with ACQUIRE_CAUSES_WAKEUP,
 * named deck:note, which needs the TURN_SCREEN_ON appop on Android 14), and adds:
 *  - a partial wake lock for the wait, so the CPU cannot go back to sleep before the check runs,
 *  - a check after WakeVerify.CHECK_MS: is the box interactive and the display not off,
 *  - one retry with the stronger path: a fresh FULL wake lock that causes a wake up, plus FLAG_TURN_SCREEN_ON on the note overlay
 *    window for a moment (the window route is a different way into the power manager than the wake lock),
 *  - lines in the LINK LOG: the screen before and after, the appop, the power state and the outcome, and the adb advice when it failed.
 * An ordinary app cannot call PowerManager.wakeUp (it needs DEVICE_POWER, a signature permission), so that path is not tried.
 * The retry and the window flag have not run on a TV. They are the hypothesis, the check and the log are the sure part.
 */
final class WakeVerifyRun {
    interface Host {
        /** Ask the overlay window to carry FLAG_TURN_SCREEN_ON (true) or drop it (false). */
        void pokeOverlay(boolean on);
        /** The wake is settled: the line for the screen, and whether the box is awake now. */
        void settled(String outcome, boolean awake);
    }

    private final Context app;
    private final Handler h;
    private final PowerManager pm;
    private final Host host;
    private PowerManager.WakeLock cpu, bright, strong;
    private boolean running, wasAwake;
    private int attempt;
    private long startedAt, holdMs;

    WakeVerifyRun(Context c, Handler h, Host host) {
        this.app = c;
        this.h = h;
        this.host = host;
        PowerManager p = null;
        try { p = (PowerManager) c.getSystemService(Context.POWER_SERVICE); } catch (Throwable ignored) {}
        pm = p;
    }

    private boolean interactive() {
        try { return pm == null || pm.isInteractive(); } catch (Throwable t) { return true; }
    }

    private boolean awakeNow() { return WakeVerify.awake(interactive(), LinkPower.displayState(app)); }

    private String screenText() { return LinkLogFmt.screen(interactive(), LinkPower.displayState(app)); }

    /**
     * Wakes the screen and keeps it up for holdMs. Checks the result when the screen was off. Main thread.
     * @param why a few words for the log, for example NOTE or WAKE TEST
     */
    void wake(long holdMs, String why) {
        this.holdMs = holdMs;
        if (running) { takeBright(holdMs); return; }   // a second note while a check runs only keeps the screen longer
        long now = SystemClock.elapsedRealtime();
        boolean awake = awakeNow();
        wasAwake = awake;
        attempt = 1;
        startedAt = now;
        LinkLog log = LinkLog.get(app);
        log.add(LinkLogFmt.K_WAKE, "WAKE REQUEST (" + LinkLogRing.clean(why) + "). SCREEN BEFORE: " + screenText() + ".  TURN_SCREEN_ON APPOP " + LinkPower.turnScreenOnAppop(app));
        if (!awake) log.add(LinkLogFmt.K_POWER, "BEFORE THE WAKE  " + LinkPower.line(app, -1));
        takeCpu(holdMs);
        takeBright(holdMs);
        if (awake) { settle(true); return; }
        running = true;
        h.postDelayed(check, WakeVerify.CHECK_MS);
    }

    /** Keeps the screen up for holdMs without a check (a new note arrived while the scene fades out). */
    void hold(long holdMs) { takeBright(holdMs); }

    /** Lets go of the screen locks. The cpu lock ends by itself. */
    void release() {
        try { if (bright != null && bright.isHeld()) bright.release(); } catch (Throwable ignored) {}
        try { if (strong != null && strong.isHeld()) strong.release(); } catch (Throwable ignored) {}
    }

    /** Everything is going away. */
    void shutdown() {
        h.removeCallbacks(check);
        h.removeCallbacks(unpoke);
        release();
        try { if (cpu != null && cpu.isHeld()) cpu.release(); } catch (Throwable ignored) {}
        running = false;
    }

    private void unpokeNow() { host.pokeOverlay(false); }

    private final Runnable unpoke = this::unpokeNow;

    private final Runnable check = new Runnable() {
        @Override public void run() {
            try { checkNow(); } catch (Throwable t) { running = false; LinkLog.get(app).add(LinkLogFmt.K_WAKE, "WAKE CHECK ERROR " + t.getClass().getSimpleName()); }
        }
    };

    private void checkNow() {
        boolean awake = awakeNow();
        LinkLog.get(app).add(LinkLogFmt.K_WAKE, "CHECK AFTER TRY " + attempt + " (" + WakeVerify.pathName(WakeVerify.pathFor(attempt)) + "): " + screenText());
        int d = WakeVerify.next(attempt, awake);
        if (d == WakeVerify.RETRY) {
            attempt++;
            takeStrong(holdMs);
            host.pokeOverlay(true);
            h.removeCallbacks(unpoke);
            h.postDelayed(unpoke, 2500);
            h.postDelayed(check, WakeVerify.CHECK_MS);
            return;
        }
        settle(d == WakeVerify.DONE_OK);
    }

    private void settle(boolean awake) {
        running = false;
        long took = SystemClock.elapsedRealtime() - startedAt;
        String outcome = WakeVerify.outcome(wasAwake, attempt, awake, took);
        String line = outcome;
        if (!awake && !wasAwake) line += ".  " + WakeVerify.advice(LinkPower.turnScreenOnAppop(app), LinkPower.lowPowerStandby(app));
        LinkLog.get(app).add(LinkLogFmt.K_WAKE, line);
        if (!awake && !wasAwake) LinkLog.get(app).add(LinkLogFmt.K_POWER, "AFTER THE FAILED WAKE  " + LinkPower.line(app, -1));
        long now = System.currentTimeMillis();
        host.settled(LinkLogFmt.stamp(now, TimeZone.getDefault().getOffset(now)) + "  " + outcome + ".  SCREEN NOW: " + screenText(), awake);
    }

    // ------------------------------------------------------------------ the locks

    @SuppressWarnings("deprecation")
    private void takeBright(long ms) {
        try {
            if (pm == null) return;
            if (bright == null) {
                bright = pm.newWakeLock(PowerManager.SCREEN_BRIGHT_WAKE_LOCK | PowerManager.ACQUIRE_CAUSES_WAKEUP, "deck:note");
                bright.setReferenceCounted(false);
            }
            bright.acquire(ms);
        } catch (Throwable ignored) {}
    }

    /** The stronger try: a fresh FULL wake lock (the screen and the keyboard light) that causes a wake up. */
    @SuppressWarnings("deprecation")
    private void takeStrong(long ms) {
        try {
            if (pm == null) return;
            if (strong == null) {
                strong = pm.newWakeLock(PowerManager.FULL_WAKE_LOCK | PowerManager.ACQUIRE_CAUSES_WAKEUP, "deck:wake2");
                strong.setReferenceCounted(false);
            }
            if (strong.isHeld()) strong.release();   // a new acquire is a new wake up request
            strong.acquire(ms);
        } catch (Throwable ignored) {}
    }

    /** The CPU stays awake for the wait, so the box cannot suspend between the request and the check. */
    @SuppressWarnings("deprecation")
    private void takeCpu(long ms) {
        try {
            if (pm == null) return;
            if (cpu == null) { cpu = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "deck:wake"); cpu.setReferenceCounted(false); }
            cpu.acquire(ms + 12_000);
        } catch (Throwable ignored) {}
    }
}
