package com.nokoding.deck;

/**
 * 2.32: the handoff between the running screensaver and the NOTE SCENE. Pure Java.
 *
 * A note arrives while the screensaver shows: the screensaver's clock fades out and the scene comes in over the screensaver's own
 * picture, in the TRANSITION style (FADE, CRT, TILES, GLITCH, MATRIX). The surround stays clear, because the screensaver is already
 * there. When the cards are done the scene leaves in the same way and the clock fades back. TRANSITION OUT picks the leaving style.
 * Reduce effects makes both instant. The times are shorter than the wake scene's: the TV is already on, nobody waits for a panel.
 */
final class SceneHandoffPlan {
    private SceneHandoffPlan() {}

    /** Scene in, by style (FADE, CRT, TILES, GLITCH, MATRIX). */
    static final long[] IN_MS = {500, 600, 650, 500, 900};
    /** Scene out, by style. */
    static final long[] OUT_MS = {400, 500, 550, 450, 800};
    /** The last guard after a handoff's own time. */
    static final long GUARD_EXTRA_MS = 600;

    /** The style choice for the scene coming in: TRANSITION. */
    static int choiceIn(int inPref) { return TransitionStyle.choiceFor(TransitionStyle.WAKE, inPref, 0); }

    /** The style choice for the scene leaving: TRANSITION OUT, or TRANSITION when that says SAME AS WAKE. */
    static int choiceOut(int inPref, int outPref) { return TransitionStyle.choiceFor(TransitionStyle.LEAVE, inPref, outPref); }

    static long inMs(int style, boolean reduce) { return reduce || style < 0 || style >= IN_MS.length ? 0 : IN_MS[style]; }

    static long outMs(int style, boolean reduce) { return reduce || style < 0 || style >= OUT_MS.length ? 0 : OUT_MS[style]; }

    static long guardMs(long ms) { return Math.max(0, ms) + GUARD_EXTRA_MS; }

    /**
     * The alpha of the screensaver's own clock block while the scene comes in (toScene, the clock goes to 0) or leaves (the clock goes to 1).
     * from is where the clock was when the change began (a note that arrives while the scene leaves starts from a clock that is half back).
     * p is the transition's progress 0 to 1.
     */
    static float clockAlpha(float from, float p, boolean toScene) {
        float to = toScene ? 0f : 1f;
        float f = Math.max(0f, Math.min(1f, from));
        return f + (to - f) * TransitionMath.ease(p);
    }
}
