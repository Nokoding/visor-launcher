package com.nokoding.deck;

/**
 * 2.32: one running exit of the screensaver. Pure Java, one clock in, one progress out. It wraps a TransitionRun (kind SLEEP, so
 * the surround is black), and adds the rules of the exit: it ends by time, a second fresh press finishes it at once, and a hard
 * limit catches a timer that did not fire.
 */
final class DreamExitRun {
    static final int IDLE = 0, RUN = 1, DONE = 2;

    final TransitionRun run = new TransitionRun();
    private int state = IDLE;
    private long start, dur, seed;
    private int style;

    /** Starts the exit. @return false when one already runs or ran. */
    boolean begin(long now, int style, long durMs, long seed) {
        if (state != IDLE) return false;
        this.style = style;
        this.seed = seed;
        dur = Math.max(1, durMs);
        start = now;
        run.startOut(now, style, TransitionStyle.SLEEP, dur, seed);
        state = RUN;
        return true;
    }

    boolean running() { return state == RUN; }

    boolean done() { return state == DONE; }

    /** True from the start of the exit until reset: the dream draws through the transition (black at the end). */
    boolean active() { return state != IDLE; }

    long startedAt() { return start; }

    long durationMs() { return dur; }

    /** 0 to 1. 1 once finished. */
    float progress(long now) { return state == DONE ? 1f : run.progress(now, true); }

    /** The exit's own time is up. */
    boolean due(long now) { return state == RUN && now - start >= dur; }

    /** The hard limit: the exit's time plus a margin has passed and it still runs. */
    boolean hardLimit(long now) { return state == RUN && now - start >= DreamExitPlan.guardMs(dur); }

    /** True when this event finishes the running exit at once: a fresh press (not a release or a repeat) after the guard. */
    boolean pressFinishes(long now, boolean fresh) { return state == RUN && fresh && now - start >= DreamExitPlan.PRESS_GUARD_MS; }

    /** Ends the exit: the picture is black from now on. @return true when an exit was running. */
    boolean finish(long now) {
        if (state != RUN) return false;
        state = DONE;
        run.startOut(now - dur - 1, style, TransitionStyle.SLEEP, dur, seed);   // the run moves to its end state at the next progress call
        run.progress(now, true);
        return true;
    }

    void reset() {
        state = IDLE;
        run.cancel();
    }
}
