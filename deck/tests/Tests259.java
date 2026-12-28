package com.nokoding.deck;

import static com.nokoding.deck.LogicTests.check;
import static com.nokoding.deck.LogicTests.section;

/** 2.59 night light: the colour, the ladder, the guided test, the schedule and bedtime, the commands, old settings, the overlay. */
final class Tests259 {
    private Tests259() {}

    private static boolean near(float a, double b) { return Math.abs(a - b) < 0.002; }

    static void run() {
        colours();
        overlay();
        commands();
        ladder();
        flow();
        gpu();
        plan();
        settings();
    }

    private static void colours() {
        section("2.59 night light colour");
        float[] m = NightColor.mult(2700);
        check(m[0] == 1f && near(m[1], 0.7339) && near(m[2], 0.4798), "2700 K matches Android's coefficients");
        m = NightColor.mult(4100);
        check(near(m[1], 0.8565) && near(m[2], 0.7229), "4100 K");
        m = NightColor.mult(2600);
        check(near(m[1], 0.7236) && near(m[2], 0.4596), "2600 K");
        m = NightColor.mult(1900);
        check(near(m[1], 0.55) && near(m[2], 0.12), "1900 K ends at G 0.55, B 0.12");
        m = NightColor.mult(6500);
        check(m[0] == 1f && near(m[1], 1) && near(m[2], 1), "6500 K is the normal picture");
        boolean mono = true, smooth = true, red = true;
        float[] last = NightColor.mult(1900);
        for (int k = 1901; k <= 6500; k++) {
            float[] v = NightColor.mult(k);
            if (v[1] < last[1] - 1e-6f || v[2] < last[2] - 1e-6f) mono = false;
            if (v[1] - last[1] > 0.0006f || v[2] - last[2] > 0.0012f) smooth = false;
            if (v[0] != 1f) red = false;
            last = v;
        }
        check(mono, "green and blue only rise with the temperature");
        check(smooth, "no jump at the joins");
        check(red, "red is always 1");
        check(NightColor.WARM_STEPS == 12 && NightColor.kelvinOfStep(0) == 4300 && NightColor.kelvinOfStep(12) == 1900
                && NightColor.kelvinOfStep(NightColor.stepOfKelvin(2700)) == 2700, "WARMTH is 12 steps from 4300 to 1900 K with 2700 on it");
    }

    /** What 2.58 painted at LOW, MEDIUM and HIGH: amber #FF9A3C plus a little black, as alpha and premultiplied colour. */
    private static float[] old(int s) {
        double amber = new double[]{.12, .20, .28}[s], extra = new double[]{.02, .05, .09}[s];
        double a = extra + amber * (1 - extra), k = amber * (1 - extra);
        return new float[]{(float) a, (float) k, (float) (k * 0x9A / 255), (float) (k * 0x3C / 255)};
    }

    private static void overlay() {
        section("2.59 the improved overlay");
        float[] t = new float[4];
        int[] kelvin = {3700, 3300, 2900};
        for (int s = 0; s < 3; s++) {
            float[] m = NightColor.mult(kelvin[s]), o = old(s);
            NightColor.tint(m, t);
            double now = NightColor.error(t[0], new double[]{t[1], t[2], t[3]}, m), was = NightColor.error(o[0], new double[]{o[1], o[2], o[3]}, m);
            check(now < was, kelvin[s] + " K scores better than the old overlay, raised black counted (" + now + " < " + was + ")");
            check(t[1] < o[1] && t[2] < o[2] && t[3] <= o[3], kelvin[s] + " K raises black less");
            check(t[2] / t[1] < o[2] / o[1], kelvin[s] + " K is redder, less golden");
            double white = .2126 * (1 - t[0] + t[1]) + .7152 * (1 - t[0] + t[2]) + .0722 * (1 - t[0] + t[3]);
            double before = .2126 * (1 - o[0] + o[1]) + .7152 * (1 - o[0] + o[2]) + .0722 * (1 - o[0] + o[3]);
            check(white < before, kelvin[s] + " K is not brighter");
        }
        NightColor.tint(NightColor.mult(6500), t);
        check(NightColor.argb(t) == 0, "no night light draws nothing");
        NightColor.tint(NightColor.mult(1900), t);
        check(t[0] <= NightColor.ALPHA_MAX + 1e-6 && t[1] <= t[0] && t[2] <= t[0], "the warmest layer stays in its limits");
    }

