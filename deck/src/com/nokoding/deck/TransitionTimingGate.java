package com.nokoding.deck;

/**
 * 2.31: the gate in front of the wake transition. One clock in, one yes or no out.
 *
 * States: WAIT_SCREEN (the scene is up and black, the screen is not on yet, at most SCREEN_MAX_MS), DELAY (the screen is on,
 * the TV panel is probably still waking, WAKE PANEL DELAY runs), READY (the transition may play). A key (not in the first 400 ms) skips the rest of the
 * delay. With a delay of 0 the gate behaves like 2.28 and 2.29: ready as soon as the screen is on.
 * OFF means nothing waits (Reduce effects, or no wake in progress).
 */
final class TransitionTimingGate {
    static final int OFF = 0, WAIT_SCREEN = 1, DELAY = 2, READY = 3;
    /** How often a waiting scene looks at the screen state again, ms. */
    static final long POLL_MS = 100, DELAY_STEP_MAX_MS = 1000;
    /** A key this soon after the wake began is not a person looking at the TV (a CEC wake can send one), so it does not skip the delay. */
    static final long SKIP_GUARD_MS = 400;

    int state = OFF;
    private long start, onAt, delay;
    private boolean skipped;

    /** A wake began. The scene is black from now. */
    void begin(long now, long delayMs) {
        state = WAIT_SCREEN;
        start = now;
        onAt = 0;
        delay = Math.max(0, delayMs);
        skipped = false;
    }

    void cancel() { state = OFF; }

    /** A key was pressed: someone is looking at a picture, so the delay is over. A screen that is still off is still waited for. */
    void skip(long now) {
        if (now - start < SKIP_GUARD_MS) return;
        if (state == WAIT_SCREEN) skipped = true;
        else if (state == DELAY) state = READY;
    }

    /** True while the scene is black and waiting (the screen or the delay). */
    boolean holding() { return state == WAIT_SCREEN || state == DELAY; }

    /** True when the transition may run. Moves the state on. */
    boolean ready(long now, boolean screenOn) {
        if (state == OFF || state == READY) return true;
        if (state == WAIT_SCREEN) {
            if (screenOn || now - start >= TransitionTiming.SCREEN_MAX_MS) { state = DELAY; onAt = now; }
            else return false;
        }
        if (skipped || now - onAt >= delay) { state = READY; return true; }
        return false;
    }

    /** Milliseconds until the gate wants to be asked again. */
    long nextCheckMs(long now) {
        if (state == WAIT_SCREEN) return POLL_MS;
        if (state == DELAY) return Math.max(16, Math.min(DELAY_STEP_MAX_MS, onAt + delay - now + 5));
        return 0;
    }

    /** What is left of the delay, for the log and the test line. 0 once the screen wait is over and the delay has run. */
    long remainingMs(long now) {
        if (state == WAIT_SCREEN) return delay;
        if (state == DELAY) return Math.max(0, onAt + delay - now);
        return 0;
    }
}
