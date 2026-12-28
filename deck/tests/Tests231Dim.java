package com.nokoding.deck;

import static com.nokoding.deck.LogicTests.check;
import static com.nokoding.deck.LogicTests.section;

/**
 * 2.31 software dim: the pure parts. Dim math and the floor, level steps, fade curves and lengths, the idle state
 * machine with a fake clock, the busy rules, the night light schedule, the settings, the hold gate and the stick.
 * Nothing here shows how the dim looks or feels on the TV: that is unverified.
 */
final class Tests231Dim {
    private Tests231Dim() {}

    static void run() {
        math();
        steps();
        fade();
        idle();
        busy();
        schedule();
        config();
        hold();
        stick();
        dedupe();
        Tests231DimB.run();
        Tests231CClear.run();
    }

    private static boolean near(float a, float b) { return Math.abs(a - b) < 0.001f; }

    static void math() {
        section("2.31 dim math and the floor");
        check(DimMath.floor(0) == 5 && DimMath.floor(-9) == 5 && DimMath.floor(15) == 15 && DimMath.floor(99) == 50, "the floor is held between 5 and 50");
        check(DimMath.clampLevel(3, 15) == 15 && DimMath.clampLevel(150, 15) == 100 && DimMath.clampLevel(60, 15) == 60, "a level is held between the floor and 100");
        check(DimMath.clampLevel(1, 0) == 5, "a floor of 0 still means 5 at the least");
        check(near(DimMath.effective(100, 15, false, 35), 100f) && near(DimMath.effective(50, 15, false, 35), 50f), "no idle dim: the manual level shows");
        check(near(DimMath.effective(100, 15, true, 35), 35f), "idle dim of 35 percent at full brightness gives 35");
        check(near(DimMath.effective(60, 15, true, 50), 30f), "idle dim multiplies the manual level down");
        check(near(DimMath.effective(15, 15, true, 15), 5f), "idle dim never goes under the hard minimum of 5");
        check(near(DimMath.effective(2, 15, false, 35), 15f), "a manual level under the floor shows as the floor");
        check(DimMath.safeStart(2, 15) == 15 && DimMath.safeStart(40, 15) == 40 && DimMath.safeStart(-5, 5) == 5, "safety rule: a very low saved level comes back to at least the floor");
        check(near(DimMath.blackAlpha(100f), 0f) && near(DimMath.blackAlpha(0f), 0.95f) && near(DimMath.blackAlpha(50f), 0.5f), "black alpha is 1 minus the level, capped at 0.95");
        check(near(DimMath.blackAlpha(Float.NaN), 0f) || DimMath.blackAlpha(Float.NaN) >= 0f, "NaN does not break the alpha");
        check(DimMath.overlayColor(100f, 0) == 0, "full brightness and no night light draw nothing");
        int c85 = DimMath.overlayColor(15f, 0);
        check(DimMath.alphaOf(c85) == 217 && (c85 & 0xFFFFFF) == 0, "the floor of 15 percent is a black layer of alpha 217 of 255 (" + DimMath.alphaOf(c85) + ")");
        int mid = DimMath.overlayColor(50f, 0);
        check(DimMath.alphaOf(mid) == 128 && (mid & 0xFFFFFF) == 0, "50 percent is a plain half black layer");
        boolean mono = true;
        int prev = -1;
        for (int v = 100; v >= 5; v--) { int a = DimMath.alphaOf(DimMath.overlayColor(v, 0)); if (a < prev) mono = false; prev = a; }
        check(mono, "the darker the level, the stronger the overlay");
        int worst = DimMath.alphaOf(DimMath.overlayColor(0f, 0x80FF0000));
        check(worst <= 243, "even at the worst case the overlay is never fully opaque (" + worst + ")");
        // the night layer (2.59: its colour comes from NightColor) mixed under the black
        int layer = 0x3C832D00;
        check(DimMath.overlayColor(100f, layer) == layer, "at full brightness the night layer is drawn as it is");
        int both = DimMath.overlayColor(40f, layer);
        check(DimMath.alphaOf(both) > DimMath.alphaOf(DimMath.overlayColor(40f, 0)), "night light on top of a dim adds its own alpha");
        float a = DimMath.alphaOf(layer) / 255f, black = 0.4f;
        int col = DimMath.overlayColor(60f, layer);
        float al = DimMath.alphaOf(col) / 255f;
        float outR = 255f * (1f - al) + ((col >> 16) & 0xFF) * al;
        float twoR = (255f * (1 - a) + 0x83 * a) * (1 - black);
        check(Math.abs(outR - twoR) < 2.5f, "one fill gives the same picture as the night layer under a black layer");
    }