    private static void commands() {
        section("2.59 matrix commands");
        String one = NightColor.matrix(1f, 0.7339f, 0.4798f);
        check(one.equals("service call SurfaceFlinger 1015 i32 1 f 1.0000 f 0 f 0 f 0 f 0 f 0.7339 f 0 f 0 f 0 f 0 f 0.4798 f 0 f 0 f 0 f 0 f 1"), "row major 4x4 with a diagonal");
        java.util.Locale was = java.util.Locale.getDefault();
        java.util.Locale.setDefault(java.util.Locale.GERMANY);
        check(one.equals(NightColor.matrix(1f, 0.7339f, 0.4798f)), "a comma locale does not change the numbers");
        java.util.Locale.setDefault(was);
        check(NightColor.matrix(1.1f, 1f, 1f) == null && NightColor.matrix(1f, -0.1f, 1f) == null && NightColor.matrix(1f, 1f, Float.NaN) == null, "a number outside 0 to 1 gives no command");
        check(NightColor.RESET.equals("service call SurfaceFlinger 1015 i32 0"), "the reset");
        float[] id = {1, 1, 1}, warm = NightColor.mult(2700);
        String in = NightColor.fade(id, warm, 16), out = NightColor.fade(warm, id, 16);
        check(in.split("service call").length == 17 && in.endsWith(NightColor.matrix(warm[0], warm[1], warm[2])) && in.contains("sleep"), "a fade is one line of 16 calls with sleeps");
        check(out.endsWith(NightColor.RESET), "a fade out ends on the reset");
        check(NightColor.fade(id, warm, 99).split("service call").length == NightColor.MAX_STEPS + 1, "20 steps at most");
        check(AdbShellGuard.check(in) == null, "the shell guard has nothing against it");
        String ok = "Result: Parcel(NULL)";
        check(NightColor.accepted(ok, 1) && NightColor.accepted(ok + "\n" + ok, 2), "taken");
        check(!NightColor.accepted("Result: Parcel(Error: 0xffffffffffffffff \"Operation not permitted\")", 1), "refused is read from the text");
        check(!NightColor.accepted("service: Service SurfaceFlinger does not exist", 1) && !NightColor.accepted("(NO OUTPUT)", 1)
                && !NightColor.accepted(ok, 2) && !NightColor.accepted(null, 1) && !NightColor.accepted("Result: Parcel(ffffffff '....')", 1), "anything else is not a yes");
    }

    private static void ladder() {
        section("2.59 the ladder of methods");
        int m = NightLadder.MATRIX, d = NightLadder.DISPLAY, o = NightLadder.OVERLAY, a = NightLadder.AUTO;
        check(NightLadder.pick(a, 0, true, true, false) == o, "never tested: the overlay");
        check(NightLadder.pick(a, m, true, true, false) == m && NightLadder.pick(a, d, true, true, false) == d, "AUTO takes what got the yes");
        check(NightLadder.pick(a, m, false, true, false) == o, "no adb: a method nobody confirmed is not used");
        check(NightLadder.pick(m, d, true, true, false) == o && NightLadder.needsTest(m, d), "2.60: a method picked by hand without a yes is not used");
        check(NightLadder.pick(m, 0, true, true, false) == o && NightLadder.pick(d, 0, true, true, false) == o && NightLadder.needsTest(d, 0), "2.60: nor without any test");
        check(NightLadder.pick(m, m, true, false, false) == m && NightLadder.pick(d, d, false, true, false) == d && !NightLadder.needsTest(m, NightLadder.MATRIX_CHIP), "a picked method with a yes is used");
        check(NightLadder.pick(d, d, true, false, false) == o && NightLadder.pick(o, m, true, true, false) == o, "a lost method or OVERLAY");
        check(NightLadder.pick(a, m, true, true, true) == o && NightLadder.pick(d, d, true, true, true) == o, "the box's own night light is left alone");
        check(NightLadder.displayKelvin(1900, 1f) == 2596 && NightLadder.displayKelvin(2700, 1f) == 2700 && NightLadder.displayKelvin(2700, 0f) == 4082
                && NightLadder.stops(1900) && !NightLadder.stops(2700), "night display is held in Android's range");
    }

