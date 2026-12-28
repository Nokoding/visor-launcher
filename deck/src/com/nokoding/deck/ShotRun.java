package com.nokoding.deck;

/**
 * 2.33: Deck's side of the cross fade out of the screensaver. Pure Java, one clock in, one progress out.
 *
 * WAIT: the overlay (the screensaver's last picture) covers Deck fully. Deck's own screen is drawn under it. It stays until Deck has
 * drawn a frame under the overlay, has the window focus (so the dream window is really gone) and its wallpaper is ready, or until
 * WAIT_FALLBACK_MS passed. RUN: the overlay leaves in the chosen style (progress 0 to 1). The hard end (HARD_MS) removes it whatever
 * happens, so it can never stay stuck. A fresh key press finishes it at once. Reduce effects never starts it.
 */
final class ShotRun {
    static final int OFF = 0, WAIT = 1, RUN = 2;

    private int state = OFF;
    private long begun, runStart, dur;
    private boolean frame, focus, wall;
    private String why = "";

    /**
     * @param needWall Deck's wallpaper is still being decoded, so wait for it (within the fallback)
     * @param hasFocus the window already has the focus (the preview inside Deck)
     * @return false and nothing starts with Reduce effects or no duration
     */
    boolean begin(long now, long durMs, boolean reduce, boolean needWall, boolean hasFocus) {
        if (reduce || durMs <= 0) { state = OFF; return false; }
        state = WAIT;
        begun = now;
        dur = durMs;
        frame = false;
        why = "";
        focus = hasFocus;
        wall = !needWall;
        return true;
    }

    /** A frame of Deck was drawn under the overlay. */
    void frame() { if (state == WAIT) frame = true; }

    /** The window got the focus: the dream window is gone. */
    void focus() { if (state == WAIT) focus = true; }

    /** Deck's wallpaper is ready (or failed, so nothing more will come). */
    void wallReady() { if (state == WAIT) wall = true; }

    boolean active() { return state != OFF; }

    boolean waiting() { return state == WAIT; }

    boolean running() { return state == RUN; }

    long runStartedAt() { return runStart; }

    long durationMs() { return dur; }

    /** All three signals are in. */
    boolean ready() { return frame && focus && wall; }

    /** What started the fade, for the log: "READY" or "FALLBACK" (empty before it started). */
    String why() { return why; }

    /**
     * Progress of the overlay's exit: 0 while waiting, 0 to 1 while it runs, 1 once it is gone (the state is then OFF). Moves WAIT to RUN
     * and RUN to OFF by itself.
     */
    float progress(long now) {
        if (state == OFF) return 1f;
        if (now - begun >= DreamShotPlan.HARD_MS) { state = OFF; return 1f; }
        if (state == WAIT) {
            if (ready() || now - begun >= DreamShotPlan.WAIT_FALLBACK_MS) { why = ready() ? "READY" : "FALLBACK"; state = RUN; runStart = now; }
            else return 0f;
        }
        float p = TransitionMath.progress(now - runStart, dur);
        if (p >= 1f) state = OFF;
        return p;
    }

    /** A key, a pause or a stop: the overlay is gone at once. */
    void finish() { state = OFF; }

    /** A fresh press (a key down that is not a repeat) finishes it. */
    static boolean pressFinishes(boolean down, int repeat) { return DreamExitPlan.fresh(down, repeat); }
}
