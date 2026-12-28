package com.nokoding.deck;

/**
 * 2.31 night light schedule: simple minute of the day logic. Pure Java.
 *
 * The schedule is OFF, or a start and an end time. The end may be earlier than the start (22:00 to 07:00 crosses
 * midnight). The schedule only turns night light on at the start and off at the end: a manual switch in between stays
 * until the next start or end.
 */
final class DimSchedule {
    private DimSchedule() {}

    static final int DAY = 1440;
    /** START choices 18:00 to 02:00 and END choices 04:00 to 10:00, every 30 minutes. */
    static final int[] STARTS = build(18 * 60, 26 * 60);
    static final int[] ENDS = build(4 * 60, 10 * 60);
    static final int START_DEFAULT = 22 * 60, END_DEFAULT = 7 * 60;

    private static int[] build(int from, int to) {
        int n = (to - from) / 30 + 1;
        int[] o = new int[n];
        for (int i = 0; i < n; i++) o[i] = (from + i * 30) % DAY;
        return o;
    }

    static int minuteOfDay(int hour, int minute) { return norm(hour * 60 + minute); }

    static int norm(int m) { int r = m % DAY; return r < 0 ? r + DAY : r; }

    /** True while the clock is inside the night window. A start equal to the end means no window. */
    static boolean isNight(int nowMin, int startMin, int endMin) {
        int n = norm(nowMin), s = norm(startMin), e = norm(endMin);
        if (s == e) return false;
        return s < e ? (n >= s && n < e) : (n >= s || n < e);
    }

    /** 1 when the schedule turned on since last time, -1 when it turned off, 0 for no change. */
    static int change(boolean wasNight, boolean isNight) { return wasNight == isNight ? 0 : (isNight ? 1 : -1); }

    /** "22:00" */
    static String clock(int min) {
        int m = norm(min);
        int h = m / 60, mm = m % 60;
        return (h < 10 ? "0" : "") + h + ":" + (mm < 10 ? "0" : "") + mm;
    }

    /** The index of the choice nearest to a minute of the day (the day wraps, so 00:10 is near 23:50). */
    static int nearest(int[] choices, int min) {
        int best = 0, bd = Integer.MAX_VALUE;
        int m = norm(min);
        for (int i = 0; i < choices.length; i++) {
            int d = Math.abs(choices[i] - m);
            d = Math.min(d, DAY - d);
            if (d < bd) { bd = d; best = i; }
        }
        return best;
    }

    /** Milliseconds until the next start or end, at least 1000, at most one day. */
    static long msToNextEdge(int nowMin, int nowSec, int startMin, int endMin) {
        int n = norm(nowMin);
        int toS = norm(startMin - n), toE = norm(endMin - n);
        if (toS == 0) toS = DAY;
        if (toE == 0) toE = DAY;
        int m = Math.min(toS, toE);
        long ms = m * 60000L - nowSec * 1000L;
        return ms < 1000 ? 1000 : ms;
    }

    static String windowText(boolean on, int startMin, int endMin) {
        return on ? clock(startMin) + " TO " + clock(endMin) : "OFF";
    }
}
