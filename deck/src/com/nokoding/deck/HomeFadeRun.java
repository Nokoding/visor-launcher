package com.nokoding.deck;

/**
 * 2.32: Deck's home fading in from black after the screensaver left (or after the screensaver preview ended). Pure Java, one
 * clock in, one alpha out.
 *
 * WAIT: home is black (alpha 0) and the system has not given it the window focus yet, so the dream may still be on top. RUN: the
 * fade in. It starts when the window has focus, or after HOME_FOCUS_WAIT_MS if no focus event comes. A key finishes it at once.
 * HOME_HARD_MS ends it whatever happens, so home can never stay black. Reduce effects never starts it.
 */
final class HomeFadeRun {
    static final int OFF = 0, WAIT = 1, RUN = 2;

    private int state = OFF;
    private long start, runStart;

    /** Home came to the front after a dream exit. @return false (and nothing starts) with Reduce effects. */
    boolean begin(long now, boolean reduce) {
        if (reduce) { state = OFF; return false; }
        state = WAIT;
        start = now;
        return true;
    }

    /** The window got focus: the dream is gone, the fade in may start. */
    void focus(long now) {
        if (state == WAIT) { state = RUN; runStart = now; }
    }

    boolean active() { return state != OFF; }

    boolean waiting() { return state == WAIT; }

    /** The alpha for now, 0 to 1. Moves WAIT to RUN after the focus wait, and RUN to OFF at the end. */
    float alpha(long now) {
        if (state == WAIT) {
            if (now - start >= DreamExitPlan.HOME_FOCUS_WAIT_MS) { state = RUN; runStart = now; }
            else return 0f;
        }
        if (state == RUN) {
            float a = DreamExitPlan.homeAlpha(now - runStart, false);
            if (now - start >= DreamExitPlan.HOME_HARD_MS) a = 1f;
            if (a >= 1f) state = OFF;
            return a;
        }
        return 1f;
    }

    /** A key, a pause or a stop: home is fully there at once. */
    void finish() { state = OFF; }
}
