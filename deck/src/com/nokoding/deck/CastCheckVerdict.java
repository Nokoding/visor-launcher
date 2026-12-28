package com.nokoding.deck;

import java.util.Arrays;
import java.util.Locale;

/**
 * 2.52 CAST CHECK: what the measured numbers mean. A mode passes when the decoder runs flat out at least one and a
 * half times as fast as the mode needs and at most one picture in a hundred is late at real speed. Pure Java. The
 * modes are AirConfig's three, in the same order.
 */
final class CastCheckVerdict {
    static final int OK = 0, TIGHT = 1, TOO_MUCH = 2;
    static final String[] NAMES = { "OK", "TIGHT", "TOO MUCH" };
    static final int[] RATE = { 60, 30, 60 };
    /** The first pictures of a fresh decoder are slow and say nothing. */
    static final int WARM_UP = 10;

    private CastCheckVerdict() {
    }

    /**
     * How many pictures came out late. after[i] is how long after its due time picture i came out, in ns, or
     * Long.MIN_VALUE when it never came. What every picture needs (the tenth quickest in a hundred) is the
     * decoder's own delay, and a picture is late when it takes one picture time more than that.
     */
    static int late(long[] after, int n, long periodNs) {
        long[] came = new long[n];
        int have = 0;
        for (int i = WARM_UP; i < n; i++) if (after[i] != Long.MIN_VALUE) came[have++] = after[i];
        Arrays.sort(came, 0, have);
        long usual = have == 0 ? 0 : came[have / 10];
        int late = 0;
        for (int i = WARM_UP; i < n; i++) if (after[i] == Long.MIN_VALUE || after[i] - usual > periodNs) late++;
        return late;
    }

    static int verdict(int rate, double flatOut, int late, int of) {
        if (of <= 0 || flatOut <= 0) return TOO_MUCH;
        if (flatOut >= 1.5 * rate && late * 100L <= of) return OK;
        if (flatOut >= rate && late * 100L <= 5L * of) return TIGHT;
        return TOO_MUCH;
    }

    /**
     * The best mode to name: the first that is OK, else the first that is TIGHT, else 720P 60, the lightest. On a
     * screen under 60 Hz the 60 brings nothing, so 1080P 30 comes first there.
     */
    static int best(int[] verdicts, float refresh) {
        int[] order = slow(refresh) ? new int[] { AirConfig.RES_1080P30, AirConfig.RES_1080P60, AirConfig.RES_720P60 }
                : new int[] { AirConfig.RES_1080P60, AirConfig.RES_720P60, AirConfig.RES_1080P30 };
        for (int want = OK; want <= TIGHT; want++) {
            for (int m : order) if (verdicts[m] == want) return m;
        }
        return AirConfig.RES_720P60;
    }

    static boolean slow(float refresh) {
        return refresh > 0 && refresh < 59f;
    }

    static String bestLine(int[] verdicts, float refresh) {
        int b = best(verdicts, refresh);
        String s = verdicts[b] == OK ? AirConfig.RES_NAMES[b] + " IS THE BEST THIS TV PASSED"
                : verdicts[b] == TIGHT ? "NOTHING PASSED WITH ROOM TO SPARE, AND " + AirConfig.RES_NAMES[b] + " CAME CLOSEST"
                : "NO MODE PASSED, AND " + AirConfig.RES_NAMES[b] + " IS THE LIGHTEST";
        if (slow(refresh)) s += ". THIS SCREEN RUNS AT " + Math.round(refresh) + " HZ, SO 60 BRINGS NOTHING HERE";
        return s;
    }

    static String modeLine(int verdict, double flatOut, int delayMs, int late, int of) {
        if (of <= 0 || flatOut <= 0) return NAMES[TOO_MUCH] + ". THE DECODER WOULD NOT RUN THIS";
        return String.format(Locale.ROOT, "%s. %.0f PICTURES A SECOND FLAT OUT, DELAY %d MS, %d OF %d LATE",
                NAMES[verdict], flatOut, delayMs, late, of);
    }
}
