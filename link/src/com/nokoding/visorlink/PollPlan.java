package com.nokoding.visorlink;

/**
 * 1.3: how long to wait before the next GET /replies. Fast while a repliable note is fresh, because the TV card waits 20
 * seconds for the ack. Slower after that, and not at all after an hour (the TV drops a queued reply then). It keeps asking
 * when the notification is gone, so the TV hears that the reply failed. Pure Java.
 */
final class PollPlan {
    static final long FAST_MS = 1500, MEDIUM_MS = 5000, SLOW_MS = 15000, BACKOFF_MAX_MS = 30000;
    static final long FRESH_MS = 60_000L, WARM_MS = 5 * 60_000L, GIVE_UP_MS = 60 * 60_000L;
    /** The CPU is held awake (LINK KEEP ALIVE) only this long after a repliable note. */
    static final long AWAKE_MS = 2 * 60_000L;
    static final long STOP = -1;

    private PollPlan() {}

    static long delay(long now, long lastRepliableAt, int failures) {
        if (lastRepliableAt < 0) return STOP;
        long age = now - lastRepliableAt;
        if (age >= GIVE_UP_MS) return STOP;
        long d = age < FRESH_MS ? FAST_MS : age < WARM_MS ? MEDIUM_MS : SLOW_MS;
        if (failures > 0) d = Math.max(d, Math.min(BACKOFF_MAX_MS, FAST_MS << Math.min(failures, 10)));
        return d;
    }

    static boolean holdAwake(long now, long lastRepliableAt) {
        return lastRepliableAt >= 0 && now - lastRepliableAt < AWAKE_MS;
    }
}
