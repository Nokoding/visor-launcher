package com.nokoding.deck;

/**
 * 2.31 fade lengths and the easing curve. Pure Java. The animator on the Android side asks this class for the length
 * of each kind of change and runs the curve through a TimeInterpolator, so the numbers can be tested.
 */
final class DimFade {
    private DimFade() {}

    static final int STEP = 0, MANUAL = 1, IDLE_DOWN = 2, IDLE_UP = 3, NIGHT_ON = 4, NIGHT_OFF = 5, RESET = 6, TEST = 7;
    static final int[] MS = {250, 450, 1500, 250, 2000, 2000, 600, 600};
    static final int MIN_MS = 250, MAX_MS = 2000;

    /** Length in ms of a fade. Reduce effects makes every change instant (0). */
    static int duration(int kind, boolean reduce) {
        if (reduce) return 0;
        return kind >= 0 && kind < MS.length ? MS[kind] : MS[MANUAL];
    }

    /** A gentle S curve (smoothstep): slow at both ends, 0 at 0, 1 at 1, rising in between. */
    static float ease(float t) {
        if (Float.isNaN(t)) return 1f;
        float x = t < 0f ? 0f : (t > 1f ? 1f : t);
        return x * x * (3f - 2f * x);
    }

    /** The value on the way from a to b at time t (0 to 1), eased. */
    static float lerp(float a, float b, float t) { return a + (b - a) * ease(t); }
}
