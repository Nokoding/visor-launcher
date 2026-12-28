package com.nokoding.deck;

import static com.nokoding.deck.LogicTests.check;
import static com.nokoding.deck.LogicTests.section;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

/**
 * 2.32 stage 1: the screensaver exit (DreamExitPlan, DreamExitRun, DreamHandoff, HomeFadeRun), with a fake clock, and source guards for the
 * wiring in DeckDream, DreamRoot and HomeActivity. How it looks on the TV, and what Android 14 does with the dream window, is not run here.
 */
final class Tests232A {
    private Tests232A() {}

    static void run() {
        plan();
        exitRun();
        handoff();
        homeFade();
        guards();
    }

    static String rd(File f) throws Exception {
        return new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
    }

    static String body(String all, String head) {
        int at = all.indexOf(head);
        if (at < 0) return "";
        int end = all.indexOf("\n    }\n", at);
        return end < 0 ? all.substring(at) : all.substring(at, end);
    }

    private static void plan() {
        section("2.32 dream exit: the plan");
        boolean short1 = true;
        for (int s = 0; s < TransitionStyle.CONCRETE; s++) {
            long ms = DreamExitPlan.durationMs(s, false);
            if (ms < 250 || ms > 800) short1 = false;
            if (DreamExitPlan.durationMs(s, true) != 0) short1 = false;
        }
        check(short1, "every style runs 250 to 800 ms, and 0 with Reduce effects");
        check(DreamExitPlan.durationMs(0, false) == 350, "FADE leaves in 350 ms");
        check(DreamExitPlan.durationMs(-1, false) == 0 && DreamExitPlan.durationMs(5, false) == 0 && DreamExitPlan.durationMs(99, false) == 0, "an unknown style, and RANDOM unresolved, give 0");
        check(DreamExitPlan.timerMs(350) == 390 && DreamExitPlan.guardMs(350) == 850, "the wake timer is 40 ms after the exit, the hard limit 500 ms after");
        check(DreamExitPlan.timerMs(-5) == 40, "a bad duration does not give a negative timer");
        check(DreamExitPlan.homeFadeMs(false) == 300 && DreamExitPlan.homeFadeMs(true) == 0, "home fades in over 300 ms, instant with Reduce effects");
        check(DreamExitPlan.homeAlpha(0, false) == 0f && DreamExitPlan.homeAlpha(300, false) == 1f && DreamExitPlan.homeAlpha(9999, false) == 1f && DreamExitPlan.homeAlpha(10, true) == 1f, "the home alpha runs 0 to 1");
        float prev = -1;
        boolean mono = true;
        for (long t = 0; t <= 300; t += 10) { float a = DreamExitPlan.homeAlpha(t, false); if (a < prev) mono = false; prev = a; }
        check(mono, "the home alpha only rises");
        // TRANSITION OUT semantics (2.28): the exit leaves to black, like sleep. SAME AS WAKE follows TRANSITION.
        check(DreamExitPlan.choice(TransitionStyle.CRT, 0) == TransitionStyle.CRT, "TRANSITION OUT on SAME AS WAKE follows TRANSITION");
        check(DreamExitPlan.choice(TransitionStyle.CRT, 1) == TransitionStyle.FADE, "TRANSITION OUT FADE wins over TRANSITION CRT");
        check(DreamExitPlan.choice(TransitionStyle.FADE, 6) == TransitionStyle.RANDOM, "TRANSITION OUT RANDOM gives RANDOM");
        check(DreamExitPlan.choice(77, -3) == TransitionStyle.FADE, "bad saved values give FADE");
        check(DreamExitPlan.fresh(true, 0) && !DreamExitPlan.fresh(true, 1) && !DreamExitPlan.fresh(false, 0), "a fresh press is a key down that is not a repeat");
        check(TransitionStyle.toBlack(TransitionStyle.SLEEP), "the exit surround is black (it uses the SLEEP kind)");
    }