    private static void flow() {
        section("2.59 the night light test");
        int m = NightLadder.MATRIX, d = NightLadder.DISPLAY;
        NightTest t = new NightTest(new int[]{m, d}, 0);
        check(t.state() == NightTest.APPLY && t.method() == m, "starts with the matrix");
        t.yes();
        check(t.chosen == 0, "a yes before the picture is on does not count");
        t.applied(0, true, 100);
        t.tick(15_099);
        check(t.state() == NightTest.ASK && t.secondsLeft(100) == 15, "asks for 15 seconds");
        t.tick(15_100);
        check(t.state() == NightTest.APPLY && t.method() == d, "no answer goes on");
        t.applied(0, true, 16_000);
        check(t.state() == NightTest.APPLY, "a late answer of the first is ignored");
        t.applied(1, true, 16_000);
        t.yes();
        check(t.state() == NightTest.DONE && t.chosen == d && t.shown == 2, "the first yes is kept");
        t = new NightTest(new int[]{m, d}, 0);
        t.applied(0, false, 1);
        check(t.method() == d, "a refusal goes on");
        t.applied(1, true, 2);
        t.skip(3);
        check(t.state() == NightTest.DONE && t.chosen == 0 && !t.stopped && t.shown == 1, "RIGHT past the last: nothing chosen");
        t = new NightTest(new int[]{m, d}, 0);
        t.tick(NightTest.APPLY_MS);
        check(t.method() == d, "a switching that never answers goes on");
        t.stop();
        check(t.stopped && t.state() == NightTest.DONE && t.method() == 0, "BACK stops");
        check(new NightTest(new int[0], 0).state() == NightTest.DONE, "nothing to test");
    }

