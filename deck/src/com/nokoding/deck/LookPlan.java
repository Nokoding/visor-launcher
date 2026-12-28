package com.nokoding.deck;

/** 2.48 UNDIM ON MOVEMENT: when to look at the picture, how often, and when to say that it moved. Pure Java. */
final class LookPlan {
    private LookPlan() {}

    static final int OFF = 0, CASTING = 1, ALL = 2;
    static final String[] NAMES = {"OFF", "CASTING ONLY", "ALL APPS"};

    /**
     * The cast picture is looked at every few seconds, and "it moved" is sent at most once a second. 2.51.1: it was twice
     * a second, and on the user's box one look takes 580 ms, so the looks never stopped and slowed the cast down.
     */
    static final long CAST_EVERY_MS = 3000, CAST_MAX_MS = 15000, TELL_EVERY_MS = 1000;

    /** The wait until the next look at a cast: a look may take a twentieth of the time at most. */
    static long castInterval(long costMs) {
        return Math.max(CAST_EVERY_MS, Math.min(CAST_MAX_MS, costMs * 20));
    }
    /** Other apps: only in the last seconds before the dim and while dimmed, this far apart. */
    static final long WINDOW_MS = 8000, APPS_EVERY_MS = 2500, APPS_MAX_MS = 30000;
    /** A look that takes longer than this spaces the next ones out. */
    static final long SLOW_MS = 150, VERY_SLOW_MS = 500;

    static int mode(int m) { return m < OFF || m > ALL ? CASTING : m; }

    /** Is the cast picture looked at? Never with UNDIM ON MOVEMENT off or IDLE DIM TIME off. */
    static boolean castLooks(int mode, boolean idleDimOn) {
        return idleDimOn && mode(mode) != OFF;
    }

    static boolean tell(boolean moving, long now, long lastTold) {
        return moving && (now - lastTold >= TELL_EVERY_MS || now < lastTold);
    }

    /**
     * Is the screen of another app looked at now?
     * @param leftMs   time left before the dim (ignored while dimmed)
     * @param busy     media, a game, a scene or a prompt keeps the screen bright anyway
     * @param ownUp    Deck's own things are up: its home, the control center, a note, the code card, the cast screen
     */
    static boolean appsLook(int mode, boolean idleDimOn, boolean screenOn, boolean dimmed, long leftMs, boolean busy, boolean ownUp) {
        if (mode(mode) != ALL || !idleDimOn || !screenOn || busy || ownUp) return false;
        return dimmed || leftMs <= WINDOW_MS;
    }

    /** How long to sleep until the next time worth asking again. */
    static long appsSleep(boolean dimmed, long leftMs, long interval) {
        if (!dimmed && leftMs > WINDOW_MS) return leftMs - WINDOW_MS;
        return interval;
    }

    /** The time between looks, from what the last one cost and how many in a row were refused. */
    static long appsInterval(long costMs, int refusals) {
        long ms = costMs > VERY_SLOW_MS ? APPS_EVERY_MS * 4 : (costMs > SLOW_MS ? APPS_EVERY_MS * 2 : APPS_EVERY_MS);
        for (int i = 0; i < refusals && ms < APPS_MAX_MS; i++) ms *= 2;
        return Math.min(ms, APPS_MAX_MS);
    }
}
