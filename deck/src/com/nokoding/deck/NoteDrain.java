package com.nokoding.deck;

/**
 * 2.43: the timer of a card as a see through fill behind its text and pictures that empties toward the left. It replaced
 * the thin bar along the bottom. A straight line in time, the same with Reduce effects. Pure Java.
 */
final class NoteDrain {
    /** How strong the accent colour of the fill is. */
    static final float ALPHA = 0.15f;
    /** The time between two frames of the drain. */
    static final long FRAME_MS = 33, FRAME_REDUCED_MS = 100;

    private NoteDrain() {}

    /** The part of the card the fill covers, 0 to 1, or -1 for a card with no timer. A paused card keeps its part. */
    static float fraction(long shownUntil, long shownFrom, float pausedFrac, long now) {
        if (shownUntil <= 0) return pausedFrac;
        if (shownUntil <= shownFrom) return -1f;
        return Math.max(0f, Math.min(1f, (shownUntil - now) / (float) (shownUntil - shownFrom)));
    }

    /** The right edge of the fill: it starts over the whole card and moves to the left edge. */
    static float right(float x, float w, float fraction) { return x + w * Math.max(0f, Math.min(1f, fraction)); }
}
