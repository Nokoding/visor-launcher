package com.nokoding.deck;

import static com.nokoding.deck.LogicTests.check;
import static com.nokoding.deck.LogicTests.section;

/**
 * 2.31 transitions timing: the tables, the wake gate (WAKE PANEL DELAY), the order of a wake and of a sleep. The frame loops
 * below do what NoteView.onDraw does for a wake (gate.ready, then the progress of the run or the fade), on a fake clock.
 */
final class Tests231T {
    private Tests231T() {}

    static void run() {
        tables();
        gate();
        wakePath();
        sleepOrder();
        Tests231TA.run();
    }

    private static void tables() {
        section("2.31 timing tables");
        check(TransitionTiming.WAKE_SECONDS.length == 5 && TransitionTiming.WAKE_NAMES.length == 5 && TransitionTiming.WAKE_SECONDS[0] == 0 && TransitionTiming.WAKE_SECONDS[4] == 4, "WAKE PANEL DELAY has 0, 1, 2, 3 and 4 seconds");
        check(TransitionTiming.wakeDelayMs(TransitionTiming.WAKE_DEFAULT, false) == 2000, "the default wake delay is 2 seconds");
        check(TransitionTiming.wakeDelayMs(0, false) == 0 && TransitionTiming.wakeDelayMs(4, false) == 4000 && TransitionTiming.wakeDelayMs(1, false) == 1000, "every choice maps to its seconds");
        check(TransitionTiming.wakeDelayMs(-1, false) == 2000 && TransitionTiming.wakeDelayMs(9, false) == 2000, "a bad saved value gives the default");
        check(TransitionTiming.wakeDelayMs(4, true) == 0 && TransitionTiming.settleMs(4, true) == 0, "Reduce effects makes the delay and the settle zero");
        check(TransitionTiming.SETTLE_MS.length == 5 && TransitionTiming.SETTLE_NAMES.length == 5 && TransitionTiming.settleMs(TransitionTiming.SETTLE_DEFAULT, false) == 400, "the default sleep settle is 400 ms");
        check(TransitionTiming.settleMs(0, false) == 0 && TransitionTiming.settleMs(4, false) == 1500 && TransitionTiming.settleMs(-3, false) == 400 && TransitionTiming.settleMs(77, false) == 400, "settle choices and bad values");
        boolean up = true;
        for (int i = 1; i < TransitionTiming.SETTLE_MS.length; i++) if (TransitionTiming.SETTLE_MS[i] <= TransitionTiming.SETTLE_MS[i - 1]) up = false;
        for (int i = 1; i < TransitionTiming.WAKE_SECONDS.length; i++) if (TransitionTiming.WAKE_SECONDS[i] <= TransitionTiming.WAKE_SECONDS[i - 1]) up = false;
        check(up, "both lists rise");
        check(TransitionTiming.PREF_WAKE.equals("wakePanelDelay") && TransitionTiming.PREF_SETTLE.equals("sleepSettle"), "the saved keys");
        check(TransitionTiming.holdCeilingMs(0) > SceneFade.HOLD_MAX_MS && TransitionTiming.holdCeilingMs(4000) >= SceneFade.HOLD_MAX_MS + 4000, "the last guard is longer than the screen wait plus the delay");
        // a card that arrives with the wake keeps its scene time: the delay is added
        check(TransitionTiming.cardExtraMs(10_000, 10_000, 2000) == 2700, "a card at the wake start gets the delay and 0.7 s extra");
        check(TransitionTiming.cardExtraMs(11_500, 10_000, 2000) == 1200 && TransitionTiming.cardExtraMs(13_000, 10_000, 2000) == 0, "the extra shrinks and ends");
        check(TransitionTiming.cardExtraMs(10_000, 0, 2000) == 0 && TransitionTiming.cardExtraMs(10_000, 10_000, 0) == 0, "no wake, or no delay, no extra");
    }

