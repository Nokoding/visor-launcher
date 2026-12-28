package com.nokoding.deck;

import java.util.Random;

/** 2.48: motion brings the picture back from idle dim. */
final class Tests248 {
    private Tests248() {}

    private static void check(boolean ok, String name) { LogicTests.check(ok, name); }

    private static final int W = MotionWatch.W, H = MotionWatch.H, N = MotionWatch.N;

    /** A page with some structure: a plain ground and blocks of other brightness. */
    private static int[] page(long seed) {
        Random r = new Random(seed);
        int[] g = new int[N];
        for (int i = 0; i < N; i++) g[i] = 30;
        for (int b = 0; b < 40; b++) {
            int x = r.nextInt(W - 3), y = r.nextInt(H - 2), v = 60 + r.nextInt(190);
            for (int dy = 0; dy < 2; dy++) for (int dx = 0; dx < 3; dx++) g[(y + dy) * W + x + dx] = v;
        }
        return g;
    }

    private static int[] rect(int[] in, int x, int y, int w, int h, int v) {
        int[] g = in.clone();
        for (int dy = 0; dy < h; dy++) for (int dx = 0; dx < w; dx++) g[(y + dy) * W + x + dx] = v;
        return g;
    }

    private static int[] scale(int[] in, double k, int c) {
        int[] g = new int[N];
        for (int i = 0; i < N; i++) g[i] = Math.max(0, Math.min(255, (int) Math.round(in[i] * k) + c));
        return g;
    }

    /** The answers to a run of pictures, as 1 for moving. */
    private static String run(int[]... frames) {
        MotionWatch m = new MotionWatch();
        StringBuilder s = new StringBuilder();
        for (int[] f : frames) s.append(m.look(f, 1f, null) ? '1' : '0');
        return s.toString();
    }