    static void steps() {
        section("2.31 brightness steps");
        boolean ok = true;
        for (int floor : new int[]{5, 15, 30}) {
            int l = DimMath.LEVEL_MAX;
            int guard = 0;
            while (l > floor && guard++ < 100) { int n = DimSteps.next(l, -1, floor); if (n >= l || n < floor) ok = false; l = n; }
            if (l != floor) ok = false;
            guard = 0;
            while (l < 100 && guard++ < 100) { int n = DimSteps.next(l, 1, floor); if (n <= l || n > 100) ok = false; l = n; }
            if (l != 100) ok = false;
        }
        check(ok, "stepping down reaches the floor and stepping up reaches 100, one step at a time, never outside");
        check(DimSteps.next(100, 1, 15) == 100 && DimSteps.next(15, -1, 15) == 15, "the ends hold");
        check(DimSteps.next(100, -1, 15) == 95 && DimSteps.next(50, 1, 15) == 55 && DimSteps.next(35, -1, 15) == 30, "5 percent steps above 30");
        check(DimSteps.next(30, -1, 15) == 27 && DimSteps.next(28, 1, 15) == 30, "3 percent steps under 30 and the grid is met at 30");
        check(DimSteps.next(10, 1, 5) == 12 && DimSteps.next(12, -1, 5) == 10, "2 percent steps under 15");
        check(DimSteps.next(50, 0, 15) == 50 && DimSteps.next(3, 0, 15) == 15, "no direction keeps the level, held to the floor");
        check(DimSteps.next(97, 1, 15) == 100 && DimSteps.next(2, 1, 15) == 18, "an odd level or one under the floor is handled");
        check(DimSteps.move(100, -3, 15) == 85 && DimSteps.move(50, 2, 15) == 60 && DimSteps.move(50, 0, 15) == 50, "several steps at once");
        check(DimSteps.move(20, -50, 15) == 15 && DimSteps.move(80, 99, 15) == 100, "a huge jump stops at the ends");
        check(DimSteps.slider(50, 1, 15) == 55 && DimSteps.slider(50, -1, 15) == 45 && DimSteps.slider(18, -1, 15) == 15 && DimSteps.slider(98, 1, 15) == 100 && DimSteps.slider(50, 0, 15) == 50, "the slider moves 5 percent and holds the ends");
        int up = DimSteps.next(DimSteps.next(70, 1, 15), -1, 15);
        check(up == 70, "up then down comes back to the same level on the grid");
    }

    static void fade() {
        section("2.31 fade curves and lengths");
        check(DimFade.ease(0f) == 0f && DimFade.ease(1f) == 1f && near(DimFade.ease(0.5f), 0.5f), "the curve starts at 0, ends at 1, and is 0.5 in the middle");
        boolean mono = true;
        float p = -1f;
        for (int i = 0; i <= 100; i++) { float v = DimFade.ease(i / 100f); if (v < p) mono = false; p = v; }
        check(mono, "the curve only rises");
        check(DimFade.ease(0.1f) < 0.1f && DimFade.ease(0.9f) > 0.9f, "slow at the start and the end (a gentle fade)");
        check(DimFade.ease(-2f) == 0f && DimFade.ease(7f) == 1f && DimFade.ease(Float.NaN) == 1f, "time outside 0 to 1 is held");
        check(near(DimFade.lerp(10f, 20f, 0.5f), 15f) && DimFade.lerp(10f, 20f, 0f) == 10f && DimFade.lerp(10f, 20f, 1f) == 20f, "lerp");
        boolean range = true;
        for (int k = 0; k < 8; k++) { int d = DimFade.duration(k, false); if (d < DimFade.MIN_MS || d > DimFade.MAX_MS) range = false; }
        check(range, "every fade is 250 to 1500 ms");
        check(DimFade.duration(DimFade.IDLE_DOWN, false) == 1500, "the idle dim goes down slowly, 1.5 seconds");
        check(DimFade.duration(DimFade.IDLE_UP, false) == 250, "the idle restore is quick, 250 ms");
        check(DimFade.duration(DimFade.NIGHT_ON, false) == 2000 && DimFade.duration(DimFade.NIGHT_OFF, false) == 2000, "night light fades in and out in 2 seconds");
        check(DimFade.duration(DimFade.STEP, false) <= DimFade.duration(DimFade.MANUAL, false), "a small step is no slower than a big change");
        boolean inst = true;
        for (int k = -1; k < 10; k++) if (DimFade.duration(k, true) != 0) inst = false;
        check(inst, "Reduce effects makes every change instant");
        check(DimFade.duration(99, false) == DimFade.duration(DimFade.MANUAL, false), "an unknown kind uses the manual length");
    }

