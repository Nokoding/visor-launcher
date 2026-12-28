package com.nokoding.deck;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.widget.Toast;

import java.util.List;

/**
 * 2.28 ADB LAB, START PAIRING: the Android half of AdbPairFlow. It gives the flow its Env (the overlay service, the
 * GRANT MYSELF write, AUTO READ, the Wireless debugging intents), ticks it every half second on the main thread, tells
 * the user with a toast whatever the flow says, and writes every step to the lab log. It keeps ticking when the Deck
 * screen goes away behind Settings, because it runs on the main looper and holds only the application context.
 * Not run on a TV. The decisions are AdbPairFlow's and are unit tested. 2.30: when a real adb client is plugged in, the
 * runner also drives AdbPairTail, which reports step 5 (pair) and step 6 (connect) after the dialog was seen.
 */
final class AdbPairRunner {
    private AdbPairRunner() {}

    private static final Handler h = new Handler(Looper.getMainLooper());
    private static java.lang.ref.WeakReference<Context> appRef = new java.lang.ref.WeakReference<>(null);
    private static int logged = -1;
    private static List<String> prevLines = new java.util.ArrayList<>();

    /** Called on the main thread when a step changed, so an open ADB LAB screen can redraw. May be null. */
    static volatile Runnable onChange;

    private static Context app() { return appRef.get(); }

    private static final AdbPairFlow.Env env = new AdbPairFlow.Env() {
        @Override public boolean serviceRunning() { return PsService.live != null; }

        @Override public boolean holdsPermission() { Context c = app(); return c != null && SelfGrantRunner.holds(c); }

        @Override public String grantService() {
            Context c = app();
            if (c == null) return "NO CONTEXT";
            SelfGrant.Report r = SelfGrantRunner.grant(c, false, true);
            AdbLabRunner.note("START PAIRING: GRANT SERVICE: " + r.summary);
            for (String l : r.lines) AdbLabRunner.note("START PAIRING: " + l);
            if (r.needsPermission || r.refused || !r.serviceListed) return r.lines.isEmpty() ? r.summary : r.lines.get(r.lines.size() - 1);
            return null;
        }

        @Override public boolean armAutoRead() {
            Context c = app();
            return c != null && AdbLabRunner.arm(c, true, true);
        }

        @Override public String openWireless() {
            Context c = app();
            return c == null ? null : AdbLabRunner.openWirelessDebugging(c);
        }

        @Override public boolean dialogSeen() { return AdbLabRunner.pairingSeen(); }

        @Override public boolean keypadShowing() { return AdbLabRunner.keypadShowing(); }
    };

    static final AdbPairFlow flow = new AdbPairFlow(env);

    /** 2.30: the second half. When a real adb client is plugged in, it pairs and connects once the code and the ports are read. */
    private static final AdbPairTail.Env tailEnv = new AdbPairTail.Env() {
        @Override public boolean clientReady() { return AdbBridges.get().available(); }

        @Override public int pairState() { return AdbLabRunner.pairState; }

        @Override public String pairText() { return AdbLabRunner.pairResult; }

        @Override public int connectState() { return AdbLabRunner.connectState; }

        @Override public String connectText() { return AdbLabRunner.connectResult; }

        @Override public boolean connectPortKnown() { return AdbDialogParse.validPort(AdbLabRunner.connectPortNow()); }

        @Override public void startConnect() { AdbLabRunner.runConnect(); }
    };

    static final AdbPairTail tail = new AdbPairTail(tailEnv);
    private static boolean tailBegun;

    private static final Runnable tick = new Runnable() {
        @Override public void run() {
            try {
                long now = SystemClock.uptimeMillis();
                flow.tick(now);
                stepTail(now);
                report();
            } catch (Throwable t) {
                AdbLabRunner.note("START PAIRING ERROR: " + t.getClass().getSimpleName());
            }
            if (flow.active() || tail.active()) h.postDelayed(this, AdbPairFlow.POLL_MS);
        }
    };

    /** 2.30: once the dialog is seen (the flow is FINISHED) the tail starts, if a client is plugged in. */
    private static void stepTail(long now) {
        if (flow.phase() == AdbPairFlow.FINISHED && !tailBegun) {
            tailBegun = true;
            if (tail.begin(now)) AdbLabRunner.note("START PAIRING: THE ADB CLIENT TAKES OVER FOR STEPS 5 AND 6");
        }
        if (tail.active()) tail.tick(now);
    }

    /** Starts the chain. Safe to press again: it starts over. */
    static void start(Context c) {
        appRef = new java.lang.ref.WeakReference<>(c.getApplicationContext());
        AdbLabRunner.ensureBridge(c);
        h.removeCallbacks(tick);
        logged = -1;
        prevLines = new java.util.ArrayList<>();
        tail.reset();
        tailBegun = false;
        AdbLabRunner.resetClientSteps();
        AdbLabRunner.note("START PAIRING PRESSED");
        try {
            long now = SystemClock.uptimeMillis();
            flow.start(now);
            stepTail(now);
            report();
        } catch (Throwable t) {
            AdbLabRunner.note("START PAIRING ERROR: " + t.getClass().getSimpleName());
        }
        if (flow.active() || tail.active()) h.postDelayed(tick, AdbPairFlow.POLL_MS);
    }

    /** All the step lines for the screen: the four of the flow, then the two of the tail once it runs. */
    static List<String> lines() {
        List<String> out = new java.util.ArrayList<>(flow.lines());
        out.addAll(tail.lines());
        return out;
    }

    /** Logs each change once, toasts what the flow wants said, and pings the screen. */
    private static void report() {
        int sum = flow.changes() + tail.changes();
        if (sum != logged) {
            logged = sum;
            List<String> lines = lines();
            for (int i = 0; i < lines.size(); i++) {
                if (i >= prevLines.size() || !prevLines.get(i).equals(lines.get(i))) AdbLabRunner.note("START PAIRING " + lines.get(i));
            }
            prevLines = lines;
            Runnable r = onChange;
            if (r != null) { try { r.run(); } catch (Throwable ignored) {} }
        }
        for (String say : flow.drain()) toast(say);
        for (String say : tail.drain()) toast(say);
    }

    /** The short line for the Setup row. */
    static String summary() {
        if (flow.phase() == AdbPairFlow.IDLE) return "ONE BUTTON DOES IT ALL";
        if (flow.phase() == AdbPairFlow.FINISHED && tail.shown()) return tail.phaseText();
        return flow.phaseText();
    }

    private static void toast(String s) {
        try { Context ac = app(); if (ac != null) Toast.makeText(ac, s, Toast.LENGTH_LONG).show(); } catch (Throwable ignored) {}
    }
}
