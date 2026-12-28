package com.nokoding.deck;

/**
 * 2.28: one running transition of the note scene. Pure Java, one clock in, one progress out.
 *
 * WAKE starts in HOLD (the scene is up and black, waiting until the screen is really on, at most HOLD_MAX_MS), then
 * RUNs and ends in IDLE (the scene is fully there). SLEEP and LEAVE RUN at once and stay in END (the scene is gone)
 * until cancelled or reset. The wait for the callback is by time, so it never depends on frames.
 */
final class TransitionRun {
    static final int IDLE = 0, HOLD = 1, RUN = 2, END = 3;
    static final long HOLD_MAX_MS = SceneFade.HOLD_MAX_MS;

    int state = IDLE, style = TransitionStyle.FADE, kind = TransitionStyle.WAKE;
    long seed;
    private long start, dur, holdMax = HOLD_MAX_MS;

    void startIn(long now, int style, long durMs, long seed) { startIn(now, style, durMs, seed, HOLD_MAX_MS); }

    /** 2.31: the same, with a longer last guard for the hold (the wake panel delay is decided by TransitionTimingGate, which passes screenOn). */
    void startIn(long now, int style, long durMs, long seed, long holdMaxMs) {
        holdMax = Math.max(1, holdMaxMs);
        this.style = style; this.kind = TransitionStyle.WAKE; this.seed = seed;
        dur = Math.max(1, durMs);
        start = now;
        state = HOLD;
    }

    void startOut(long now, int style, int kind, long durMs, long seed) {
        this.style = style; this.kind = kind; this.seed = seed;
        dur = Math.max(1, durMs);
        start = now;
        state = RUN;
    }

    /**
     * 2.32: the scene comes in over the running screensaver. No hold (the screen is on), the surround stays clear. It reveals like a
     * wake and ends in IDLE (the scene is fully there).
     */
    void startInOver(long now, int style, long durMs, long seed) {
        this.style = style; this.kind = TransitionStyle.HANDOFF; this.seed = seed;
        dur = Math.max(1, durMs);
        start = now;
        state = RUN;
    }

    void cancel() { state = IDLE; }

    boolean active() { return state != IDLE; }

    boolean hold() { return state == HOLD; }

    boolean in() { return kind == TransitionStyle.WAKE || kind == TransitionStyle.HANDOFF; }

    /** The surround of the shrinking picture: black for wake and sleep, the system for leaving. */
    boolean surroundBlack() { return TransitionStyle.toBlack(kind); }

    boolean fadeLeave() { return style == TransitionStyle.FADE && kind == TransitionStyle.LEAVE; }

    /** 2.32: FADE over something that stays clear (leaving, or the scene coming in over the screensaver): the view's alpha does the fade. */
    boolean fadeView() { return style == TransitionStyle.FADE && (kind == TransitionStyle.LEAVE || kind == TransitionStyle.HANDOFF); }

    long durationMs() { return dur; }

    /** True while frames are needed. */
    boolean running() { return state == HOLD || state == RUN; }

    /** The scene is gone (a leaving transition finished). */
    boolean ended() { return state == END; }

    /** 0 to 1. Moves HOLD to RUN when the screen is on or the wait is over, and RUN to its end state at 1. */
    float progress(long now, boolean screenOn) {
        switch (state) {
            case HOLD:
                if (screenOn || now - start >= holdMax) { state = RUN; start = now; }
                return 0f;
            case RUN: {
                float t = TransitionMath.progress(now - start, dur);
                if (t >= 1f) state = in() ? IDLE : END;
                return t;
            }
            case END: return 1f;
            default: return in() ? 1f : 0f;
        }
    }

    long elapsed(long now) { return state == RUN || state == HOLD ? Math.max(0, now - start) : dur; }
}