    static void idle() {
        section("2.31 idle dim state machine (fake clock)");
        DimIdle d = new DimIdle();
        d.config(2, 0L);   // 1 minute
        check(d.enabled() && !d.dimmed(), "default is on and not dimmed");
        check(d.tick(30000, false, true) == DimIdle.NONE, "30 seconds in: nothing yet");
        check(d.tick(59999, false, true) == DimIdle.NONE, "just under a minute: nothing");
        check(d.tick(60000, false, true) == DimIdle.DIM && d.dimmed(), "a minute with no input: dim");
        check(d.tick(61000, false, true) == DimIdle.NONE, "it dims once, not on every tick");
        check(d.input(70000) == DimIdle.RESTORE && !d.dimmed(), "any input restores");
        check(d.input(70100) == DimIdle.NONE, "input while bright does nothing but reset the clock");
        check(d.tick(129000, false, true) == DimIdle.NONE && d.tick(130100, false, true) == DimIdle.DIM, "the minute counts again from the last input");
        d.input(131000);
        check(d.tick(150000, true, true) == DimIdle.NONE, "busy: no dim");
        check(d.tick(209000, true, true) == DimIdle.NONE && d.tick(209100, false, true) == DimIdle.NONE, "busy for a long time, then free: the countdown starts at the end of the busy time");
        check(d.tick(268999, false, true) == DimIdle.NONE && d.tick(269000, false, true) == DimIdle.DIM, "a minute after it stopped being busy it dims");
        check(d.tick(280000, true, true) == DimIdle.RESTORE && !d.dimmed(), "a video that starts while dimmed brings it back");
        d.config(0, 300000);
        check(!d.enabled() && d.tick(900000, false, true) == DimIdle.NONE, "OFF never dims");
        d.config(1, 0L);
        check(d.tick(29999, false, true) == DimIdle.NONE && d.tick(30000, false, true) == DimIdle.DIM, "30 seconds choice");
        d.reset(40000);
        check(!d.dimmed() && d.tick(69999, false, true) == DimIdle.NONE, "reset forgets the dim");
        d.config(4, 0L);
        check(d.tick(299999, false, true) == DimIdle.NONE && d.tick(300000, false, true) == DimIdle.DIM, "5 minutes choice");
        check(d.tick(310000, false, false) == DimIdle.RESTORE && !d.dimmed(), "the screen going off clears the dim");
        check(d.tick(311000, false, false) == DimIdle.NONE, "and stays clear while it is off");
        check(d.tick(340000, false, true) == DimIdle.NONE, "after the screen comes back the clock starts again");
        d.config(2, 1000000);
        check(d.tick(500000, false, true) == DimIdle.NONE && d.tick(559999, false, true) == DimIdle.NONE && d.tick(560000, false, true) == DimIdle.DIM, "a clock that jumped back does not freeze or fire early");
        check(DimIdle.clampIndex(-1) == DimIdle.TIME_DEFAULT && DimIdle.clampIndex(99) == DimIdle.TIME_DEFAULT && DimIdle.clampIndex(3) == 3, "bad time index falls back to 1 minute");
        check(DimIdle.TIME_MS[2] == 60000 && DimIdle.TIME_DEFAULT == 2 && DimIdle.TIME_NAMES.length == DimIdle.TIME_MS.length && DimIdle.TIME_NAMES[0].equals("OFF"), "choices are OFF, 30 s, 1, 2 and 5 minutes");
        DimIdle w = new DimIdle();
        w.config(2, 0L);
        check(w.waitMs(0, false) == 60000 && w.waitMs(59900, false) == DimIdle.MIN_WAIT_MS, "wait is the time that is left, not less than a quarter second");
        check(w.waitMs(0, true) == DimIdle.POLL_MS, "while busy it looks every 3 seconds");
        w.tick(60000, false, true);
        check(w.waitMs(60000, false) == DimIdle.POLL_MS, "while dimmed it looks every 3 seconds, a video can start without a key");
        DimIdle z = new DimIdle();
        z.config(0, 0L);
        check(z.waitMs(0, false) == -1, "OFF has nothing to wait for");
        w.config(0, 70000);
        check(w.waitMs(70000, false) == DimIdle.POLL_MS && w.tick(70000, false, true) == DimIdle.RESTORE && w.waitMs(70001, false) == -1, "switching to OFF while dimmed still brings the screen back");
    }

