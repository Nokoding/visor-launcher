package com.nokoding.deck;

import static com.nokoding.deck.LogicTests.check;
import static com.nokoding.deck.LogicTests.section;

/** 2.28 stage 1: transition styles, the random pick, the progress math, the tile schedule and the run clock. */
final class Tests228A {
    private Tests228A() {}

    static void run() {
        section("2.28 transitions: the random pick never repeats");
        boolean ok = true, seen[];
        for (int last = -1; last <= 5; last++) {
            seen = new boolean[TransitionStyle.CONCRETE];
            for (int r = 0; r < 200; r++) {
                int s = TransitionStyle.pick(last, r);
                if (s < 0 || s >= TransitionStyle.CONCRETE || s == last) ok = false;
                seen[s] = true;
            }
            for (int i = 0; i < TransitionStyle.CONCRETE; i++) if (i != last && !seen[i]) ok = false;
        }
        check(ok, "pick: always a real style, never the last one, every other style is reachable");
        check(TransitionStyle.pick(-1, 0) == 0 && TransitionStyle.pick(0, 0) == 1 && TransitionStyle.pick(4, 3) == 3, "pick: known values");
        check(TransitionStyle.pick(2, Integer.MAX_VALUE) != 2 && TransitionStyle.pick(2, 0) != 2, "pick: large numbers are safe");
        TransitionStyle.Picker pk = new TransitionStyle.Picker();
        int prev = -1;
        ok = true;
        for (int i = 0; i < 2000; i++) {
            int s = pk.next(TransitionStyle.RANDOM, false);
            if (s == prev || s < 0 || s >= TransitionStyle.CONCRETE) ok = false;
            prev = s;
        }
        check(ok, "Picker: 2000 RANDOM picks in a row never repeat");
        check(pk.next(TransitionStyle.CRT, false) == TransitionStyle.CRT && pk.next(TransitionStyle.FADE, false) == TransitionStyle.FADE, "Picker: a fixed style stays fixed");
        pk.last = -1;
        check(pk.next(TransitionStyle.RANDOM, true) == TransitionStyle.FADE && pk.last == -1, "Picker: Reduce effects gives FADE and keeps no history");
        check(TransitionStyle.resolve(TransitionStyle.RANDOM, true, 2, 9) == TransitionStyle.FADE && TransitionStyle.resolve(TransitionStyle.GLITCH, true, 0, 0) == TransitionStyle.FADE, "resolve: Reduce effects is always FADE");

        section("2.28 transitions: settings and durations");
        check(TransitionStyle.choiceFor(TransitionStyle.WAKE, 2, 0) == 2 && TransitionStyle.choiceFor(TransitionStyle.SLEEP, 2, 0) == 2 && TransitionStyle.choiceFor(TransitionStyle.LEAVE, 2, 0) == 2, "SAME AS WAKE: all three follow the wake style");
        check(TransitionStyle.choiceFor(TransitionStyle.WAKE, 2, 4) == 2 && TransitionStyle.choiceFor(TransitionStyle.SLEEP, 2, 4) == 3 && TransitionStyle.choiceFor(TransitionStyle.LEAVE, 2, 6) == TransitionStyle.RANDOM, "TRANSITION OUT sets sleep and Back apart from the wake");
        check(TransitionStyle.clampIn(-3) == 0 && TransitionStyle.clampIn(6) == 0 && TransitionStyle.clampIn(5) == 5 && TransitionStyle.clampOut(7) == 0 && TransitionStyle.clampOut(6) == 6, "bad saved values fall back");
        check(TransitionStyle.NAMES.length == TransitionStyle.COUNT && TransitionStyle.OUT_NAMES.length == TransitionStyle.COUNT + 1 && TransitionStyle.NAMES[0].equals("FADE") && TransitionStyle.NAMES[5].equals("RANDOM"), "the row values");
        ok = true;
        for (int s = 0; s < TransitionStyle.CONCRETE; s++) for (int k = 0; k <= 2; k++) {
            long ms = TransitionStyle.durationMs(s, k, false);
            if (ms < 300 || ms > 1500 || TransitionStyle.durationMs(s, k, true) != 0) ok = false;
        }
        check(ok, "every duration is 0.3 to 1.5 s, and 0 with Reduce effects");
        check(TransitionStyle.durationMs(TransitionStyle.FADE, TransitionStyle.WAKE, false) == SceneFade.IN_MS && TransitionStyle.durationMs(TransitionStyle.FADE, TransitionStyle.SLEEP, false) == SceneFade.OUT_MS, "FADE keeps the 2.23.1 times");
        check(TransitionStyle.durationMs(-1, 0, false) == 0 && TransitionStyle.durationMs(0, 9, false) == 0, "bad input gives no time");
        check(TransitionStyle.toBlack(TransitionStyle.WAKE) && TransitionStyle.toBlack(TransitionStyle.SLEEP) && !TransitionStyle.toBlack(TransitionStyle.LEAVE), "only leaving shows the system");

        section("2.28 transitions: progress math");
        check(TransitionMath.ease(0) == 0 && TransitionMath.ease(1) == 1 && TransitionMath.ease(-2) == 0 && TransitionMath.ease(3) == 1 && Math.abs(TransitionMath.ease(0.5f) - 0.5f) < 1e-6, "ease");
        check(TransitionMath.easeOut(0) == 0 && TransitionMath.easeOut(1) == 1 && TransitionMath.easeIn(0) == 0 && TransitionMath.easeIn(1) == 1, "easeIn and easeOut end points");
        check(TransitionMath.progress(0, 500) == 0 && TransitionMath.progress(250, 500) == 0.5f && TransitionMath.progress(900, 500) == 1 && TransitionMath.progress(5, 0) == 1 && TransitionMath.progress(-5, 500) == 0, "progress from time");
        ok = true;
        for (int i = 0; i < 5000; i++) { float v = TransitionMath.hash01(12345L + i, i, i * 7); if (v < 0f || v >= 1f) ok = false; }
        check(ok && TransitionMath.hash01(5, 1, 2) == TransitionMath.hash01(5, 1, 2) && TransitionMath.hash01(5, 1, 2) != TransitionMath.hash01(6, 1, 2), "hash01: in range, repeatable, depends on the seed");

        section("2.28 transitions: CRT");
        float[] r = new float[4];
        float w = 1920, h = 1080, lh = TransitionMath.lineThickness(h);
        float g = TransitionMath.crtIn(0f, w, h, r);
        check(r[3] - r[1] <= lh + 0.01f && r[2] - r[0] < w && g == 0f, "wake starts as a thin short line");
        g = TransitionMath.crtIn(TransitionMath.CRT_IN_LINE, w, h, r);
        check(Math.abs((r[3] - r[1]) - lh) < 0.01f && Math.abs((r[2] - r[0]) - w) < 0.01f && g > 0.99f, "at the end of the line stage it is a full width line and as bright as it gets");
        g = TransitionMath.crtIn(1f, w, h, r);
        check(r[0] == 0 && r[2] == w && Math.abs(r[1]) < 0.01f && Math.abs(r[3] - h) < 0.01f && g == 0f, "wake ends as the full picture with no glow");
        ok = true;
        float prevH = 0, prevW = 0;
        for (int i = 0; i <= 100; i++) {
            float gl = TransitionMath.crtIn(i / 100f, w, h, r);
            float hh = r[3] - r[1], ww = r[2] - r[0];
            if (hh + 0.001f < prevH || ww + 0.001f < prevW || r[0] < -0.01f || r[2] > w + 0.01f || r[1] < -0.01f || r[3] > h + 0.01f || gl < 0f || gl > 1f) ok = false;
            prevH = hh; prevW = ww;
        }
        check(ok, "wake: the picture only grows and stays on screen");
        g = TransitionMath.crtOut(0f, w, h, r);
        check(r[0] == 0 && r[2] == w && Math.abs((r[3] - r[1]) - h) < 0.01f, "shutdown starts as the full picture");
        TransitionMath.crtOut(TransitionMath.CRT_OUT_COLLAPSE, w, h, r);
        check(Math.abs((r[3] - r[1]) - lh) < 0.01f && Math.abs((r[2] - r[0]) - w) < 0.01f, "the picture collapses to a full width line");
        TransitionMath.crtOut(TransitionMath.CRT_OUT_LINE, w, h, r);
        check(Math.abs((r[2] - r[0]) - TransitionMath.dotSize(h)) < 0.01f && Math.abs((r[3] - r[1]) - TransitionMath.dotSize(h)) < 0.01f, "the line shrinks to a dot");
        g = TransitionMath.crtOut(1f, w, h, r);
        check(r[2] - r[0] < 0.01f && r[3] - r[1] < 0.01f && g == 0f && Math.abs((r[0] + r[2]) / 2f - w / 2f) < 0.01f, "the dot goes out in the middle, glow 0");
        ok = true;
        float prevA = w * h + 1;
        prevW = w + 1;
        for (int i = 0; i <= 100; i++) {
            TransitionMath.crtOut(i / 100f, w, h, r);
            float hh = r[3] - r[1], ww = r[2] - r[0];
            if (hh * ww > prevA + 3f || ww > prevW + 0.001f) ok = false;
            prevA = hh * ww; prevW = ww;
        }
        check(ok, "shutdown: the picture only shrinks (its width and its area never grow)");

        section("2.28 transitions: TILES schedule");
        TransitionTiles tl = new TransitionTiles();
        tl.build(1920, 1080, 42L);
        check(tl.rows == 7 && tl.cols == 13 && tl.count == 91, "a 1920 by 1080 screen gets a 13 by 7 grid: " + tl.cols + " by " + tl.rows);
        ok = true;
        float maxDelay = 0;
        for (int i = 0; i < tl.count; i++) { float d = tl.delayOf(i); if (d < 0f || d > 1f - TransitionTiles.TILE_FRAC + 1e-6f) ok = false; maxDelay = Math.max(maxDelay, d); }
        check(ok && maxDelay > 0.5f, "every delay fits so the last tile ends at progress 1 (largest " + maxDelay + ")");
        ok = true;
        for (int i = 0; i < tl.count; i++) {
            if (tl.local(i, 0f) != 0f || tl.local(i, 1f) != 1f) ok = false;
            if (tl.scale(i, 0f, false) != 1f || tl.scale(i, 1f, false) != 0f || tl.scale(i, 0f, true) != 0f || tl.scale(i, 1f, true) != 1f) ok = false;
        }
        check(ok, "at the start every tile is as it began, at the end every tile is done");
        float[] tr = new float[4];
        int vis0 = 0, vis1 = 0, in0 = 0, in1 = 0;
        for (int i = 0; i < tl.count; i++) {
            if (tl.rect(i, 0f, false, tr)) vis0++;
            if (tl.rect(i, 1f, false, tr)) vis1++;
            if (tl.rect(i, 0f, true, tr)) in0++;
            if (tl.rect(i, 1f, true, tr)) in1++;
        }
        check(vis0 == 91 && vis1 == 0 && in0 == 0 && in1 == 91, "leaving: all tiles then none. waking: none then all");
        ok = true;
        for (int i = 0; i < tl.count; i++) {
            tl.rect(i, 0f, false, tr);
            int rr = i / tl.cols, cc = i % tl.cols;
            if (tr[0] > cc * tl.tw + 0.01f || tr[2] < (cc + 1) * tl.tw - 0.01f || tr[1] > rr * tl.th + 0.01f || tr[3] < (rr + 1) * tl.th - 0.01f) ok = false;
        }
        check(ok, "full tiles cover their cells, so the grid has no gaps");
        ok = true;
        for (int s = 0; s <= 50; s++) {
            float p = s / 50f;
            for (int i = 0; i < tl.count; i++) {
                if (tl.rect(i, p, false, tr) && (tr[0] < -2 || tr[1] < -2 || tr[2] > 1922 || tr[3] > 1082 || tr[2] <= tr[0] || tr[3] <= tr[1])) ok = false;
            }
        }
        check(ok, "every tile stays inside the screen");
        ok = true;
        int prevVisible = 91;
        for (int s = 1; s <= 100; s++) {
            int n = 0;
            for (int i = 0; i < tl.count; i++) if (tl.scale(i, s / 100f, false) > 0.5f) n++;
            if (n > prevVisible) ok = false;
            prevVisible = n;
        }
        check(ok, "leaving: the number of big tiles only goes down");
        int minI = 0, maxI = 0;
        for (int i = 1; i < tl.count; i++) { if (tl.delayOf(i) < tl.delayOf(minI)) minI = i; if (tl.delayOf(i) > tl.delayOf(maxI)) maxI = i; }
        check(tl.delayOf(minI) < 0.15f && Math.abs(minI / tl.cols - maxI / tl.cols) >= 3 || Math.abs(minI % tl.cols - maxI % tl.cols) >= 6, "the wave starts in one corner and ends far away from it");
        TransitionTiles t2 = new TransitionTiles();
        t2.build(1920, 1080, 42L);
        TransitionTiles t3 = new TransitionTiles();
        t3.build(1920, 1080, 43L);
        boolean same = true, diff = false;
        for (int i = 0; i < tl.count; i++) { if (tl.delayOf(i) != t2.delayOf(i)) same = false; if (tl.delayOf(i) != t3.delayOf(i)) diff = true; }
        check(same && diff, "the same seed gives the same schedule, another seed another one");
        tl.build(1280, 720, 1L);
        check(tl.count == tl.cols * tl.rows && tl.count <= TransitionTiles.MAX && tl.tw * tl.cols > 1279.9f, "another screen size still covers the screen");
        tl.build(10000, 100, 1L);
        check(tl.count <= TransitionTiles.MAX && tl.cols >= 1, "an extreme shape stays inside the table");

        section("2.28 transitions: GLITCH and MATRIX");
        TransitionGlitch gl = new TransitionGlitch();
        gl.build(1080, 9L);
        check(gl.top[0] == 0 && gl.top[TransitionGlitch.SLICES] == 1080, "the slices cover the whole height");
        ok = true;
        for (int i = 0; i < TransitionGlitch.SLICES; i++) if (gl.top[i + 1] - gl.top[i] < 1080f / 4f / TransitionGlitch.SLICES) ok = false;
        check(ok, "no slice is a hair thin");
        boolean any = false;
        for (int i = 0; i < TransitionGlitch.SLICES; i++) any |= gl.on(i, 0f, true);
        check(!any, "waking starts with no slice");
        ok = true;
        for (int i = 0; i < TransitionGlitch.SLICES; i++) if (!gl.on(i, 1f, true) || gl.offset(i, 1f, true, 1920) != 0f) ok = false;
        check(ok && gl.split(1f, true, 1920) == 0f && gl.flashSlice(1f, true) == -1, "waking ends clean: every slice, no jump, no fringe, no flash");
        any = false;
        for (int i = 0; i < TransitionGlitch.SLICES; i++) any |= gl.on(i, 1f, false);
        check(!any, "leaving ends with every slice gone");
        ok = true;
        for (int i = 0; i < TransitionGlitch.SLICES; i++) if (gl.offset(i, 0f, false, 1920) != 0f) ok = false;
        check(ok, "leaving starts clean");
        ok = true;
        boolean jumped = false;
        for (int s = 0; s < 100; s++) for (int i = 0; i < TransitionGlitch.SLICES; i++) {
            float o = gl.offset(i, s / 100f, false, 1920);
            if (Math.abs(o) > 0.10f * 1920 + 0.01f) ok = false;
            if (o != 0f) jumped = true;
        }
        check(ok && jumped, "slices jump sideways, by at most a tenth of the width");
        check(gl.offset(3, 0.5f, false, 1920) == gl.offset(3, 0.5f, false, 1920) && gl.offset(3, 0.5f, false, 1920) == gl.offset(3, 0.5f + 0.01f, false, 1920) || TransitionGlitch.step(0.5f) != TransitionGlitch.step(0.51f), "a jump is held for a whole time step");
        check(TransitionGlitch.step(-1) == 0 && TransitionGlitch.step(2) == TransitionGlitch.STEPS - 1, "step is clamped");
        TransitionRain rn = new TransitionRain();
        rn.build(1920, 1080, 5L);
        check(rn.cols == (int) Math.ceil(1920 / rn.cell) && rn.cols <= TransitionRain.MAX_COLS, "rain columns cover the width");
        ok = true;
        float[] cr = new float[4];
        for (int c = 0; c < rn.cols; c++) {
            if (rn.q(c, 1f) != 1f || rn.q(c, 0f) != 0f) ok = false;
            if (rn.colRect(c, 1f, false, 1920, 1080, cr) || !rn.colRect(c, 0f, false, 1920, 1080, cr) || cr[1] != 0 || cr[3] != 1080) ok = false;
            if (rn.colRect(c, 0f, true, 1920, 1080, cr) || !rn.colRect(c, 1f, true, 1920, 1080, cr) || cr[1] != 0 || cr[3] != 1080) ok = false;
            if (rn.moving(c, 1f) || rn.moving(c, 0f)) ok = false;
        }
        check(ok, "every column starts and ends at the right time: leaving full then none, waking none then full");
        ok = true;
        for (int s = 0; s <= 100; s++) for (int c = 0; c < rn.cols; c++) {
            float e = rn.edge(c, s / 100f, 1080);
            if (e < 0 || e > 1080 + rn.trailPx() + 0.01f) ok = false;
            int gi = rn.glyph(c, s % 9, s);
            if (gi < 0 || gi >= TransitionRain.GLYPHS.length) ok = false;
        }
        check(ok, "edges stay in range and glyph indexes are valid");
        float e0 = rn.edge(0, 0.6f, 1080), e1 = rn.edge(0, 0.8f, 1080);
        check(e1 >= e0, "a column front only moves down");

        section("2.28 transitions: the run clock");
        TransitionRun tr2 = new TransitionRun();
        check(!tr2.active() && tr2.progress(0, true) == 1f, "idle: the scene is fully there");
        tr2.startIn(1000, TransitionStyle.CRT, 700, 1L);
        check(tr2.hold() && tr2.progress(1500, false) == 0f && tr2.hold(), "wake holds black while the screen is off");
        check(tr2.progress(3500, false) == 0f && !tr2.hold() && tr2.state == TransitionRun.RUN, "the hold ends after 2.5 s even if the screen never says on");
        check(Math.abs(tr2.progress(3850, false) - 0.5f) < 1e-5f, "then it runs for its own time");
        check(tr2.progress(5000, false) == 1f && tr2.state == TransitionRun.IDLE && !tr2.active(), "wake ends idle, the scene is fully there");
        tr2.startIn(0, TransitionStyle.TILES, 800, 1L);
        tr2.progress(100, true);
        check(tr2.state == TransitionRun.RUN && Math.abs(tr2.progress(500, true) - 0.5f) < 1e-5f, "the screen turning on starts it at once");
        tr2.startOut(0, TransitionStyle.GLITCH, TransitionStyle.SLEEP, 650, 1L);
        check(tr2.state == TransitionRun.RUN && tr2.surroundBlack() && !tr2.in() && tr2.running() && tr2.progress(325, true) == 0.5f, "sleep runs at once, black surround");
        check(tr2.progress(700, true) == 1f && tr2.ended() && tr2.progress(9999, true) == 1f && tr2.active() && !tr2.running(), "sleep stays ended, the scene is gone");
        tr2.cancel();
        check(!tr2.active(), "a key cancels it");
        tr2.startOut(0, TransitionStyle.FADE, TransitionStyle.LEAVE, 450, 1L);
        check(!tr2.surroundBlack() && tr2.fadeLeave() && tr2.durationMs() == 450, "leaving keeps the system visible, FADE uses the view alpha");
        tr2.startOut(0, TransitionStyle.CRT, TransitionStyle.LEAVE, 700, 1L);
        check(!tr2.fadeLeave() && !tr2.surroundBlack(), "only FADE leaving uses the alpha");
    }
}
