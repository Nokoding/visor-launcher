package com.nokoding.deck;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;

/** 2.52: the RESOLUTION values, CAST CHECK's verdict, PICTURE TIMING's pacing and what the last cast says. */
final class Tests252 {
    private Tests252() {
    }

    private static final long MS = 1_000_000L;

    private static void check(boolean ok, String what) {
        LogicTests.check(ok, what);
    }

    static void run() throws IOException {
        modes();
        verdict();
        pacing();
        lastCast();
        clips();
    }

    private static void modes() {
        LogicTests.section("2.52 RESOLUTION");
        check(AirConfig.res(false, false) == AirConfig.RES_720P60 && AirConfig.res(false, true) == AirConfig.RES_720P60
                && AirConfig.res(true, false) == AirConfig.RES_1080P30 && AirConfig.res(true, true) == AirConfig.RES_1080P60, "a saved 720P or 1080P keeps its meaning");
        boolean back = true;
        for (int m = 0; m < 3; m++) back &= AirConfig.res(AirConfig.resHd(m), AirConfig.resSixty(m)) == m;
        check(back && AirConfig.RES_NAMES.length == 3, "three values, saved and read back");
        check(AirConfig.airFps(false, false) == 60 && AirConfig.airFps(true, false) == 30 && AirConfig.airFps(true, true) == 60, "AirPlay is told what the row says");
        check(MiceWfd.videoFormats(AirConfig.RES_720P60).equals("30 00 02 02 00008461 00000000 00000000 00 0000 0000 00 none none, 01 02 00008461 00000000 00000000 00 0000 0000 00 none none"), "720P 60 offers exactly what 2.51.1 did");
        check(MiceWfd.videoFormats(AirConfig.RES_1080P30).equals("38 00 02 04 000194E1 00000000 00000000 00 0000 0000 00 none none, 01 04 000194E1 00000000 00000000 00 0000 0000 00 none none"), "1080P 30 too");
        check(MiceWfd.videoFormats(AirConfig.RES_1080P60).equals("40 00 02 10 000195E1 00000000 00000000 00 0000 0000 00 none none, 01 10 000195E1 00000000 00000000 00 0000 0000 00 none none"), "1080P 60: CEA bit 8 native, level 4.2");
        check(MiceWfd.CEA_1080P60 == (MiceWfd.CEA_1080 | 1 << 8), "and the modes of 1080P 30 besides");
        MiceWfd w = new MiceWfd(AirConfig.RES_1080P60, 19000, "Visor");
        w.on(message("wfd_video_formats: 40 00 02 10 00000100 00000000 00000000 00 0000 0000 00 none none\r\n"));
        check(w.width == 1920 && w.height == 1080 && w.fps == 60, "a computer that picks bit 8 is read as 1080p60");
    }

    private static MiceRtsp.Message message(String body) {
        byte[] b = MiceRtsp.request("SET_PARAMETER", "rtsp://localhost/wfd1.0", 3, "", body).getBytes();
        MiceRtsp p = new MiceRtsp();
        p.feed(b, b.length);
        return p.next();
    }

    private static long[] flat(int n, long value) {
        long[] a = new long[n];
        java.util.Arrays.fill(a, value);
        return a;
    }

