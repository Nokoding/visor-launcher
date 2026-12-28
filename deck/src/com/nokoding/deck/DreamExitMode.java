package com.nokoding.deck;

/**
 * 2.33: how the screensaver leaves, as a setting (Setup, LOOK, SCREENSAVER, SCREENSAVER EXIT) and the rule that picks the path.
 * CROSS FADE (default): the dream draws its last picture to a bitmap, wakes at once, and Deck fades that picture out over the screen
 * that appears. VIA BLACK: the 2.32 exit (the dream fades to black, wakes, Deck fades in from black). CUT: wake at once, nothing animated.
 * If the bitmap cannot be made (no memory, a drawing error) CROSS FADE falls back to VIA BLACK. Reduce effects always cuts. Pure Java.
 */
final class DreamExitMode {
    private DreamExitMode() {}

    static final int CROSS = 0, BLACK = 1, CUT = 2, COUNT = 3;
    static final String[] NAMES = {"CROSS FADE", "VIA BLACK", "CUT"};
    static final String PREF = "saverExit";

    /** What the dream does on the first wake event. SHOT: draw a bitmap and wake now. BLACK: fade to black first. CUT: wake now. */
    static final int A_SHOT = 0, A_BLACK = 1, A_CUT = 2;

    static int clamp(int v) { return v < 0 || v >= COUNT ? CROSS : v; }

    /** @param shotFailed the bitmap could not be made (out of memory or an error), so CROSS FADE uses the 2.32 path */
    static int plan(int mode, boolean reduce, boolean shotFailed) {
        if (reduce) return A_CUT;
        switch (clamp(mode)) {
            case CUT: return A_CUT;
            case BLACK: return A_BLACK;
            default: return shotFailed ? A_BLACK : A_SHOT;
        }
    }
}
