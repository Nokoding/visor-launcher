package com.nokoding.deck;

/**
 * 2.31 idle dim: the clock and the decision, with no Android types, so a fake clock can test it.
 *
 * After IDLE DIM TIME with no input the screen eases down, and any input brings it back. While something keeps the
 * screen busy (media playing, the wake scene, a game profile prompt) the idle clock stays at zero, so the countdown
 * starts when the busy thing ends, like SmartTube, which dims when paused and not while a video plays.
 */
final class DimIdle {
    static final int NONE = 0, DIM = 1, RESTORE = 2;
    /** IDLE DIM TIME choices in ms. 0 is OFF. */
    static final long[] TIME_MS = {0, 30000, 60000, 120000, 300000};
    static final String[] TIME_NAMES = {"OFF", "30 SECONDS", "1 MINUTE", "2 MINUTES", "5 MINUTES"};
    static final int TIME_DEFAULT = 2;
    /** How often the user of this class should look while dimmed or busy (a video can start without a key). */
    static final long POLL_MS = 3000;
    static final long MIN_WAIT_MS = 250;

    private long timeMs;
    private long last;
    private boolean dimmed;

    DimIdle() { config(TIME_DEFAULT, 0L); }

    static int clampIndex(int i) { return i < 0 || i >= TIME_MS.length ? TIME_DEFAULT : i; }

    /** Sets the time choice. The clock starts again from now. */
    void config(int timeIndex, long now) {
        timeMs = TIME_MS[clampIndex(timeIndex)];
        last = now;
    }

    boolean enabled() { return timeMs > 0; }

    boolean dimmed() { return dimmed; }

    /** 2.48: time left before the dim, if nothing else happens. */
    long left(long now) { return Math.max(0, last + timeMs - now); }

    /** Any key, stick or touch, or a notification. @return RESTORE if the screen was dimmed, otherwise NONE. */
    int input(long now) {
        last = now;
        if (dimmed) { dimmed = false; return RESTORE; }
        return NONE;
    }

    /**
     * The timer fired.
     * @param busy     something keeps the screen in use (see DimBusy)
     * @param screenOn the screen is on
     */
    int tick(long now, boolean busy, boolean screenOn) {
        if (now < last) last = now;   // a clock that went backwards must not freeze the countdown for ever
        if (!screenOn || busy || timeMs == 0) {
            last = now;
            if (dimmed) { dimmed = false; return RESTORE; }
            return NONE;
        }
        if (!dimmed && now - last >= timeMs) { dimmed = true; return DIM; }
        return NONE;
    }

    /** Milliseconds until the next look, or -1 when there is nothing to watch. */
    long waitMs(long now, boolean busy) {
        if (timeMs == 0) return dimmed ? POLL_MS : -1;
        if (dimmed || busy) return POLL_MS;
        long due = last + timeMs - now;
        return due < MIN_WAIT_MS ? MIN_WAIT_MS : (due > timeMs ? timeMs : due);
    }

    /** Forget the dim without a fade (the screen went off, or Deck restarted). */
    void reset(long now) { last = now; dimmed = false; }
}