    private static void verdict() {
        LogicTests.section("2.52 CAST CHECK verdict");
        check(CastCheckVerdict.verdict(60, 90, 1, 100) == CastCheckVerdict.OK, "one and a half times the rate and 1 percent late passes");
        check(CastCheckVerdict.verdict(60, 89.9, 0, 100) == CastCheckVerdict.TIGHT, "just under that speed is TIGHT");
        check(CastCheckVerdict.verdict(60, 200, 2, 100) == CastCheckVerdict.TIGHT, "more than 1 percent late is not OK");
        check(CastCheckVerdict.verdict(60, 200, 6, 100) == CastCheckVerdict.TOO_MUCH && CastCheckVerdict.verdict(60, 59, 0, 100) == CastCheckVerdict.TOO_MUCH, "much lateness or too slow is TOO MUCH");
        check(CastCheckVerdict.verdict(30, 0, 0, 80) == CastCheckVerdict.TOO_MUCH && CastCheckVerdict.verdict(30, 90, 0, 0) == CastCheckVerdict.TOO_MUCH, "a decoder that did nothing");
        long[] after = flat(180, 40 * MS);
        check(CastCheckVerdict.late(after, 180, 16 * MS) == 0, "a steady delay is the decoder's own, however large, not lateness");
        after[50] += 17 * MS;
        after[60] = Long.MIN_VALUE;
        check(CastCheckVerdict.late(after, 180, 16 * MS) == 2, "one picture time over, and one that never came");
        after = flat(180, 5 * MS);
        for (int i = 60; i < 180; i++) after[i] = (i - 60) * 4 * MS;
        check(CastCheckVerdict.late(after, 180, 16 * MS) > 100, "a decoder that falls further behind is late");
        for (int i = 0; i < CastCheckVerdict.WARM_UP; i++) after[i] = Long.MIN_VALUE;
        check(CastCheckVerdict.late(flat(10, Long.MIN_VALUE), 10, MS) == 0, "the warm up pictures do not count");
        int ok = CastCheckVerdict.OK, tight = CastCheckVerdict.TIGHT, no = CastCheckVerdict.TOO_MUCH;
        check(CastCheckVerdict.best(new int[] {ok, ok, ok}, 60) == AirConfig.RES_1080P60, "all pass: 1080P 60");
        check(CastCheckVerdict.best(new int[] {ok, ok, tight}, 60) == AirConfig.RES_720P60, "without it, 60 pictures before more pixels");
        check(CastCheckVerdict.best(new int[] {ok, ok, ok}, 50) == AirConfig.RES_1080P30 && CastCheckVerdict.bestLine(new int[] {ok, ok, ok}, 50).contains("50 HZ, SO 60 BRINGS NOTHING"), "a slow screen");
        check(!CastCheckVerdict.slow(59.94f) && !CastCheckVerdict.slow(60), "59.94 Hz is 60");
        check(CastCheckVerdict.best(new int[] {tight, tight, no}, 60) == AirConfig.RES_720P60 && CastCheckVerdict.best(new int[] {no, tight, no}, 60) == AirConfig.RES_1080P30, "nothing OK: the best TIGHT one");
        check(CastCheckVerdict.best(new int[] {no, no, no}, 60) == AirConfig.RES_720P60 && CastCheckVerdict.bestLine(new int[] {no, no, no}, 60).startsWith("NO MODE PASSED"), "nothing at all: the lightest");
        check(CastCheckVerdict.modeLine(ok, 151.6, 12, 0, 170).equals("OK. 152 PICTURES A SECOND FLAT OUT, DELAY 12 MS, 0 OF 170 LATE"), "the line");
    }

    /** Feeds a pacer pictures of a sender at this rate and says what it did with each. */
    private static long[] pace(CastPacer p, long[] arrive, long[] pts) {
        long[] at = new long[arrive.length];
        for (int i = 0; i < at.length; i++) at[i] = p.schedule(pts[i], arrive[i]);
        return at;
    }