    static void busy() {
        section("2.31 busy rules");
        check(DimBusy.playing(3) && DimBusy.playing(6), "PLAYING and BUFFERING are busy");
        check(DimBusy.playing(4) && DimBusy.playing(5), "fast forward and rewind are busy too");
        check(!DimBusy.playing(0) && !DimBusy.playing(1) && !DimBusy.playing(2) && !DimBusy.playing(7) && !DimBusy.playing(8) && !DimBusy.playing(-1), "NONE, STOPPED, PAUSED, ERROR and CONNECTING are not");
        check(DimBusy.anyPlaying(new int[]{2, 1, 3}, 3) && !DimBusy.anyPlaying(new int[]{2, 1, 3}, 2), "one playing session is enough, and only the listed ones count");
        check(!DimBusy.anyPlaying(null, 3) && !DimBusy.anyPlaying(new int[0], 0), "no sessions is not busy");
        check(!DimBusy.busy(false, false, false, false, false), "nothing going on: not busy");
        check(DimBusy.busy(true, false, false, false, false) && DimBusy.busy(false, true, false, false, false) && DimBusy.busy(false, false, true, false, false)
                && DimBusy.busy(false, false, false, true, false) && DimBusy.busy(false, false, false, false, true), "each reason alone is enough");
    }

