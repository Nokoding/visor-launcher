package com.nokoding.deck;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.widget.Toast;

/**
 * 2.30 SETUP MYSELF, the Android half: runs AdbSetupRun on a worker thread with the bridge's shell, writes every line
 * to the lab log and tells the open screen when a line changed. Nothing runs unless the bridge is a real client and
 * is connected. The decisions (what to read, what to set, what counts as done) are AdbSetupRun's and are unit tested.
 * Not run on a TV.
 */
final class AdbSetupRunner {
    private AdbSetupRunner() {}

    static final AdbSetupRun run = new AdbSetupRun(AdbSetupList.ITEMS);

    /** Called on the main thread when an item changed, so an open screen can redraw. May be null. */
    static volatile Runnable onChange;

    private static final Handler h = new Handler(Looper.getMainLooper());

    /** What the SETUP MYSELF row says. */
    static String summary(AdbBridge b) {
        if (!b.available()) return AdbResult.NEEDS_CLIENT;
        if (run.phase() == AdbSetupRun.IDLE) return b.connected() ? "CONNECTED. READY TO RUN" : "NOT CONNECTED YET";
        return run.summary();
    }

    /** The ADB CONNECTION row. */
    static String connection(AdbBridge b) {
        if (!b.available()) return AdbResult.NEEDS_CLIENT;
        if (b.connected()) return "CONNECTED TO " + b.where();
        String saved = b.savedConnection();
        return saved.isEmpty() ? "NOT CONNECTED. PRESS CONNECT IN ADB LAB" : "NOT CONNECTED. LAST WORKED: " + saved;
    }

    /** 2.47: what Deck's own two entries answered after the last SETUP MYSELF. Empty when only the list ran. */
    static volatile String grantNote = "";

    /** Starts the list alone. Returns a plain reason when it cannot start, else null. */
    static String start(Context c) { return start(c, false); }

    /** 2.47: with grantAfter, also switches on Deck's notification access and overlay service once the list is done. */
    static String start(Context c, final boolean grantAfter) {
        AdbLabRunner.ensureBridge(c);
        final AdbBridge b = AdbBridges.get();
        if (!b.available()) return AdbResult.NEEDS_CLIENT;
        if (!b.connected()) return "NOT CONNECTED. PRESS CONNECT IN ADB LAB FIRST";
        if (run.running()) return "ALREADY RUNNING";
        grantNote = "";
        final Context app = c.getApplicationContext();
        AdbLabRunner.note("SETUP MYSELF: RUNNING THE LIST OF " + AdbSetupList.size() + " LINES ON THIS TV");
        Thread t = new Thread(() -> {
            AdbSetupRun.Shell sh = cmd -> AdbSetupRun.fromResult(AdbBridges.shell(cmd));
            AdbSetupRun.Log log = line -> {
                AdbLabRunner.note("SETUP: " + line);
                if (line.startsWith("  ->") || line.startsWith("!")) changed();
            };
            run.run(sh, false, log);
            AdbLabRunner.note("SETUP MYSELF: " + run.summary());
            h.post(() -> {
                if (grantAfter && SelfGrantRunner.holds(app)) {
                    grantNote = SelfGrantRunner.grant(app, true, true).summary;
                    AdbLabRunner.note("SETUP MYSELF: " + grantNote);
                }
                try { Toast.makeText(app, "Setup: " + run.summary(), Toast.LENGTH_LONG).show(); } catch (Throwable ignored) { /* no toast */ }
                changedNow();
            });
        }, "deck-setup-myself");
        t.setDaemon(true);
        t.start();
        changed();
        return null;
    }

    private static void changed() { h.post(AdbSetupRunner::changedNow); }

    private static void changedNow() {
        Runnable r = onChange;
        if (r != null) { try { r.run(); } catch (Throwable ignored) { /* screen gone */ } }
    }

    /** TAKE BACK: drops the connection, deletes the key and the saved connection, and forgets the last run. */
    static String takeBack(Context c) {
        AdbLabRunner.ensureBridge(c);
        AdbResult r = AdbBridges.forget();
        AdbLabRunner.resetClientSteps();
        AdbLabRunner.pairResult = "NOT TRIED";
        AdbLabRunner.connectResult = "NOT TRIED";
        AdbLabRunner.note("TAKE BACK: " + r.line());
        return r.line();
    }
}