    private static void pacing() {
        LogicTests.section("2.52 PICTURE TIMING SMOOTH");
        LogicTests.check(MiceReport.air(10000, 300, 299, 5_000_000, 180, 6, 40).equals("30 pictures a second in, 30 out, 4.0 Mbit, longest wait for one 180 ms, decoder 6 ms (worst 40)"), "the line about a running AirPlay mirror");
        for (int fps : new int[] {24, 30, 60}) {
            int n = fps * 5;
            long[] arrive = new long[n], pts = new long[n];
            for (int i = 0; i < n; i++) {
                pts[i] = 5_000_000 + i * 1_000_000L / fps;
                arrive[i] = 900 * MS + i * 1_000_000_000L / fps;
            }
            long[] at = pace(new CastPacer(), arrive, pts);
            boolean even = true;
            for (int i = 1; i < n; i++) even &= Math.abs(at[i] - at[i - 1] - 1_000_000_000L / fps) < MS / 100 && Math.abs(at[i] - arrive[i] - CastPacer.HOLD_NS) < MS / 100;
            check(even, "a steady stream at " + fps + " is held 70 ms and stays even");
        }
        // clumps of four at 60 a second: they arrive together, they are shown one picture apart
        CastPacer p = new CastPacer();
        long[] arrive = new long[240], pts = new long[240];
        for (int i = 0; i < 240; i++) {
            pts[i] = i * 16_667L;
            arrive[i] = 2000 * MS + (i / 4 * 4 + 3) * 16_667_000L + (i % 4) * 100_000L;
        }
        long[] at = pace(p, arrive, pts);
        boolean even = true, held = true;
        for (int i = 8; i < 240; i++) {
            even &= Math.abs(at[i] - at[i - 1] - 16_667_000L) < MS;
            held &= at[i] >= arrive[i] && at[i] - arrive[i] <= CastPacer.MOST_NS;
        }
        check(even && held, "clumps come out even and nothing is held past 150 ms");
        check(p.takeSkipped() == 0, "and nothing is skipped");

        // a gap: the screen stood still for three seconds
        p = new CastPacer();
        long t = 1000 * MS;
        for (int i = 0; i < 60; i++) p.schedule(i * 16_667L, t + i * 16_667_000L);
        long after = t + 4000 * MS;
        check(Math.abs(p.schedule(3_000_000, after) - after - CastPacer.HOLD_NS) < 2 * MS, "after a gap a picture is held the same 70 ms");

        // drifting clocks, both ways, for ten minutes
        for (int ppm : new int[] {-500, 500}) {
            p = new CastPacer();
            long most = 0, least = Long.MAX_VALUE;
            for (int i = 0; i < 36_000; i++) {
                long stamp = i * 16_667L;
                long now = 1000 * MS + stamp * 1000 + stamp * ppm / 1000;
                long due = p.schedule(stamp, now);
                if (due == CastPacer.SKIP) continue;
                most = Math.max(most, due - now);
                least = Math.min(least, due - now);
            }
            check(least > 60 * MS && most <= CastPacer.HOLD_NS + MS && p.takeSkipped() == 0, "a clock off by " + ppm + " in a million never builds up delay (" + least / MS + " to " + most / MS + " ms)");
        }

        // jumps in time stamps, forwards and back
        p = new CastPacer();
        for (int i = 0; i < 30; i++) p.schedule(i * 33_333L, t + i * 33_333_000L);
        long now = t + 30 * 33_333_000L;
        long due = p.schedule(90_000_000L, now);
        check(due >= now && due - now <= CastPacer.MOST_NS, "a jump forward starts again");
        now += 33_000_000L;
        due = p.schedule(5_000L, now);
        check(due >= now && due - now <= CastPacer.MOST_NS && Math.abs(due - now - CastPacer.HOLD_NS) < 2 * MS, "a jump back too");

        // late pictures: left off the screen, yet the screen never freezes
        p = new CastPacer();
        for (int i = 0; i < 60; i++) p.schedule(i * 16_667L, t + i * 16_667_000L);
        p.takeLate();
        int shown = 0, skipped = 0;
        long lastShown = t + 59 * 16_667_000L, longest = 0;
        for (int i = 60; i < 120; i++) {
            long when = t + i * 16_667_000L + 200 * MS;
            if (p.schedule(i * 16_667L, when) == CastPacer.SKIP) skipped++;
            else {
                shown++;
                longest = Math.max(longest, when - lastShown);
                lastShown = when;
            }
        }
        check(skipped > 30 && shown >= 5 && longest <= 320 * MS && p.takeSkipped() == skipped && p.takeLate() >= skipped, "late pictures are skipped, with one shown every tenth of a second (" + shown + " shown, " + skipped + " skipped)");
        // a random walk of trips never breaks the limit or goes back in time
        java.util.Random r = new java.util.Random(252);
        p = new CastPacer();
        boolean fine = true;
        long prev = 0, arrived = t;
        for (int i = 0; i < 20_000; i++) {
            arrived = Math.max(arrived, t + i * 16_667_000L + r.nextInt(130) * MS);
            long d = p.schedule(i * 16_667L, arrived);
            if (d == CastPacer.SKIP) continue;
            fine &= d >= arrived && d - arrived <= CastPacer.MOST_NS && d >= prev - CastPacer.MOST_NS;
            prev = d;
        }
        check(fine, "jitter of 130 ms: never before now, never more than 150 ms after");
    }

