package com.nokoding.deck;

/** 2.28: easing, a stable hash and the CRT geometry of the transitions. Pure Java, nothing allocated. */
final class TransitionMath {
    private TransitionMath() {}

    static float clamp01(float v) { return v < 0f ? 0f : (v > 1f ? 1f : v); }

    static float lerp(float a, float b, float t) { return a + (b - a) * t; }

    /** Smooth start and end. */
    static float ease(float t) {
        t = clamp01(t);
        return t * t * (3f - 2f * t);
    }

    static float easeOut(float t) {
        float u = 1f - clamp01(t);
        return 1f - u * u * u;
    }

    static float easeIn(float t) {
        t = clamp01(t);
        return t * t * t;
    }

    /** Elapsed over duration, 0 to 1. A duration of 0 or less is done at once. */
    static float progress(long elapsedMs, long durMs) {
        if (durMs <= 0) return 1f;
        return clamp01(elapsedMs / (float) durMs);
    }

    /** A repeatable number from 0 (included) to 1 (excluded) for a seed and two indexes. */
    static float hash01(long seed, int a, int b) {
        long x = seed * 0x9E3779B97F4A7C15L + a * 0xBF58476D1CE4E5B9L + b * 0x94D049BB133111EBL + 0x2545F4914F6CDD1DL;
        x ^= x >>> 30;
        x *= 0xBF58476D1CE4E5B9L;
        x ^= x >>> 27;
        x *= 0x94D049BB133111EBL;
        x ^= x >>> 31;
        return (x >>> 40) / (float) (1L << 24);
    }

    // ------------------------------------------------------------------ CRT

    /** The thickness of the bright line, px. */
    static float lineThickness(float h) { return Math.max(3f, h * 0.005f); }

    /** The dot a shut down picture ends in, px. */
    static float dotSize(float h) { return lineThickness(h) * 2.2f; }

    static final float CRT_IN_LINE = 0.30f, CRT_OUT_COLLAPSE = 0.55f, CRT_OUT_LINE = 0.85f;

    /**
     * The old TV switching on. First a bright line across the screen, then it grows up and down into the picture.
     * out = {left, top, right, bottom} of the picture. @return the glow, 1 for the brightest line and 0 when done.
     */
    static float crtIn(float p, float w, float h, float[] out) {
        p = clamp01(p);
        float cx = w / 2f, cy = h / 2f, lh = lineThickness(h);
        float ww, vh, glow;
        if (p < CRT_IN_LINE) {
            float q = p / CRT_IN_LINE;
            ww = w * (0.35f + 0.65f * easeOut(q));
            vh = lh;
            glow = ease(q);
        } else {
            float q = (p - CRT_IN_LINE) / (1f - CRT_IN_LINE);
            ww = w;
            vh = lerp(lh, h, easeOut(q));
            float g = 1f - ease(q);
            glow = g * g;
        }
        out[0] = cx - ww / 2f; out[1] = cy - vh / 2f; out[2] = cx + ww / 2f; out[3] = cy + vh / 2f;
        return glow;
    }

    /**
     * The old TV switching off. The picture collapses to a line, the line shrinks to a dot, the dot goes out.
     * out = {left, top, right, bottom}, an empty rectangle in the middle at the end. @return the glow.
     */
    static float crtOut(float p, float w, float h, float[] out) {
        p = clamp01(p);
        float cx = w / 2f, cy = h / 2f, lh = lineThickness(h), dot = dotSize(h);
        float ww, vh, glow;
        if (p < CRT_OUT_COLLAPSE) {
            float q = p / CRT_OUT_COLLAPSE;
            ww = w;
            vh = lerp(h, lh, easeIn(q));
            glow = 0.15f + 0.6f * q;
        } else if (p < CRT_OUT_LINE) {
            float q = (p - CRT_OUT_COLLAPSE) / (CRT_OUT_LINE - CRT_OUT_COLLAPSE);
            ww = lerp(w, dot, easeOut(q));
            vh = lerp(lh, dot, q);
            glow = 0.75f + 0.25f * q;
        } else {
            float q = (p - CRT_OUT_LINE) / (1f - CRT_OUT_LINE);
            ww = dot * (1f - q);
            vh = dot * (1f - q);
            glow = 1f - q;
        }
        out[0] = cx - ww / 2f; out[1] = cy - vh / 2f; out[2] = cx + ww / 2f; out[3] = cy + vh / 2f;
        return glow;
    }
}