    static void schedule() {
        section("2.31 night light schedule");
        int s = 22 * 60, e = 7 * 60;
        check(DimSchedule.isNight(23 * 60, s, e) && DimSchedule.isNight(0, s, e) && DimSchedule.isNight(6 * 60 + 59, s, e), "22:00 to 07:00 covers the night");
        check(!DimSchedule.isNight(7 * 60, s, e) && !DimSchedule.isNight(12 * 60, s, e) && !DimSchedule.isNight(21 * 60 + 59, s, e), "and not the day");
        check(DimSchedule.isNight(22 * 60, s, e), "the start minute is night");
        check(DimSchedule.isNight(20 * 60, 19 * 60, 23 * 60) && !DimSchedule.isNight(23 * 60, 19 * 60, 23 * 60) && !DimSchedule.isNight(18 * 60, 19 * 60, 23 * 60), "a window inside one day");
        check(!DimSchedule.isNight(0, 600, 600) && !DimSchedule.isNight(600, 600, 600), "start equal to end is never night");
        check(DimSchedule.isNight(-60, s, e) && DimSchedule.isNight(1440 + 60, s, e), "minutes outside a day wrap");
        check(DimSchedule.change(false, true) == 1 && DimSchedule.change(true, false) == -1 && DimSchedule.change(true, true) == 0 && DimSchedule.change(false, false) == 0, "edges of the schedule");
        check(DimSchedule.clock(22 * 60).equals("22:00") && DimSchedule.clock(7 * 60 + 5).equals("07:05") && DimSchedule.clock(-1).equals("23:59") && DimSchedule.clock(0).equals("00:00"), "clock text");
        check(DimSchedule.minuteOfDay(7, 5) == 425 && DimSchedule.minuteOfDay(25, 0) == 60, "minute of the day");
        check(DimSchedule.STARTS[0] == 18 * 60 && DimSchedule.STARTS[DimSchedule.STARTS.length - 1] == 2 * 60 && DimSchedule.STARTS.length == 17, "start choices run 18:00 to 02:00 in 30 minute steps");
        check(DimSchedule.ENDS[0] == 4 * 60 && DimSchedule.ENDS[DimSchedule.ENDS.length - 1] == 10 * 60 && DimSchedule.ENDS.length == 13, "end choices run 04:00 to 10:00");
        check(DimSchedule.STARTS[DimSchedule.nearest(DimSchedule.STARTS, 22 * 60)] == 22 * 60 && DimSchedule.STARTS[DimSchedule.nearest(DimSchedule.STARTS, 22 * 60 + 10)] == 22 * 60, "nearest start choice");
        check(DimSchedule.ENDS[DimSchedule.nearest(DimSchedule.ENDS, 7 * 60)] == 7 * 60 && DimSchedule.ENDS[DimSchedule.nearest(DimSchedule.ENDS, 0)] == 4 * 60, "nearest end choice");
        check(DimSchedule.msToNextEdge(21 * 60 + 30, 0, s, e) == 30 * 60000L, "half an hour to the start");
        check(DimSchedule.msToNextEdge(23 * 60, 30, s, e) == 8 * 3600000L - 30000L, "at 23:00:30 the next edge is the end at 07:00");
        check(DimSchedule.msToNextEdge(22 * 60, 0, s, e) == 9 * 3600000L, "right on the start the next edge is the end");
        check(DimSchedule.msToNextEdge(7 * 60 - 1, 59, s, e) == 1000L, "the wait is at least a second");
        check(DimSchedule.windowText(false, s, e).equals("OFF") && DimSchedule.windowText(true, s, e).equals("22:00 TO 07:00"), "the row text");
        // a night: the schedule turns it on at the start and off at the end, a manual switch in between stays
        boolean last = false;
        boolean night = false;
        int[] minutes = {21 * 60, 22 * 60, 23 * 60, 3 * 60, 7 * 60, 12 * 60};
        boolean[] manualOff = {false, false, true, false, false, false};
        StringBuilder trace = new StringBuilder();
        for (int i = 0; i < minutes.length; i++) {
            boolean now = DimSchedule.isNight(minutes[i], s, e);
            int ch = DimSchedule.change(last, now);
            if (ch != 0) night = ch > 0;
            last = now;
            if (manualOff[i]) night = false;
            trace.append(night ? '1' : '0');
        }
        check(trace.toString().equals("010000"), "schedule on at 22:00, switched off by hand at 23:00 stays off, no second change until the next edge (" + trace + ")");
    }

