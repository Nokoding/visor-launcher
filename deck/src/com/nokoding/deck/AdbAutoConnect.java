package com.nokoding.deck;

import android.content.Context;
import android.os.Looper;
import android.os.SystemClock;

/**
 * 2.36: the Android half of AdbReconnect. Runs on a worker thread only, never blocks the main thread, and writes the
 * outcome to the ADB LAB log. Not run on a TV.
 */
final class AdbAutoConnect {
    private AdbAutoConnect() {}

    private static long failedAt;
    private static boolean startTried;

    /** True when Deck has paired before, so a reconnect can be tried. Cheap, safe on the main thread. */
    static boolean paired(Context c) {
        try {
            AdbLabRunner.ensureBridge(c);
            AdbBridge b = AdbBridges.get();
            return AdbReconnect.paired(b.available(), b.hasKey(), b.savedConnection());
        } catch (Throwable t) {
            return false;
        }
    }

    /** True when the client is connected, after a reconnect if one was needed and possible. Call off the main thread. */
    static synchronized boolean ensure(Context c) {
        try {
            AdbLabRunner.ensureBridge(c);
            final AdbBridge b = AdbBridges.get();
            if (b.connected()) return true;
            if (Looper.myLooper() == Looper.getMainLooper() || !paired(c)) return false;
            long now = SystemClock.elapsedRealtime();
            if (!AdbReconnect.cooledDown(failedAt, now)) return false;
            boolean ok = AdbReconnect.run(b.savedConnection(), NoteNet.address(c), AdbBridges::connect, SystemClock::sleep, AdbLabRunner::note);
            failedAt = ok ? 0 : SystemClock.elapsedRealtime();
            return ok;
        } catch (Throwable t) {
            AdbLabRunner.note("ADB RECONNECT: FAILED, " + t.getClass().getSimpleName());
            return false;
        }
    }

    /** 2.47: the user pressed CONNECT, so the wait after a failed try does not apply. Call off the main thread. */
    static synchronized boolean retry(Context c) {
        failedAt = 0;
        return ensure(c);
    }

    /** Once per process, when Deck starts. */
    static synchronized void onStart(Context c) {
        if (startTried || c == null) return;
        startTried = true;
        final Context app = c.getApplicationContext();
        if (!paired(app)) return;
        Thread t = new Thread(() -> {
            ensure(app);
            PointerDoor pointer = PointerDoors.get();   // 2.62: the on-screen keyboard setting, if a crash left it changed
            if (pointer != null) pointer.recover(app);
        }, "deck-adb-reconnect");
        t.setDaemon(true);
        t.start();
    }
}