    private static void exitRun() {
        section("2.32 dream exit: the run");
        DreamExitRun x = new DreamExitRun();
        check(!x.active() && !x.running() && !x.done(), "idle at the start");
        check(x.begin(1000, TransitionStyle.FADE, 350, 7), "the first wake event starts it");
        check(x.running() && x.active() && x.startedAt() == 1000 && x.durationMs() == 350, "it runs");
        check(!x.begin(1100, TransitionStyle.CRT, 450, 8), "a second begin does nothing");
        check(x.progress(1000) == 0f && x.progress(1350) == 1f, "progress 0 at the start, 1 at the end");
        check(!x.due(1349) && x.due(1350), "due after the duration");
        check(!x.hardLimit(1849) && x.hardLimit(1850), "the hard limit is 500 ms after that");
        check(!x.pressFinishes(1050, true), "a fresh press in the first 120 ms is the same press");
        check(!x.pressFinishes(1200, false), "a key release, a repeat or a stick push does not finish it");
        check(x.pressFinishes(1200, true), "a fresh press after the guard finishes it at once");
        check(x.finish(1200) && x.done() && !x.running() && x.active(), "finishing leaves it done and still drawing black");
        check(x.progress(1200) == 1f && x.progress(5000) == 1f, "after the finish the picture is black");
        check(x.run.ended(), "the transition is in its end state, so the draw is black");
        check(!x.finish(1300) && !x.due(9999) && !x.hardLimit(9999) && !x.pressFinishes(9999, true), "finishing twice does nothing, nothing fires after it");
        x.reset();
        check(!x.active() && x.begin(5000, TransitionStyle.MATRIX, 700, 1), "reset allows a new exit (a new dream)");
        // all five styles run to the end and stay there
        boolean all = true;
        for (int s = 0; s < TransitionStyle.CONCRETE; s++) {
            DreamExitRun r = new DreamExitRun();
            long d = DreamExitPlan.durationMs(s, false);
            r.begin(0, s, d, s * 31L);
            float p = 0, last = -1;
            boolean ok = true;
            for (long t = 0; t <= d + 100; t += 16) { p = r.progress(t); if (p < last) ok = false; last = p; }
            if (!ok || p != 1f || !r.run.ended()) all = false;
        }
        check(all, "every style goes from 0 to 1 and ends in the end state");
        // an exit that nobody drew (no frames) still ends by time
        DreamExitRun t = new DreamExitRun();
        t.begin(0, TransitionStyle.GLITCH, 400, 3);
        check(t.due(440) && t.hardLimit(900), "no frames needed: the clock alone says when it is over");
    }

    private static void handoff() {
        section("2.32 dream exit: the handoff to home");
        DreamHandoff.clear();
        check(!DreamHandoff.claim(100), "no mark, no claim");
        DreamHandoff.mark(1000);
        check(DreamHandoff.pending() && DreamHandoff.claim(1500) && !DreamHandoff.pending(), "a mark is claimed once");
        check(!DreamHandoff.claim(1600), "the second claim is false");
        DreamHandoff.mark(1000);
        check(DreamHandoff.claim(1000 + DreamExitPlan.HANDOFF_WINDOW_MS), "a claim at the end of the window works");
        DreamHandoff.mark(1000);
        check(!DreamHandoff.claim(1001 + DreamExitPlan.HANDOFF_WINDOW_MS), "a stale mark (another app came to the front) is not used");
        check(!DreamHandoff.pending(), "a stale mark is dropped when it is looked at");
        DreamHandoff.mark(5000);
        check(!DreamHandoff.claim(4000), "a clock that went back does not claim");
        DreamHandoff.mark(1);
        DreamHandoff.clear();
        check(!DreamHandoff.claim(2), "clear drops the mark");
    }

