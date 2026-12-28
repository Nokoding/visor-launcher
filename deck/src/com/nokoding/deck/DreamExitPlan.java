package com.nokoding.deck;

/**
 * 2.32: how the screensaver (the dream) leaves. Pure Java, no Android types.
 *
 * Until 2.31 the first key called wakeUp() and the system took the dream window away in one frame, so the picture cut to the
 * home screen. Now the dream fades its own content out first (the chosen TRANSITION style, drawn on the dream's own pixels,
 * black surround), then calls wakeUp(). Deck's home fades in from black when it comes to the front right after (DreamHandoff).
 * Reduce effects skips both. A second fresh key press finishes the exit at once. A timer ends it by time, so it never hangs
 * on a frame that did not come.
 */
final class DreamExitPlan {
    private DreamExitPlan() {}

    /** How long the dream's exit runs, by style (FADE, CRT, TILES, GLITCH, MATRIX). Shorter than the sleep transitions: the user is waiting for Deck. */
    static final long[] MS = {350, 450, 500, 400, 700};
    /** 2.32: the screensaver fades in from black over this long when it starts (a calm fade, the design rules allow up to about 1.5 s). */
    static final long SAVER_IN_MS = 700;
    /** Deck's home fades in over this long. */
    static final long HOME_FADE_MS = 300;
    /** A fresh press this soon after the exit began does not finish it (a double event of one press). */
    static final long PRESS_GUARD_MS = 120;
    /** The wake runs this long after the exit's own time (the same margin as the other transitions). */
    static final long TIMER_MARGIN_MS = 40;
    /** The last guard after the exit's time. */
    static final long GUARD_EXTRA_MS = 500;
    /** Home may claim a dream exit this long after it ended (the system needs a moment to bring Deck back). */
    static final long HANDOFF_WINDOW_MS = 4000;
    /** Home waits at most this long for window focus before it starts the fade in anyway. */
    static final long HOME_FOCUS_WAIT_MS = 700;
    /** Home never stays black longer than this after it started to wait. */
    static final long HOME_HARD_MS = 2500;

    /** The style choice (FADE to RANDOM) for the exit: it leaves to black, so TRANSITION OUT applies as it does for sleep. */
    static int choice(int inPref, int outPref) { return TransitionStyle.choiceFor(TransitionStyle.SLEEP, inPref, outPref); }

    /** How long the exit runs. 0 with Reduce effects or an unknown style. */
    static long durationMs(int style, boolean reduce) {
        if (reduce || style < 0 || style >= MS.length) return 0;
        return MS[style];
    }

    /** When the wake runs, from the start of the exit. */
    static long timerMs(long durationMs) { return Math.max(0, durationMs) + TIMER_MARGIN_MS; }

    /** The last guard, from the start of the exit. */
    static long guardMs(long durationMs) { return Math.max(0, durationMs) + GUARD_EXTRA_MS; }

    /** How long the screensaver takes to fade in when it starts. 0 with Reduce effects. */
    static long saverInMs(boolean reduce) { return reduce ? 0 : SAVER_IN_MS; }

    /** How long Deck's home fades in. 0 with Reduce effects. */
    static long homeFadeMs(boolean reduce) { return reduce ? 0 : HOME_FADE_MS; }

    /** Deck's home alpha, 0 to 1, after elapsed ms of the fade in. */
    static float homeAlpha(long elapsedMs, boolean reduce) {
        long d = homeFadeMs(reduce);
        if (d <= 0 || elapsedMs >= d) return 1f;
        if (elapsedMs <= 0) return 0f;
        return TransitionMath.ease(elapsedMs / (float) d);
    }

    /** A fresh press: a key down that is not a repeat, or a touch down. Releases, repeats and moves are not. */
    static boolean fresh(boolean down, int repeat) { return down && repeat == 0; }
}