    private static void gpu() {
        section("2.60 night light round a display chip that darkens");
        int g = NightLadder.MATRIX_GPU, c = NightLadder.MATRIX_CHIP, x = NightLadder.DISPLAY_CHIP, m = NightLadder.MATRIX, d = NightLadder.DISPLAY;
        check(NightLadder.base(g) == m && NightLadder.base(c) == m && NightLadder.base(x) == d && NightLadder.base(NightLadder.OVERLAY) == 0 && NightLadder.base(0) == 0, "what each one is underneath");
        check(NightLadder.fix(g) == NightLadder.FIX_GPU && NightLadder.fix(c) == NightLadder.FIX_CHIP && NightLadder.fix(x) == NightLadder.FIX_CHIP && NightLadder.fix(m) == 0 && NightLadder.fix(d) == 0, "and the switch it needs");
        check(NightLadder.tested(x) == x && NightLadder.tested(7) == 0 && NightLadder.tested(3) == 0, "only real methods can be saved");
        check(NightLadder.pick(NightLadder.AUTO, g, true, true, false) == m && NightLadder.pick(NightLadder.AUTO, x, true, true, false) == d && NightLadder.pick(NightLadder.AUTO, g, false, true, false) == NightLadder.OVERLAY, "AUTO uses it, without adb the overlay");
        java.util.HashSet<String> names = new java.util.HashSet<>();
        for (int t : NightLadder.candidates(true, true)) names.add(NightLadder.label(t));
        check(names.size() == 5 && NightLadder.candidates(true, true)[0] == g && NightLadder.candidates(true, false).length == 3 && NightLadder.candidates(false, true).length == 1 && NightLadder.candidates(false, false).length == 0, "five ways with adb and the grant, each with its own name");
        check(NightLadder.gpuCommand(NightLadder.FIX_GPU, true).equals("service call SurfaceFlinger 1008 i32 1") && NightLadder.gpuCommand(NightLadder.FIX_GPU, false).endsWith(" 0"), "SurfaceFlinger's switch");
        for (int f = 1; f <= 2; f++) for (boolean on : new boolean[]{true, false}) check(AdbShellGuard.check(NightLadder.gpuCommand(f, on)) == null && AdbArgs.checkShell(NightLadder.gpuCommand(f, on)) == null, "the shell guard lets the GPU switch through");
        check(NightLadder.gpuTaken(1, true, "Result: Parcel(NULL)") && !NightLadder.gpuTaken(1, true, "Result: Parcel(Error: 0xffffffffffffffff \"Operation not permitted\")"), "taken or refused");
        check(NightLadder.gpuTaken(2, true, "1\n") && NightLadder.gpuTaken(2, false, "0") && !NightLadder.gpuTaken(2, true, "Failed to set property\n") && !NightLadder.gpuTaken(2, true, "") && !NightLadder.gpuTaken(2, true, null), "the property is read back");
        check(NightColor.matrix(1f, 0.5f, 0.25f, 4f).contains("f 4.0000 f 0 f 0 f 0 f 0 f 2.0000 ") && NightColor.matrix(1f, 1f, 1f, 17f) == null && NightColor.matrix(1f, 1f, 1f, Float.NaN) == null && NightColor.matrix(1f, 1f, 1f, 0.5f) == null, "a boost scales all three");
        String f = NightColor.fade(new float[]{1, 1, 1}, NightColor.mult(2700), 16, 2f);
        check(f.endsWith(NightColor.matrix(1f, NightColor.mult(2700)[1], NightColor.mult(2700)[2], 2f)) && NightColor.fade(NightColor.mult(2700), new float[]{1, 1, 1}, 16, 2f).endsWith(NightColor.RESET), "a boosted fade ends right, and off is the plain reset");
        NightTest t = new NightTest(new int[]{m, d}, 0);
        check(!t.brighter(1, 0), "nothing to brighten before the picture");
        t.applied(0, true, 0);
        check(t.brighter(1, 10_000) && t.boost == 1 && t.secondsLeft(10_000) == 15, "UP brightens and gives the time back");
        check(t.brighter(-1, 10_000) && !t.brighter(-1, 10_000) && t.boost == 0, "DOWN stops at the plain matrix");
        for (int i = 0; i < 20; i++) t.brighter(1, 10_000);
        check(t.boost == NightColor.BOOSTS.length - 1, "UP stops at 16 times");
        t.skip(10_000);
        t.applied(1, true, 10_000);
        check(t.boost == 0 && !t.brighter(1, 10_000), "the next one starts plain, and NIGHT DISPLAY has nothing to turn");
    }

    private static int at(int h, int m) { return h * 60 + m; }