    private static void homeFade() {
        section("2.32 dream exit: home fades in");
        HomeFadeRun f = new HomeFadeRun();
        check(!f.active() && f.alpha(0) == 1f, "off: home is fully there");
        check(!f.begin(0, true) && !f.active(), "Reduce effects never starts it");
        check(f.begin(1000, false) && f.active() && f.waiting(), "it waits for the window focus");
        check(f.alpha(1100) == 0f && f.alpha(1600) == 0f, "black while it waits");
        f.focus(1650);
        check(f.active() && !f.waiting() && f.alpha(1650) == 0f, "the focus starts the fade");
        float mid = f.alpha(1800);
        check(mid > 0f && mid < 1f, "half way it is between black and home");
        check(f.alpha(1650 + 300) == 1f && !f.active(), "after 300 ms home is fully there and it is off");
        // no focus event ever comes: it starts after the wait
        f.begin(0, false);
        check(f.alpha(699) == 0f && f.waiting(), "still waiting at 699 ms");
        check(f.alpha(700) == 0f && !f.waiting() && f.active(), "after 700 ms it starts without a focus event");
        check(f.alpha(1000) == 1f && !f.active(), "and it ends 300 ms later");
        // hard limit
        f.begin(0, false);
        check(f.alpha(DreamExitPlan.HOME_HARD_MS) == 1f && !f.active(), "the hard limit ends it whatever happens");
        // a key
        f.begin(0, false);
        f.focus(10);
        f.finish();
        check(!f.active() && f.alpha(20) == 1f, "a key finishes it at once");
        f.focus(50);
        check(!f.active(), "a focus event after the finish does nothing");
    }

    private static void guards() {
        String dir = System.getProperty("deck.src");
        if (dir == null) return;
        try {
            File src = new File(dir);
            String dream = rd(new File(src, "DeckDream.java")), root = rd(new File(src, "DreamRoot.java")), home = rd(new File(src, "HomeActivity.java"));
            section("2.32 guard: the screensaver exit wiring");
            String k = body(dream, "public boolean dispatchKeyEvent(KeyEvent e)");
            check(k.contains("r.requestWake(") && !k.contains("wakeUp()") && k.contains("return true;"), "a key plays the exit, never calls wakeUp itself, and is consumed");
            check(dream.contains("@Override public void wake() { wakeUp(); }"), "the real wakeUp is only called when the exit is over");
            check(body(dream, "public boolean dispatchTouchEvent").contains("r.requestWake(") && body(dream, "public boolean dispatchGenericMotionEvent").contains("r.requestWake(false)"), "touch and motion take the same path, a motion is never fresh");
            check(k.contains("DreamExitPlan.fresh(") && k.contains("r.leaving()"), "a release or a repeat is not a fresh press, and cards do not take keys while it leaves");
            String rw = body(root, "void requestWake(boolean fresh)");
            check(rw.contains("host.wake()") && rw.contains("exit.pressFinishes(now, fresh)") && rw.contains("exitTimer") && rw.contains("exitGuard") && rw.contains("DreamExitPlan.durationMs(st, r)"), "requestWake: Reduce effects wakes at once, a fresh press finishes, a timer and a guard end it");
            check(rw.contains("TransitionStyle.PICKER.next(DreamExitPlan.choice(") && rw.contains("TransitionStyle.PREF_OUT"), "the style comes from TRANSITION and TRANSITION OUT");
            String fe = body(root, "private void finishExit()");
            check(fe.indexOf("DreamHandoff.mark(now)") > 0 && fe.indexOf("DreamHandoff.mark(now)") < fe.indexOf("host.wake()") && fe.contains("if (!preview)"), "the mark is set before wakeUp, and the preview leaves none");
            check(root.contains("protected void dispatchDraw(Canvas c)") && root.contains("xdraw.draw(c, getWidth(), getHeight(), now, exit.run, p, false, xContent)"), "the dream draws its own children through the transition");
            check(body(root, "void stop()").contains("exit.reset()") && body(root, "void start()").contains("exit.reset()"), "start and stop reset the exit");
            check(home.contains("DreamHandoff.claim(nowMs)") && home.contains("homeFade.begin(SystemClock.uptimeMillis(), prefs.getBoolean(\"reduce\", false))"), "home claims the mark and honours Reduce effects");
            check(home.contains("if (homeFade.active()) finishHomeFade();") && home.contains("e.getAction() == KeyEvent.ACTION_DOWN && e.getRepeatCount() == 0) {\n            if (homeFade.active())") && body(home, "protected void onPause()").contains("finishHomeFade()"), "a fresh key press (not its release) and a pause finish the fade in");
            check(home.contains("preview.requestWake(") && !home.contains("if (preview.wakeKey(e)) stopPreview(true)"), "the preview plays the exit before it ends");
            check(home.contains("dr.preview = true;"), "the preview does not leave a handoff mark");
        } catch (Exception e) {
            check(false, "2.32 guards: " + e);
        }
    }
}
