package com.nokoding.deck;

/**
 * 2.59 night light: how warm, when. Pure Java, the caller gives the clock as a minute of the day (with a fraction).
 *
 * - By schedule it warms over the 20 minutes before the start and cools over the 20 minutes after the end.
 * - By hand it is on or off at once (the screen fades it in 2 seconds).
 * - BEDTIME goes on to a second, warmer value from a chosen time until the morning, the schedule's END time.
 * With Reduce effects there are no 20 minute ramps, the changes come at the times themselves.
 */
final class NightPlan {
    private NightPlan() {}

    static final int RAMP_MIN = 20;
    static final long STEP_MS = 30_000, IDLE_MS = 300_000;
    /** BEDTIME choices: -1 is OFF, then 20:00 to 03:00 every 30 minutes. */
    static final int[] BED_TIMES = build();

    private static int[] build() {
        int[] o = new int[16];
        o[0] = -1;
        for (int i = 1; i < o.length; i++) o[i] = (20 * 60 + (i - 1) * 30) % DimSchedule.DAY;
        return o;
    }

    static int bedIndex(int minute) {
        for (int i = 0; i < BED_TIMES.length; i++) if (BED_TIMES[i] == minute) return i;
        return 0;
    }

    private static double wrap(double m) {
        double r = m % DimSchedule.DAY;
        return r < 0 ? r + DimSchedule.DAY : r;
    }

    /** 0 outside, 1 from start to end, a straight line over ramp minutes before the start and after the end. */
    static float ramp(double now, int start, int end, int ramp) {
        if (DimSchedule.norm(start) == DimSchedule.norm(end)) return 0f;
        double len = wrap(end - start), in = wrap(now - start);
        if (in < len) return 1f;
        if (ramp <= 0) return 0f;
        double before = wrap(start - now), after = in - len;
        double v = 0;
        if (before < ramp) v = 1 - before / ramp;
        if (after < ramp) v = Math.max(v, 1 - after / ramp);
        return (float) v;
    }

    /** The schedule's own on and off: on from the first warm step to the last. */
    static boolean inWindow(int now, int start, int end, int ramp) {
        return DimSchedule.norm(start) != DimSchedule.norm(end) && DimSchedule.isNight(now, start - ramp, end + ramp);
    }

    /** What the night light should be now. */
    static final class Target {
        /** 0 is off, 1 is the full warmth, between is a ramp. */
        float level;
        /** The warmth of this moment (before level). */
        int kelvin;
        final float[] mult = new float[3];
        /** True while a ramp runs, so the next step is due soon. */
        boolean moving;
    }

    static Target target(boolean on, boolean byHand, boolean schedule, double now, int start, int end, int ramp, int warmK, int bed, int bedK) {
        Target t = new Target();
        boolean timed = schedule && !byHand;
        t.level = !on ? 0f : (timed ? ramp(now, start, end, ramp) : 1f);
        float b = !on || bed < 0 ? 0f : ramp(now, bed, end, ramp);
        int second = Math.min(warmK, bedK);
        t.kelvin = Math.round(warmK + (second - warmK) * b);
        float[] w = NightColor.mult(warmK), s = NightColor.mult(second);
        for (int i = 0; i < 3; i++) t.mult[i] = 1f + (w[i] + (s[i] - w[i]) * b - 1f) * t.level;
        t.moving = on && ((timed && t.level > 0f && t.level < 1f) || (b > 0f && b < 1f));
        return t;
    }

    /** How long until the plan is looked at again. A step every 30 seconds in a ramp, else at the next edge, 5 minutes at most. */
    static long nextMs(boolean moving, int now, int sec, boolean schedule, int start, int end, int ramp, int bed) {
        if (moving) return STEP_MS;
        int[] edges = {schedule ? start - ramp : -1, schedule ? start : -1, schedule || bed >= 0 ? end : -1,
                schedule ? end + ramp : -1, bed >= 0 ? bed - ramp : -1};
        long best = IDLE_MS;
        for (int e : edges) {
            if (e == -1) continue;
            int m = DimSchedule.norm(e - now);
            if (m == 0) m = DimSchedule.DAY;
            best = Math.min(best, m * 60_000L - sec * 1000L + 500);
        }
        return Math.max(1000, best);
    }
}
