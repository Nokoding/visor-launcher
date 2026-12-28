package com.nokoding.visorlink;

/**
 * Shares the TV's request budget between the two lanes. The TV answers 429 when one sender starts more than 10 requests in a
 * second. Packs (a preset has many files) use at most perWindow starts in any windowMs and wait for a free slot. Notes never
 * wait: a note start is only written down, so the next pack start makes room for it. Notes go first, packs yield.
 * Pure Java, the caller passes the clock.
 */
final class RateWindow {
    private static final int KEEP = 32;

    private final int perWindow;
    private final long windowMs;
    private final long[] starts = new long[KEEP];
    private int count;

    /** perWindow of 0 or less switches the pack waiting off (the JVM tests do that). */
    RateWindow(int perWindow, long windowMs) {
        this.perWindow = Math.min(perWindow, KEEP);
        this.windowMs = windowMs;
    }

    /** A note starts now. Never waits. */
    synchronized void noteStart(long nowMs) {
        insert(nowMs);
    }

    /**
     * A pack request wants to start. Returns how long to wait before it may (0 means start now) and reserves that start, so
     * the next caller counts it. The start time is the later of now and the moment the perWindow-th latest start leaves the window.
     */
    synchronized long packStart(long nowMs) {
        if (perWindow <= 0) return 0;
        long at = nowMs;
        if (count >= perWindow) {
            long gate = starts[count - perWindow] + windowMs;
            if (gate > at) at = gate;
        }
        insert(at);
        return at - nowMs;
    }

    /** How many starts are recorded inside the window that ends at nowMs. Only for tests and the status line. */
    synchronized int inWindow(long nowMs) {
        int n = 0;
        for (int i = 0; i < count; i++) if (starts[i] > nowMs - windowMs && starts[i] <= nowMs) n++;
        return n;
    }

    private void insert(long t) {
        if (count == KEEP) {
            System.arraycopy(starts, 1, starts, 0, KEEP - 1);
            count--;
        }
        int i = count;
        while (i > 0 && starts[i - 1] > t) {
            starts[i] = starts[i - 1];
            i--;
        }
        starts[i] = t;
        count++;
    }
}