    private static void plan() {
        section("2.59 schedule and bedtime");
        int s = at(22, 0), e = at(7, 0);
        check(NightPlan.ramp(at(21, 40), s, e, 20) == 0f && near(NightPlan.ramp(at(21, 50), s, e, 20), 0.5) && NightPlan.ramp(s, s, e, 20) == 1f, "warms over the 20 minutes before the start");
        check(NightPlan.ramp(0, s, e, 20) == 1f && NightPlan.ramp(e - 1, s, e, 20) == 1f, "through midnight");
        check(near(NightPlan.ramp(at(7, 10), s, e, 20), 0.5) && NightPlan.ramp(at(7, 20), s, e, 20) == 0f, "cools over the 20 minutes after the end");
        check(NightPlan.ramp(at(21, 50), s, e, 0) == 0f && NightPlan.ramp(s, s, e, 0) == 1f, "Reduce effects has no ramp");
        check(NightPlan.ramp(at(23, 50), 10, e, 20) == 0f && near(NightPlan.ramp(0, 10, e, 20), 0.5), "a ramp that crosses midnight");
        check(NightPlan.ramp(100, 100, 100, 20) == 0f && !NightPlan.inWindow(100, 100, 100, 20), "start equal to end is no window");
        check(NightPlan.inWindow(at(21, 40), s, e, 20) && NightPlan.inWindow(at(7, 19), s, e, 20) && !NightPlan.inWindow(at(7, 20), s, e, 20), "on from the first step to the last");
        NightPlan.Target t = NightPlan.target(true, false, true, at(21, 50), s, e, 20, 2700, -1, 1900);
        check(near(t.level, 0.5) && t.moving && near(t.mult[2], 1 - (1 - 0.4798) / 2), "half way there is half the change");
        t = NightPlan.target(true, true, true, at(12, 0), s, e, 20, 2700, -1, 1900);
        check(t.level == 1f && !t.moving && t.kelvin == 2700, "by hand it is full at once");
        check(NightPlan.target(false, true, false, 0, s, e, 20, 2700, at(23, 0), 1900).level == 0f, "off is off");
        int bed = at(23, 30);
        check(NightPlan.target(true, false, true, at(23, 0), s, e, 20, 2700, bed, 1900).kelvin == 2700, "before bedtime");
        t = NightPlan.target(true, false, true, at(23, 20), s, e, 20, 2700, bed, 1900);
        check(t.kelvin == 2300 && t.moving, "bedtime comes on over 20 minutes");
        check(NightPlan.target(true, false, true, at(2, 0), s, e, 20, 2700, bed, 1900).kelvin == 1900, "and holds past midnight");
        check(NightPlan.target(true, true, false, at(2, 0), s, e, 20, 2700, at(1, 0), 1900).kelvin == 1900, "a bedtime after midnight");
        check(NightPlan.target(true, true, false, at(12, 0), s, e, 20, 2700, bed, 1900).kelvin == 2700, "back to the first value in the day");
        check(NightPlan.target(true, true, false, at(2, 0), s, e, 20, 1900, bed, 3000).kelvin == 1900, "bedtime is never less warm");
        check(NightPlan.nextMs(true, 0, 0, true, s, e, 20, -1) == 30_000, "a step every 30 seconds in a ramp");
        check(NightPlan.nextMs(false, at(21, 38), 0, true, s, e, 20, -1) == 120_500, "wakes for the ramp's start");
        check(NightPlan.nextMs(false, at(12, 0), 0, true, s, e, 20, -1) == 300_000, "and looks every 5 minutes at most");
        check(NightPlan.BED_TIMES.length == 16 && NightPlan.BED_TIMES[0] == -1 && NightPlan.BED_TIMES[1] == at(20, 0) && NightPlan.BED_TIMES[15] == at(3, 0), "BEDTIME is OFF or 20:00 to 03:00");
    }

    private static DimConfig load(final java.util.Map<String, Integer> m) {
        return DimConfig.load(new DimConfig.Src() {
            @Override public int getInt(String k, int d) { Integer v = m.get(k); return v == null ? d : v; }
            @Override public boolean getBoolean(String k, boolean d) { return d; }
        });
    }

    private static void settings() {
        section("2.59 old night light settings move over");
        java.util.HashMap<String, Integer> m = new java.util.HashMap<>();
        check(load(m).warmK == 2700 && load(m).nightWay == NightLadder.AUTO, "defaults");
        int[] want = {3700, 3300, 2900};
        for (int i = 0; i < 3; i++) {
            m.put(DimConfig.K_NIGHT_STR, i);
            check(load(m).warmK == want[i], "strength " + i + " becomes " + want[i] + " K");
        }
        m.put(DimConfig.K_NIGHT_METHOD, 1);
        check(load(m).nightWay == NightLadder.DISPLAY && NightLadder.pick(load(m).nightWay, load(m).nightTested, true, true, false) == NightLadder.OVERLAY, "NIGHT DISPLAY (TRY) stays picked");
        CcModel.Tile nt = CcModel.byId("q.nightlight");
        check(nt.section == CcModel.QUICK && nt.kind == CcModel.TOGGLE && !nt.needsService && CcPrefs.canHide(nt.id), "2.59.1: NIGHT LIGHT is a toggle in QUICK");
        java.util.List<String> q = new java.util.ArrayList<>();
        for (CcModel.Tile t : CcPrefs.parse("v3|q.battery,d.saver,q.bright,q.volume,q.sleep|q.sleep").order(CcModel.QUICK)) q.add(t.id);
        check(q.subList(0, 5).equals(java.util.Arrays.asList("q.battery", "d.saver", "q.bright", "q.nightlight", "q.volume")), "a saved layout gets it behind the brightness box: " + q);
        m.put(DimConfig.K_WARMTH, 2100);
        m.put(DimConfig.K_WAY, 0);
        check(load(m).warmK == 2100 && load(m).nightWay == NightLadder.AUTO, "new settings win over old ones");
    }
}