    static void run() {
        LogicTests.section("2.48 moving or still");
        int[] p = page(1);
        check(run(p, p, p).equals("000"), "the same picture is still");
        int[] cur = rect(p, 5, 5, 1, 1, 250);
        check(run(p, cur, p, cur, p).equals("00000"), "a blinking cursor");
        int[] c1 = rect(p, 28, 0, 3, 1, 200), c2 = rect(p, 28, 0, 3, 1, 90);
        check(run(c1, c2, c1).equals("000"), "a clock in the corner");
        int[] s1 = rect(p, 12, 6, 5, 4, 220), s2 = rect(p, 12, 6, 5, 4, 80);
        check(run(s1, s2, s1, s2, s1, s2, s1).equals("0110000"), "a big spinner counts twice and is then ignored");
        check(run(p, rect(p, 2, 2, 4, 3, 240)).equals("01"), "2 percent of the screen is movement");
        check(run(p, rect(p, 2, 2, 5, 2, 240)).equals("00"), "less than that is not");

        int[] tall = new int[N * 3];
        Random r = new Random(7);
        for (int y = 0; y < H * 3; y += 2) {
            int len = 8 + r.nextInt(20);
            for (int x = 2; x < 2 + len; x++) tall[y * W + x] = 150 + r.nextInt(80);
        }
        int[][] scroll = new int[6][];
        for (int i = 0; i < 6; i++) scroll[i] = java.util.Arrays.copyOfRange(tall, i * 3 * W, i * 3 * W + N);
        check(run(scroll).equals("011111"), "scrolling keeps counting");
        check(run(p, page(2)).equals("01"), "a page change");
        int[] white = scale(page(3), 0.3, 180), dark = page(4);
        check(run(white, dark).equals("01") && run(dark, white).equals("01"), "a page change between a light and a dark page");
        check(run(p, rect(new int[N], 0, 0, W, H, 128)).equals("01"), "a change to a flat grey is movement");

        check(run(p, scale(p, 0.8, 0), scale(p, 0.55, 0), scale(p, 0.35, 0), scale(p, 0.35, 0)).equals("00000"), "an even fade down");
        check(run(scale(p, 0.35, 0), scale(p, 0.7, 0), p).equals("000"), "and back up");
        check(run(p, scale(p, 0.55, 30), p).equals("000"), "the night tint over it");
        check(run(p, scale(rect(p, 3, 3, 10, 8, 240), 0.35, 0)).equals("01"), "a change that comes with a fade is still seen");

        int[] noisy = p.clone(), noisy2 = p.clone();
        for (int i = 0; i < N; i++) {
            noisy[i] = Math.max(0, p[i] + r.nextInt(9) - 4);
            noisy2[i] = Math.max(0, p[i] + r.nextInt(9) - 4);
        }
        check(run(noisy, noisy2, p, noisy).equals("0000"), "noise from video compression");
        check(run(p, new int[N], new int[N], p).equals("0000"), "a black protected frame, and coming back from it");

        boolean[] mask = new boolean[N];
        for (int y = 14; y < H; y++) for (int x = 8; x < 24; x++) mask[y * W + x] = true;
        MotionWatch m = new MotionWatch();
        check(!m.moving(p, rect(p, 8, 14, 16, 4, 250), mask, 1f) && m.moving(p, rect(p, 8, 4, 16, 4, 250), mask, 1f), "a masked area is left out");
        check(MotionWatch.step(1f) == 10 && MotionWatch.step(0.35f) == 4 && MotionWatch.step(0.05f) == 3, "the step shrinks with the dim");
        int[] dim = scale(p, 0.35, 0), dim2 = scale(rect(p, 4, 4, 8, 6, 180), 0.35, 0);
        m = new MotionWatch();
        m.look(dim, 0.35f, null);
        check(m.look(dim2, 0.35f, null), "movement is seen on a dimmed screen");
        m.reset();
        check(!m.look(p, 1f, null), "after a reset the first picture is only kept");

        int[] px = new int[128 * 72], g = new int[N];
        java.util.Arrays.fill(px, 0xFF808080);
        px[0] = 0xFF000000;
        MotionWatch.grid(px, 128, 72, g);
        check(g[0] == 120 && g[1] == 128 && g[N - 1] == 128, "the grid averages");

        LogicTests.section("2.48 reply polls stay out of LINK LOG");
        check(LinkLogFmt.quietPoll("GET", "/replies", 200), "a good poll is not listed");
        check(!LinkLogFmt.quietPoll("GET", "/replies", 401) && !LinkLogFmt.quietPoll("POST", "/replies/ack", 200)
                && !LinkLogFmt.quietPoll("POST", "/note", 200) && !LinkLogFmt.quietPoll("GET", "/ping", 200), "everything else is");

        LogicTests.section("2.48 looking at other apps");
        check(LookPlan.appsLook(LookPlan.ALL, true, true, true, 0, false, false) && LookPlan.appsLook(LookPlan.ALL, true, true, false, 8000, false, false),
                "while dimmed and in the last seconds before");
        check(!LookPlan.appsLook(LookPlan.ALL, true, true, false, 8001, false, false), "not earlier");
        check(!LookPlan.appsLook(LookPlan.CASTING, true, true, true, 0, false, false) && !LookPlan.appsLook(LookPlan.OFF, true, true, true, 0, false, false)
                && !LookPlan.appsLook(LookPlan.ALL, false, true, true, 0, false, false) && !LookPlan.appsLook(LookPlan.ALL, true, false, true, 0, false, false),
                "never unless ALL APPS, the idle dim and the screen are on");
        check(!LookPlan.appsLook(LookPlan.ALL, true, true, true, 0, true, false) && !LookPlan.appsLook(LookPlan.ALL, true, true, true, 0, false, true),
                "not over Visor's own things or while something keeps the screen bright");
        check(LookPlan.appsSleep(false, 60000, 2500) == 52000 && LookPlan.appsSleep(false, 5000, 2500) == 2500 && LookPlan.appsSleep(true, 0, 5000) == 5000,
                "sleeps until the last seconds");
        check(LookPlan.appsInterval(60, 0) == 2500 && LookPlan.appsInterval(200, 0) == 5000 && LookPlan.appsInterval(900, 0) == 10000, "a slow box looks less often");
        check(LookPlan.appsInterval(60, 1) == 5000 && LookPlan.appsInterval(60, 2) == 10000 && LookPlan.appsInterval(60, 8) == 30000, "refusals back off");
        DimIdle d = new DimIdle();
        d.config(2, 1000);
        check(d.left(1000) == 60000 && d.left(53000) == 8000 && d.left(99000) == 0, "time left before the dim");

        String look = Tests247Notes.source("AppLook.java"), cast = Tests247Notes.source("CastLook.java"), build = Tests247Notes.source("../../../../tools/build.sh"),
                xml = Tests247Notes.source("../../../../res/xml/ps_service.xml");
        if (look != null && cast != null) {
            for (String bad : new String[]{"compress(", "FileOutputStream", "openFileOutput", "java.io.File", "java.net", "android.util.Log", "sendBroadcast", "MediaStore"}) {
                check(!look.contains(bad) && !cast.contains(bad), "a look never saves, logs or sends a picture: no " + bad);
            }
        }
        if (build != null && xml != null) {
            check(xml.contains("android:canTakeScreenshot=\"true\"") && build.contains("/android:canTakeScreenshot=/d"), "the public build loses the screenshot capability");
        }

        LogicTests.section("2.48 when to look and tell");
        check(LookPlan.castLooks(LookPlan.CASTING, true) && LookPlan.castLooks(LookPlan.ALL, true) && !LookPlan.castLooks(LookPlan.OFF, true)
                && !LookPlan.castLooks(LookPlan.ALL, false), "no looks with the row or the idle dim off");
        check(LookPlan.tell(true, 5000, 3900) && !LookPlan.tell(true, 5000, 4100) && !LookPlan.tell(false, 9000, 0), "told at most once a second");
        check(DimConfig.load(Tests248.src(null)).undim == LookPlan.CASTING && DimConfig.load(src(2)).undim == LookPlan.ALL
                && DimConfig.load(src(9)).undim == LookPlan.CASTING, "CASTING ONLY by default");
    }

    private static DimConfig.Src src(final Integer undim) {
        return new DimConfig.Src() {
            @Override public int getInt(String k, int d) { return DimConfig.K_UNDIM.equals(k) && undim != null ? undim : d; }
            @Override public boolean getBoolean(String k, boolean d) { return d; }
        };
    }
}