    private static void gate() {
        section("2.31 wake gate");
        TransitionTimingGate g = new TransitionTimingGate();
        check(g.ready(0, false) && !g.holding() && g.state == TransitionTimingGate.OFF, "off: nothing waits");
        g.begin(1000, 2000);
        check(g.holding() && !g.ready(1000, false) && g.state == TransitionTimingGate.WAIT_SCREEN, "a wake begins by waiting for the screen");
        check(!g.ready(2500, false) && g.state == TransitionTimingGate.WAIT_SCREEN, "a screen that is off keeps the gate shut");
        check(!g.ready(1300, true) && g.state == TransitionTimingGate.DELAY && g.holding(), "the screen is on, the delay starts");
        check(!g.ready(3299, true) && g.holding(), "1 ms before the delay is over it is still shut");
        check(g.ready(3300, true) && g.state == TransitionTimingGate.READY && !g.holding(), "the delay is over, the gate opens");
        check(g.ready(9999, false), "once open it stays open, even if the screen state flickers");
        // delay 0 is the 2.28 behaviour: open as soon as the screen is on
        g.begin(0, 0);
        check(!g.ready(100, false) && g.ready(200, true), "delay 0: ready the moment the screen is on");
        g.begin(0, 0);
        check(g.ready(0, true), "delay 0 and a screen that is already on: ready at once");
        // the screen never comes on: the 2.23.1 limit, then the delay
        g.begin(5000, 2000);
        check(!g.ready(5000 + SceneFade.HOLD_MAX_MS - 1, false) && g.state == TransitionTimingGate.WAIT_SCREEN, "no screen signal: it waits up to the 2.5 s limit");
        check(!g.ready(5000 + SceneFade.HOLD_MAX_MS, false) && g.state == TransitionTimingGate.DELAY, "...then counts the delay as if the screen came on");
        check(g.ready(5000 + SceneFade.HOLD_MAX_MS + 2000, false), "...and opens after it");
        // a key during the delay ends it
        g.begin(0, 3000);
        g.ready(500, true);
        g.skip(1500);
        check(g.ready(1500, true) && g.state == TransitionTimingGate.READY, "a key during the delay opens the gate at once");
        g.begin(0, 3000);
        g.ready(100, true);
        g.skip(200);
        check(!g.ready(300, true) && g.holding(), "a key in the first 400 ms is ignored (a CEC wake can send one)");
        g.begin(0, 3000);
        g.skip(2000);
        check(!g.ready(2100, false) && g.holding(), "a key before the screen is on does not open the gate by itself");
        check(g.ready(2200, true), "...but the delay is skipped once the screen is on");
        g.begin(0, 3000);
        g.cancel();
        check(g.ready(0, false) && !g.holding(), "cancel drops the wait");
        g.begin(0, 2000);
        check(g.nextCheckMs(0) == TransitionTimingGate.POLL_MS, "waiting for the screen: look again in 100 ms");
        g.ready(1000, true);
        check(g.nextCheckMs(1000) == 1000 && g.nextCheckMs(2500) == 505 && g.nextCheckMs(2999) == 16, "in the delay: look again at most once a second, and about when it ends");
        check(g.remainingMs(1000) == 2000 && g.remainingMs(2500) == 500 && g.remainingMs(3000) == 0, "remaining time");
        g.ready(3000, true);
        check(g.nextCheckMs(3000) == 0 && g.remainingMs(3000) == 0, "open: nothing to wait for");
    }

