package com.nokoding.deck;

/**
 * 2.28 GLITCH: the scene is cut into horizontal slices. They jump sideways in steps, some blink, the colour fringes
 * flicker, and the picture settles clean (waking) or breaks up until every slice is gone (leaving).
 * Pure Java. Every number is a function of the seed, the slice, the step and the progress.
 */
final class TransitionGlitch {
    static final int SLICES = 8, STEPS = 14;

    final float[] top = new float[SLICES + 1];
    private final float[] thr = new float[SLICES];
    private long seed;

    void build(int h, long seed) {
        this.seed = seed;
        float[] wt = new float[SLICES];
        float sum = 0;
        for (int i = 0; i < SLICES; i++) { wt[i] = 0.5f + TransitionMath.hash01(seed, i, 1); sum += wt[i]; }
        top[0] = 0;
        for (int i = 0; i < SLICES; i++) {
            top[i + 1] = top[i] + h * wt[i] / sum;
            thr[i] = 0.08f + 0.5f * TransitionMath.hash01(seed, i, 2);
        }
        top[SLICES] = h;
    }

    /** The time step the jumps are held for, 0 to STEPS - 1. */
    static int step(float p) { return Math.max(0, Math.min(STEPS - 1, (int) (TransitionMath.clamp01(p) * STEPS))); }

    /** How broken the picture is: 0 when clean. Waking starts broken and ends clean, leaving is the other way round. */
    static float amp(float p, boolean in) {
        p = TransitionMath.clamp01(p);
        return in ? 1f - p : p;
    }

    /** The sideways jump of a slice in px. */
    float offset(int i, float p, boolean in, float w) {
        float a = amp(p, in);
        if (a <= 0f) return 0f;
        int s = step(p);
        float r = TransitionMath.hash01(seed, i * 31 + 5, s) * 2f - 1f;
        boolean on = TransitionMath.hash01(seed, i * 17 + 3, s) < 0.35f + 0.55f * a;
        return on ? r * a * w * 0.10f : 0f;
    }

    /** True when the slice shows. Waking: from its own moment on. Leaving: until its own moment. Some blink for a step. */
    boolean on(int i, float p, boolean in) {
        p = TransitionMath.clamp01(p);
        boolean base = in ? p >= thr[i] : p < 0.4f + thr[i];
        if (!base) return false;
        float a = amp(p, in);
        return !(TransitionMath.hash01(seed, i * 13 + 9, step(p)) < 0.18f * a);
    }

    /** The red and blue fringe width in px. */
    float split(float p, boolean in, float w) {
        float a = amp(p, in);
        if (a <= 0f) return 0f;
        return a * (0.4f + 0.6f * TransitionMath.hash01(seed, 99, step(p))) * 0.012f * w;
    }

    /** A slice that flashes in colour for this step, or -1. */
    int flashSlice(float p, boolean in) {
        float a = amp(p, in);
        if (a < 0.15f) return -1;
        int s = step(p);
        if (TransitionMath.hash01(seed, 55, s) >= 0.3f) return -1;
        return Math.min(SLICES - 1, (int) (TransitionMath.hash01(seed, 56, s) * SLICES));
    }
}