    static void config() {
        section("2.31 settings are held in range");
        java.util.HashMap<String, Integer> m = new java.util.HashMap<>();
        java.util.HashMap<String, Boolean> b = new java.util.HashMap<>();
        DimConfig.Src src = new DimConfig.Src() {
            @Override public int getInt(String k, int d) { Integer v = m.get(k); return v == null ? d : v; }
            @Override public boolean getBoolean(String k, boolean d) { Boolean v = b.get(k); return v == null ? d : v; }
        };
        DimConfig c = DimConfig.load(src);
        check(c.level == 100 && c.floor == 15 && c.idleTime == 2 && c.idleLevel == 35 && c.method == 0 && !c.night && c.warmK == 2700 && c.nightWay == NightLadder.AUTO && c.nightTested == 0 && c.bed == -1 && c.byHand
                && !c.schedule && c.startMin == 22 * 60 && c.endMin == 7 * 60 && c.holdKey == 103 && c.stickMode == 0 && !c.invert, "the defaults: level 100, floor 15, idle 1 minute at 35, overlay, night off, schedule off, R1, spin");
        m.put(DimConfig.K_LEVEL, 2);
        c = DimConfig.load(src);
        check(c.level == 15, "a saved level under the floor loads as the floor (safety rule)");
        m.put(DimConfig.K_FLOOR, 0);
        m.put(DimConfig.K_LEVEL, 1);
        c = DimConfig.load(src);
        check(c.floor == 5 && c.level == 5, "a floor of 0 loads as 5");
        m.put(DimConfig.K_FLOOR, 400);
        m.put(DimConfig.K_LEVEL, 70);
        c = DimConfig.load(src);
        check(c.floor == 50 && c.level == 70, "a huge floor is held at 50");
        m.put(DimConfig.K_IDLE_TIME, 9);
        m.put(DimConfig.K_IDLE_LEVEL, 1);
        m.put(DimConfig.K_METHOD, 7);
        m.put(DimConfig.K_WARMTH, 9000);
        m.put(DimConfig.K_WAY, 8);
        m.put(DimConfig.K_START, 3 * 60);
        m.put(DimConfig.K_END, 20 * 60);
        m.put(DimConfig.K_KEY, 4);
        m.put(DimConfig.K_STICK, 5);
        c = DimConfig.load(src);
        check(c.idleTime == 2 && c.idleLevel == 15 && c.method == 0 && c.warmK == 4300 && c.nightWay == NightLadder.AUTO && c.holdKey == 103 && c.stickMode == 0, "bad values fall back or snap");
        check(c.startMin == 2 * 60 && c.endMin == 4 * 60, "bad times snap to the nearest choice");
        m.put(DimConfig.K_KEY, 0);
        m.put(DimConfig.K_METHOD, 1);
        m.put(DimConfig.K_STICK, 1);
        b.put(DimConfig.K_NIGHT, true);
        b.put(DimConfig.K_SCHED, true);
        b.put(DimConfig.K_INVERT, true);
        c = DimConfig.load(src);
        check(c.holdKey == 0 && c.method == 1 && c.stickMode == 1 && c.night && c.schedule && c.invert, "OFF key, extra dim, up and down, night, schedule and invert load");
        check(DimConfig.load(null).level == 100, "no source gives the defaults");
    }

    static void hold() {
        section("2.31 hold key gate (R1 and R3)");
        DimHoldGate g = new DimHoldGate();
        long t = 1000;
        g.config(103);
        g.onKey(103, true, 0, t, 5);
        check(g.held(t) && !g.taken && g.act == DimHoldGate.NONE, "R1 down: held, never taken");
        g.onKey(103, true, 3, t + 50, 5);
        check(g.held(t + 50) && !g.taken, "repeats do not matter");
        g.onKey(107, true, 0, t + 100, 5);
        check(g.act == DimHoldGate.TOGGLE_NIGHT && g.taken, "R3 while R1 is held toggles night light and is taken");
        g.onKey(107, true, 2, t + 150, 5);
        check(g.act == DimHoldGate.NONE && g.taken, "an R3 repeat does not toggle again but is taken");
        g.onKey(107, false, 0, t + 200, 5);
        check(g.act == DimHoldGate.NONE && g.taken, "the R3 up is taken with its down");
        g.onKey(107, false, 0, t + 210, 5);
        check(!g.taken, "a second R3 up is not taken");
        g.onKey(103, false, 0, t + 300, 6);
        check(!g.held(t + 300) && g.act == DimHoldGate.NONE && !g.taken, "R1 up after a gesture is not a tap");
        g.onKey(107, true, 0, t + 400, 6);
        check(g.act == DimHoldGate.NONE && !g.taken, "R3 alone goes to the app");
        g.onKey(103, true, 0, t + 500, 6);
        g.onKey(103, false, 0, t + 600, 6);
        check(g.act == DimHoldGate.TAP && !g.taken, "R1 pressed and let go with no gesture is a TAP (Visor then does the shoulder switch)");
        g.onKey(103, false, 0, t + 650, 6);
        check(g.act == DimHoldGate.NONE, "a second up is not a second tap");
        g.onKey(103, true, 0, t + 700, 6);
        g.onKey(103, false, 0, t + 800, 7);
        check(g.act == DimHoldGate.NONE, "a stick gesture while held means no tap");
        g.onKey(103, true, 0, t + 900, 7);
        g.onKey(107, true, 0, t + 910, 7);
        g.onKey(103, false, 0, t + 920, 7);
        g.onKey(107, false, 0, t + 930, 7);
        check(g.taken, "R3 up is still taken when R1 came up first");
        g.reset();
        g.onKey(103, true, 0, t + 1000, 7);
        check(g.held(t + 1000) && !g.held(t + 1000 + HoldKey.STALE_MS + 1), "a lost R1 up lets go after 20 seconds");
        g.onKey(103, true, 0, t + 30000, 7);
        g.touch(t + 40000);
        check(g.held(t + 55000), "stick movement keeps the hold fresh");
        DimHoldGate off = new DimHoldGate();
        off.config(0);
        off.onKey(103, true, 0, t, 0);
        off.onKey(107, true, 0, t, 0);
        check(!off.enabled() && !off.held(t) && !off.taken && off.act == DimHoldGate.NONE, "OFF tracks and takes nothing");
        DimHoldGate l2 = new DimHoldGate();
        l2.config(104);
        l2.onKey(103, true, 0, t, 0);
        l2.onKey(107, true, 0, t, 0);
        check(!l2.held(t) && !l2.taken, "a different hold key is the only one that counts");
    }