    /** What NoteView.onDraw does each frame for a wake with a style from the run, at 60 frames a second. */
    private static void wakePath() {
        section("2.31 the wake path, frame by frame");
        long[] delays = {0, 1000, 2000, 3000, 4000};
        for (int s = 0; s < TransitionStyle.CONCRETE; s++) {
            for (long delay : delays) {
                TransitionTimingGate g = new TransitionTimingGate();
                TransitionRun run = new TransitionRun();
                long t0 = 100_000, screenAt = t0 + 300;
                long ms = TransitionStyle.durationMs(s, TransitionStyle.WAKE, false);
                g.begin(t0, delay);
                run.startIn(t0, s, ms, 7L, TransitionTiming.holdCeilingMs(delay));
                long runAt = -1, endAt = -1;
                boolean movedEarly = false;
                for (long t = t0; t < t0 + 12_000; t += 16) {
                    boolean on = t >= screenAt;
                    float p = run.progress(t, g.ready(t, on));
                    if (run.state == TransitionRun.RUN && runAt < 0) runAt = t;
                    if (p > 0f && t < screenAt + delay) movedEarly = true;
                    if (run.state == TransitionRun.IDLE) { endAt = t; break; }
                }
                long want = screenAt + delay;
                String who = TransitionStyle.NAMES[s] + " with " + delay + " ms";
                check(!movedEarly && runAt >= want && runAt < want + 32, who + ": it holds until the screen plus the delay, then runs");
                check(endAt >= want + ms && endAt <= want + ms + 40, who + ": it ends one duration after the gate opens (" + (endAt - want) + " vs " + ms + ")");
            }
        }
        // the fade (SceneFade) is held by the same gate: alpha stays 1 during the delay
        for (long delay : delays) {
            TransitionTimingGate g = new TransitionTimingGate();
            SceneFade f = new SceneFade();
            long t0 = 50_000, screenAt = t0 + 250;
            g.begin(t0, delay);
            f.startIn(t0, false, TransitionTiming.holdCeilingMs(delay));
            boolean solidBlack = true;
            long clearAt = -1;
            for (long t = t0; t < t0 + 12_000; t += 16) {
                float a = f.alpha(t, g.ready(t, t >= screenAt));
                if (t < screenAt + delay && a < 1f) solidBlack = false;
                if (a <= 0f && clearAt < 0) { clearAt = t; break; }
            }
            check(solidBlack, "FADE with " + delay + " ms: fully black until the delay is over");
            check(clearAt >= screenAt + delay + SceneFade.IN_MS && clearAt <= screenAt + delay + SceneFade.IN_MS + 40, "FADE with " + delay + " ms: clear one fade after the gate opens");
        }
        // the old 2.5 s guard inside TransitionRun and SceneFade must not end a long delay early
        TransitionRun r = new TransitionRun();
        r.startIn(0, TransitionStyle.CRT, 700, 1, TransitionTiming.holdCeilingMs(4000));
        check(r.progress(2600, false) == 0f && r.hold(), "the run's own guard is longer than a 4 s delay: still black at 2.6 s");
        r.startIn(0, TransitionStyle.CRT, 700, 1);
        r.progress(2500, false);
        check(r.state == TransitionRun.RUN, "the 2.28 call still has its 2.5 s guard");
        SceneFade f2 = new SceneFade();
        f2.startIn(0, false, TransitionTiming.holdCeilingMs(4000));
        check(f2.alpha(2600, false) == 1f && f2.hold(), "the fade's own guard is longer than a 4 s delay too");
        f2.startIn(0, false);
        f2.alpha(2500, false);
        check(f2.state == SceneFade.IN && !f2.hold(), "the 2.23.1 call still has its guard");
        // Reduce effects: no black layer, the gate is off
        SceneFade rf = new SceneFade();
        rf.startIn(0, true, TransitionTiming.holdCeilingMs(0));
        check(rf.state == SceneFade.IDLE && !rf.hold(), "Reduce effects: no hold at all");
        // a key during the delay: the transition starts at once and still finishes
        TransitionTimingGate gk = new TransitionTimingGate();
        TransitionRun rk = new TransitionRun();
        gk.begin(0, 4000);
        rk.startIn(0, TransitionStyle.GLITCH, 650, 3, TransitionTiming.holdCeilingMs(4000));
        rk.progress(1000, gk.ready(1000, true));
        check(rk.hold(), "a key test: still holding at 1 s");
        gk.skip(1200);
        float pk = rk.progress(1216, gk.ready(1216, true));
        check(rk.state == TransitionRun.RUN && pk == 0f, "a key at 1.2 s starts the transition now");
        rk.progress(1216 + 700, gk.ready(1216 + 700, true));
        check(rk.state == TransitionRun.IDLE, "and it ends normally");
    }

    private static void sleepOrder() {
        section("2.31 the sleep order: transition, settle, lock");
        for (int s = 0; s < TransitionStyle.CONCRETE; s++) {
            long ms = TransitionStyle.durationMs(s, TransitionStyle.SLEEP, false);
            long lock = TransitionTiming.lockAfterMs(ms, TransitionTiming.settleMs(TransitionTiming.SETTLE_DEFAULT, false));
            check(lock == ms + TransitionTiming.OUT_MARGIN_MS + 400 && lock > ms, TransitionStyle.NAMES[s] + ": the lock comes after the transition ended and after the settle");
            check(TransitionTiming.lockAfterMs(ms, 0) == ms + TransitionTiming.OUT_MARGIN_MS, TransitionStyle.NAMES[s] + ": settle 0 keeps the 2.28 timing");
        }
        check(TransitionTiming.lockAfterMs(0, 0) == TransitionTiming.OUT_MARGIN_MS, "Reduce effects: the lock runs 40 ms after the request, as before");
        check(TransitionTiming.lockAfterMs(-5, -5) == TransitionTiming.OUT_MARGIN_MS, "negative input is safe");
        // the fade out of SceneFade is done well before the lock
        SceneFade o = new SceneFade();
        o.startOut(1000, false);
        long lock = 1000 + TransitionTiming.lockAfterMs(SceneFade.outWaitMs(false), 400);
        check(o.outDone(1000 + SceneFade.OUT_MS) && lock - (1000 + SceneFade.OUT_MS) == 440, "FADE out: black for 440 ms (margin plus settle) before the lock");
    }
}
