package com.nokoding.deck;

import static com.nokoding.deck.LogicTests.check;
import static com.nokoding.deck.LogicTests.section;

/**
 * 2.33 stage 2: the pure parts of the screensaver cross fade. The exit mode and its fallback rule, the handoff slot, the size and
 * timing numbers, and Deck's overlay run with a fake clock. How the bitmap handoff behaves on a real dream window is not run here.
 */
final class Tests233B {
    private Tests233B() {}

    static void run() {
        mode();
        slot();
        plan();
        shotRun();
    }

    private static void mode() {
        section("2.33 exit mode");
        check(DreamExitMode.NAMES.length == DreamExitMode.COUNT && DreamExitMode.NAMES[0].equals("CROSS FADE") && DreamExitMode.NAMES[1].equals("VIA BLACK") && DreamExitMode.NAMES[2].equals("CUT"), "three values, CROSS FADE first");
        check(DreamExitMode.clamp(-1) == DreamExitMode.CROSS && DreamExitMode.clamp(3) == DreamExitMode.CROSS && DreamExitMode.clamp(2) == DreamExitMode.CUT, "a bad saved value gives the default CROSS FADE");
        check(DreamExitMode.plan(DreamExitMode.CROSS, false, false) == DreamExitMode.A_SHOT, "CROSS FADE takes the picture");
        check(DreamExitMode.plan(DreamExitMode.CROSS, false, true) == DreamExitMode.A_BLACK, "CROSS FADE with a failed picture falls back to the 2.32 exit");
        check(DreamExitMode.plan(DreamExitMode.BLACK, false, false) == DreamExitMode.A_BLACK && DreamExitMode.plan(DreamExitMode.BLACK, false, true) == DreamExitMode.A_BLACK, "VIA BLACK is the 2.32 exit");
        check(DreamExitMode.plan(DreamExitMode.CUT, false, false) == DreamExitMode.A_CUT && DreamExitMode.plan(DreamExitMode.CUT, false, true) == DreamExitMode.A_CUT, "CUT wakes at once");
        boolean r = true;
        for (int m = -1; m <= DreamExitMode.COUNT; m++) for (int f = 0; f < 2; f++) r &= DreamExitMode.plan(m, true, f == 1) == DreamExitMode.A_CUT;
        check(r, "Reduce effects always cuts, in every mode");
        check(DreamExitMode.PREF.equals("saverExit"), "the saved key");
    }

    private static void slot() {
        section("2.33 handoff slot");
        HandoffSlot<String> s = new HandoffSlot<>();
        check(s.take() == null && !s.has(), "empty at the start");
        check(s.put("a") == null && s.has(), "put into an empty slot");
        check("a".equals(s.put("b")), "put returns the item it replaced so the caller frees it");
        check("b".equals(s.take()) && s.take() == null && !s.has(), "take gives the item once");
        String x = "x";
        s.put(x);
        check(s.takeIf("y") == null && s.has(), "takeIf with another item leaves the slot");
        check(s.takeIf(x) == x && !s.has(), "takeIf frees the item nobody claimed");
        check(s.takeIf(x) == null && s.takeIf(null) == null, "takeIf on an empty slot or null does nothing");
        String y = new String("y"), y2 = new String("y");
        s.put(y);
        check(s.takeIf(y2) == null && s.takeIf(y) == y, "takeIf compares the instance, not the text (a newer picture is never freed by an old timer)");
    }

    private static void plan() {
        section("2.33 shot plan");
        check(DreamShotPlan.fresh(1000, 1000) && DreamShotPlan.fresh(1000, 5000) && !DreamShotPlan.fresh(1000, 5001), "a picture is claimable for 4 s");
        check(!DreamShotPlan.fresh(1000, 999) && !DreamShotPlan.fresh(-1, 10), "a clock that went back and no stamp are not fresh");
        check(DreamShotPlan.RELEASE_MS > DreamShotPlan.WINDOW_MS, "an unclaimed picture is freed after its window");
        check(DreamShotPlan.WAIT_FALLBACK_MS == 700 && DreamShotPlan.HARD_MS == 2500 && DreamShotPlan.WAIT_FALLBACK_MS < DreamShotPlan.HARD_MS, "700 ms fallback, 2.5 s hard end");
        int[] d = DreamShotPlan.divisors(1920, 1080);
        check(d.length == 2 && d[0] == 1 && d[1] == 2, "1080p tries full size, then half");
        d = DreamShotPlan.divisors(3840, 2160);
        check(d.length == 2 && d[0] == 2 && d[1] == 4, "4K starts at half size");
        check(DreamShotPlan.divisors(0, 1080).length == 0 && DreamShotPlan.divisors(1920, -1).length == 0, "no size, no picture");
        check(DreamShotPlan.bytes(1920, 1080, 1) == 8294400L && DreamShotPlan.bytes(1920, 1080, 2) == 2073600L, "8.3 MB full, 2.1 MB half");
        check(DreamShotPlan.size(1, 4) == 1 && DreamShotPlan.size(1920, 0) == 1920, "sizes never reach zero");
        boolean ok = true;
        for (int s = 0; s < TransitionStyle.CONCRETE; s++) ok &= DreamShotPlan.durationMs(s, false) == DreamExitPlan.MS[s] && DreamShotPlan.durationMs(s, false) >= 300 && DreamShotPlan.durationMs(s, false) <= 700 && DreamShotPlan.durationMs(s, true) == 0;
        check(ok, "every style fades in 300 to 700 ms, FADE 350, and 0 with Reduce effects");
    }

