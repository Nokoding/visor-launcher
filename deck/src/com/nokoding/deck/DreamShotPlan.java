package com.nokoding.deck;

/**
 * 2.33: the numbers of the cross fade out of the screensaver. Pure Java.
 * The dream publishes one bitmap and wakes at once. Deck claims it in the short window after, and fades it away over its own screen.
 */
final class DreamShotPlan {
    private DreamShotPlan() {}

    /** Deck may claim a picture this long after it was published (the system needs a moment to bring Deck back). */
    static final long WINDOW_MS = DreamExitPlan.HANDOFF_WINDOW_MS;
    /** A picture nobody claimed is freed this long after it was published, so a different app in front never leaves a bitmap behind. */
    static final long RELEASE_MS = WINDOW_MS + 500;
    /** Deck waits at most this long for its first drawn frame, the window focus and the wallpaper before it starts the fade anyway. */
    static final long WAIT_FALLBACK_MS = 700;
    /** The overlay is gone this long after Deck began to wait, whatever happens. */
    static final long HARD_MS = 2500;
    /** The fade out of the picture, by style: the same times as the 2.32 exit (FADE 350 ms). */
    static long durationMs(int style, boolean reduce) { return DreamExitPlan.durationMs(style, reduce); }

    /** Above this many pixels (more than 1080p by a lot) the first try is already half size. */
    static final long BIG_PIXELS = 4_500_000L;

    static boolean fresh(long at, long now) { return at >= 0 && now >= at && now - at <= WINDOW_MS; }

    /** The size divisors to try in order: full size, then half size. A very big window starts at half and ends at a quarter. Empty for no size. */
    static int[] divisors(int w, int h) {
        if (w <= 0 || h <= 0) return new int[0];
        return (long) w * h > BIG_PIXELS ? new int[] {2, 4} : new int[] {1, 2};
    }

    static int size(int px, int div) { return Math.max(1, px / Math.max(1, div)); }

    /** Bytes of an ARGB_8888 bitmap of the window at a divisor. */
    static long bytes(int w, int h, int div) { return 4L * size(w, div) * size(h, div); }
}
