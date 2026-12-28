package com.nokoding.deck;

/**
 * 2.23.1: the black layer of the NOTE SCENE. Pure Java, one clock in, one alpha out.
 *
 * Wake: the scene window goes up already black (HOLD) so the TV never shows the app for a moment. The fade in
 * starts when the screen is really on, or after HOLD_MAX_MS if Android never says so, and lasts IN_MS.
 * Sleep: the scene fades to black over OUT_MS, then the lock action runs. Reduce effects makes both instant:
 * no black layer on wake, and the lock action runs at once.
 */
final class SceneFade {
    static final long IN_MS = 700, OUT_MS = 900, HOLD_MAX_MS = 2500;
    static final int IDLE = 0, HOLD = 1, IN = 2, OUT = 3, BLACK = 4;

    int state = IDLE;
    private long start, holdMax = HOLD_MAX_MS;

    /** The scene came up for a wake. With reduce effects there is no black layer at all. */
    void startIn(long now, boolean reduce) { startIn(now, reduce, HOLD_MAX_MS); }

    /** 2.31: the same, with a longer last guard for the hold (the wake panel delay is decided by TransitionTimingGate, which passes screenOn). */
    void startIn(long now, boolean reduce, long holdMaxMs) {
        if (reduce) { state = IDLE; return; }
        state = HOLD;
        start = now;
        holdMax = Math.max(1, holdMaxMs);
    }

    /** True while the scene is held black before the fade in. */
    boolean hold() { return state == HOLD; }

    /** The scene is ending and the TV will be put to sleep. With reduce effects it is black at once. */
    void startOut(long now, boolean reduce) {
        if (reduce) { state = BLACK; return; }
        state = OUT;
        start = now;
    }

    /** Drops the layer at once (a key was pressed, a new note came). */
    void cancel() { state = IDLE; }

    /** True when the layer has to be redrawn on the next frame. */
    boolean running() { return state == HOLD || state == IN || state == OUT; }

    /** True when the fade to black has finished (or was instant). */
    boolean outDone(long now) { return state == BLACK || (state == OUT && now - start >= OUT_MS); }

    /** Time the caller waits before it treats the fade out as done. */
    static long outWaitMs(boolean reduce) { return reduce ? 0 : OUT_MS; }

    /** The black layer's alpha, 0 to 1. Moves HOLD to IN when the screen is on. */
    float alpha(long now, boolean screenOn) {
        switch (state) {
            case HOLD:
                if (screenOn || now - start >= holdMax) { state = IN; start = now; return 1f; }
                return 1f;
            case IN: {
                float t = (now - start) / (float) IN_MS;
                if (t >= 1f) { state = IDLE; return 0f; }
                return 1f - ease(t);
            }
            case OUT: {
                float t = (now - start) / (float) OUT_MS;
                if (t >= 1f) { state = BLACK; return 1f; }
                return ease(t);
            }
            case BLACK: return 1f;
            default: return 0f;
        }
    }

    /** Smooth start and end. */
    static float ease(float t) {
        if (t <= 0f) return 0f;
        if (t >= 1f) return 1f;
        return t * t * (3f - 2f * t);
    }

    /** What the hub does when the scene has no cards left. */
    static final int END_NOW = 0, SLEEP_AFTER_FADE = 1;

    static int endPlan(boolean wokeByDeck, boolean keySinceWake) {
        return wokeByDeck && !keySinceWake ? SLEEP_AFTER_FADE : END_NOW;
    }
}