    private static void shotRun() {
        section("2.33 overlay run (fake clock)");
        ShotRun r = new ShotRun();
        check(!r.begin(0, 350, true, false, true) && !r.active() && r.progress(10) == 1f, "Reduce effects never starts it");
        check(!r.begin(0, 0, false, false, true) && !r.active(), "no duration never starts it");
        // everything ready at once: the fade starts at the first progress call after the frame
        check(r.begin(1000, 350, false, false, true) && r.waiting(), "starts waiting, covering Visor fully");
        check(r.progress(1010) == 0f && r.waiting(), "no frame yet: still fully covered");
        r.frame();
        check(r.progress(1020) == 0f && r.running() && r.runStartedAt() == 1020 && "READY".equals(r.why()), "focus and wallpaper in, a frame drawn: it runs");
        float mid = r.progress(1020 + 175);
        check(mid > 0.45f && mid < 0.55f && r.running(), "halfway at half the time");
        check(r.progress(1020 + 350) == 1f && !r.active(), "gone at the end");
        // waiting for the focus
        r.begin(0, 350, false, false, false);
        r.frame();
        check(r.progress(300) == 0f && r.waiting(), "no window focus yet: it waits (the dream may still be on top)");
        r.focus();
        check(r.progress(310) == 0f && r.running() && "READY".equals(r.why()), "the focus starts it");
        // waiting for the wallpaper
        r.begin(0, 350, false, true, true);
        r.frame();
        check(r.progress(400) == 0f && r.waiting(), "wallpaper still decoding: it waits");
        r.wallReady();
        r.progress(410);
        check(r.running(), "the wallpaper starts it");
        // the fallback
        r.begin(0, 350, false, true, false);
        check(r.progress(699) == 0f && r.waiting(), "just before 700 ms it still waits");
        check(r.progress(700) == 0f && r.running() && r.runStartedAt() == 700 && "FALLBACK".equals(r.why()), "at 700 ms the fallback starts it with nothing ready");
        check(r.progress(1050) == 1f && !r.active(), "and it ends one duration later");
        // the hard end
        r.begin(0, 700, false, true, false);
        check(r.progress(2499) == 0f || r.running(), "before the hard end it is alive");
        check(r.progress(2500) == 1f && !r.active(), "the hard end removes it from any state");
        r.begin(0, 700, false, false, true);
        r.frame();
        r.progress(2400);
        check(r.progress(2500) == 1f && !r.active(), "the hard end also cuts a running fade");
        // a late first poll: the fallback and the hard end both passed
        r.begin(0, 350, false, true, false);
        check(r.progress(9000) == 1f && !r.active(), "a very late poll ends it, it never stays up");
        // a key
        r.begin(0, 350, false, true, false);
        r.finish();
        check(!r.active() && r.progress(10) == 1f, "finish removes it at once");
        check(ShotRun.pressFinishes(true, 0) && !ShotRun.pressFinishes(true, 1) && !ShotRun.pressFinishes(false, 0), "a fresh press finishes it, a repeat and a release do not");
        // signals after the end do nothing
        r.frame(); r.focus(); r.wallReady();
        check(!r.active(), "late signals after the end do not restart it");
        // frame sequence at 60 Hz: monotone, ends at 1
        r.begin(0, 350, false, false, true);
        r.frame();
        float last = -1;
        boolean mono = true;
        long t = 0;
        float fin = 0;
        while (t < 3000 && r.active()) {
            float p = r.progress(t);
            mono &= p >= last - 1e-6f;
            last = p;
            fin = p;
            t += 16;
        }
        check(mono && fin == 1f && !r.active(), "60 Hz run is monotone and ends");
        // every style duration
        boolean all = true;
        for (int s = 0; s < TransitionStyle.CONCRETE; s++) {
            long d = DreamShotPlan.durationMs(s, false);
            r.begin(0, d, false, false, true);
            r.frame();
            r.progress(0);
            all &= r.progress(d - 1) < 1f && r.progress(d) == 1f && !r.active();
        }
        check(all, "all five styles end exactly at their duration");
    }
}