    /** A session at 60 pictures a second in which the screen moved for this many seconds. */
    private static CastLast session(int seconds, int rate) {
        CastLast c = new CastLast();
        c.format(1920, 1080, 60);
        for (int i = 0; i < seconds * rate; i++) c.picture(10_000 + i * 1000L / rate);
        return c;
    }

    private static void lastCast() {
        LogicTests.section("2.52 what the last cast says");
        CastLast c = session(30, 41);
        check(c.rate() >= 40 && c.rate() <= 42 && c.sentence().startsWith("THE COMPUTER SENT " + c.rate() + " OF 60 PICTURES"), "a slow sender: " + c.sentence());
        check(session(30, 60).sentence().contains("NOTHING KEPT GOING MISSING"), "a good one");
        check(session(60, 8).rate() == -1 && session(60, 8).sentence().contains("MOSTLY STILL"), "a still screen is not judged");
        c = session(30, 41);
        for (int i = 0; i < 9; i++) c.gap();
        check(c.sentence().equals("THE WI-FI LOST PICTURES 9 TIMES") && !c.decoderLoses(), "gaps are the network's");
        c = session(30, 60);
        for (int i = 0; i < 4; i++) c.full();
        c.window(8, 600);
        check(!c.decoderLoses() && c.sentence().contains("CANNOT TELL WHY"), "a full queue with a quick decoder is not blamed on the TV");
        c = session(30, 60);
        for (int i = 0; i < 4; i++) c.full();
        c.window(90, 600);
        check(c.decoderLoses() && c.sentence().contains("DECODER COULD NOT KEEP UP"), "with a slow one it is");
        check(CastLast.stepDown(AirConfig.RES_1080P60, true).equals("THIS TV KEEPS LOSING PICTURES AT 1080P 60, TRY 1080P 30")
                && CastLast.stepDown(AirConfig.RES_1080P30, true).endsWith("TRY 720P 60") && CastLast.stepDown(AirConfig.RES_720P60, true).isEmpty()
                && CastLast.stepDown(AirConfig.RES_1080P60, false).isEmpty(), "the step down line");
        String[] f = c.file(AirConfig.RES_1080P60).split("\n", -1);
        check(f.length >= 4 && f[0].equals("2") && f[1].startsWith("THIS TV KEEPS") && f[3].startsWith("1920X1080 AT 60, ") && f[3].contains("DECODER DELAY 90 MS"), "the file");
        check(c.worthKeeping() && !session(1, 60).worthKeeping(), "a session of a moment is not kept over the last real one");
        check(MiceReport.paced(null).isEmpty() && MiceReport.paced(new int[] {3, 1}).equals(", smooth: 3 late, 1 skipped"), "the LOG says late and skipped with SMOOTH only");
    }

    private static void clips() throws IOException {
        LogicTests.section("2.52 CAST CHECK clips");
        File dir = new File(System.getProperty("deck.src"), "../../../../assets/castcheck");
        long all = 0;
        String[] names = {"720p60.h264", "1080p30.h264", "1080p60.h264"};
        int[] pictures = {60, 30, 60};
        for (int i = 0; i < 3; i++) {
            byte[] d = Files.readAllBytes(new File(dir, names[i]).toPath());
            all += d.length;
            int[] at = CastCheckClip.split(d);
            check(at.length == pictures[i] + 1 && at[0] == 0 && at[at.length - 1] == d.length, names[i] + " is cut into " + pictures[i] + " pictures, a second of them");
        }
        check(all <= 700 * 1024, "together at most 700 KB (" + all / 1024 + " KB)");
    }
}