    static void stick() {
        section("2.31 brightness stick");
        DimStick s = new DimStick();
        s.config(DimStick.SPIN, false);
        long t = 0;
        int total = 0;
        double a = 0;
        total += s.feed(1f, 0f, t);
        for (int i = 1; i <= 36; i++) {   // one clockwise turn in 10 degree moves (y down: positive angle is clockwise)
            a = Math.toRadians(i * 10);
            t += 16;
            total += s.feed((float) Math.cos(a), (float) Math.sin(a), t);
        }
        check(total == 9, "one clockwise turn at 40 degrees a step is 9 steps brighter (" + total + ")");
        s.reset();
        total = 0;
        total += s.feed(1f, 0f, 0);
        for (int i = 1; i <= 18; i++) { a = -Math.toRadians(i * 10); total += s.feed((float) Math.cos(a), (float) Math.sin(a), i * 16); }
        check(total == -4, "half a turn the other way is darker (" + total + ")");
        s.reset();
        check(s.feed(1f, 0f, 0) == 0 && s.feed(0f, 0f, 100) == 0, "a flick without rotation does nothing");
        check(s.feed(Float.NaN, 0f, 5) == 0 && s.feed(0f, Float.POSITIVE_INFINITY, 6) == 0, "bad numbers do nothing");
        s.config(DimStick.SPIN, true);
        total = 0;
        s.feed(1f, 0f, 0);
        for (int i = 1; i <= 9; i++) { a = Math.toRadians(i * 10); total += s.feed((float) Math.cos(a), (float) Math.sin(a), i * 16); }
        check(total == -2, "invert flips the spin (" + total + ")");
        check(s.poll(1000) == 0 && !s.repeating(), "SPIN has no repeat");
        s.config(DimStick.UPDOWN, false);
        check(s.feed(0f, -1f, 0) == 1 && s.repeating(), "UP AND DOWN: push up is one step brighter at once");
        check(s.poll(100) == 0 && s.poll(PsStick.FIRST_MS + 1) == 1 && s.poll(PsStick.FIRST_MS + 2) == 0, "then it repeats after a pause");
        check(s.poll(PsStick.FIRST_MS + 2 + PsStick.REPEAT_MS) == 1, "and keeps repeating");
        check(s.feed(0f, 0f, 2000) == 0 && !s.repeating() && s.poll(3000) == 0, "letting go stops it");
        check(s.feed(0f, 1f, 4000) == -1, "push down is one step darker");
        s.config(DimStick.UPDOWN, true);
        check(s.feed(0f, -1f, 0) == -1 && s.poll(PsStick.FIRST_MS + 5) == -1, "invert flips UP AND DOWN and its repeat");
        s.config(DimStick.UPDOWN, false);
        s.feed(0f, -1f, 0);
        s.reset();
        check(!s.repeating() && s.poll(10000) == 0, "reset drops a push in progress");
        check(DimStick.MODE_NAMES.length == 2 && DimStick.MODE_NAMES[0].equals("SPIN"), "mode names");
    }

    static void dedupe() {
        section("2.31 the same event twice");
        DimDedupe d = new DimDedupe();
        check(d.first(1000) && !d.first(1000) && d.first(1010) && !d.first(1005), "a second copy of an event, or an older one, does not count");
        check(d.first(9000) && d.first(100000), "later events count");
        check(d.first(2) && d.first(3), "after a clock jump back of more than 5 seconds events count again");
        d.reset();
        check(d.first(5), "reset");
    }
}
