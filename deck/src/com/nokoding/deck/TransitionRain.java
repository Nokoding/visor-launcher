package com.nokoding.deck;

/**
 * 2.28 MATRIX: code rain. Columns of falling glyphs eat the scene from the top (leaving) or let it appear behind
 * them (waking). Every column starts at its own time and ends exactly at progress 1. Pure Java.
 */
final class TransitionRain {
    static final int MAX_COLS = 96, TRAIL = 9;
    static final float DELAY_MAX = 0.55f;
    static final char[] GLYPHS = "0123456789ABCDEFXZ:+*<>=#".toCharArray();

    int cols;
    float cell;
    private final float[] delay = new float[MAX_COLS];
    private long seed;

    void build(int w, int h, long seed) {
        this.seed = seed;
        cell = Math.max(24f, h / 22f);
        cols = Math.max(1, Math.min(MAX_COLS, (int) Math.ceil(w / cell)));
        for (int c = 0; c < cols; c++) delay[c] = DELAY_MAX * TransitionMath.hash01(seed, c, 3);
    }

    float trailPx() { return TRAIL * cell; }

    /** Progress of a column, 0 to 1. Every column ends at p = 1. */
    float q(int c, float p) {
        float d = delay[c];
        return TransitionMath.clamp01((p - d) / (1f - d));
    }

    /** The front of a column: 0 before it starts, h plus the trail when it is done, so the trail leaves the screen too. */
    float edge(int c, float p, float h) { return q(c, p) * (h + trailPx()); }

    /** The visible part of a column as {l, t, r, b}. Waking: above the front. Leaving: below it. False when nothing shows. */
    boolean colRect(int c, float p, boolean in, float w, float h, float[] out) {
        float e = edge(c, p, h);
        float l = c * cell, r = Math.min(w, (c + 1) * cell);
        float t, b;
        if (in) { t = 0; b = Math.min(h, e); } else { t = Math.min(h, e); b = h; }
        if (b - t <= 0.5f || r - l <= 0.5f) return false;
        out[0] = l; out[1] = t; out[2] = r; out[3] = b;
        return true;
    }

    /** The glyph for a cell at a time tick (an index into GLYPHS). */
    int glyph(int c, int row, int tick) {
        return Math.min(GLYPHS.length - 1, (int) (TransitionMath.hash01(seed, c * 131 + row, tick) * GLYPHS.length));
    }

    /** The glyph trail of a column only shows while the column is moving. */
    boolean moving(int c, float p) {
        float q = q(c, p);
        return q > 0f && q < 1f;
    }
}
