package com.nokoding.deck;

/**
 * 2.29: keeps a flood of requests from filling the LINK LOG. At most LIMIT lines are let through in each WINDOW_MS. The rest are
 * counted, and the next line that gets through says how many were left out. Pure Java.
 */
final class LinkLogGate {
    static final int LIMIT = 20;
    static final long WINDOW_MS = 10_000;

    private long windowStart = Long.MIN_VALUE / 2;
    private int used, dropped;

    /** True when this line may be written. */
    synchronized boolean allow(long nowMs) {
        if (nowMs - windowStart >= WINDOW_MS || nowMs < windowStart) { windowStart = nowMs; used = 0; }
        if (used < LIMIT) { used++; return true; }
        dropped++;
        return false;
    }

    /** How many lines were left out since the last call. Resets the count. */
    synchronized int takeDropped() {
        int d = dropped;
        dropped = 0;
        return d;
    }
}
