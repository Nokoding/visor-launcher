package com.nokoding.deck;

/**
 * 2.28 TILES: a grid of squares. Each square shrinks away (leaving) or grows in (waking), one after another in a
 * wave from a corner with a little random spread. Pure Java. The schedule is built once per transition.
 * Every tile takes TILE_FRAC of the whole time, the last one ends exactly at progress 1.
 */
final class TransitionTiles {
    static final int ROWS = 7, MAX = 512;
    static final float TILE_FRAC = 0.35f;

    int cols, rows, count;
    float tw, th;
    private final float[] delay = new float[MAX];

    /** Makes a grid that covers w by h with ROWS rows of roughly square tiles. */
    void build(int w, int h, long seed) {
        rows = ROWS;
        th = h / (float) rows;
        cols = Math.max(1, (int) Math.ceil(w / th));
        if (cols * rows > MAX) cols = MAX / rows;
        tw = w / (float) cols;
        count = cols * rows;
        int corner = (int) (TransitionMath.hash01(seed, 7, 7) * 4f) & 3;
        float cd = Math.max(1, cols - 1), rd = Math.max(1, rows - 1);
        for (int r = 0; r < rows; r++) {
            for (int c = 0; c < cols; c++) {
                float nx = (corner & 1) == 0 ? c / cd : 1f - c / cd;
                float ny = (corner & 2) == 0 ? r / rd : 1f - r / rd;
                float dist = (nx + ny) / 2f;
                float j = TransitionMath.hash01(seed, r, c);
                delay[r * cols + c] = (0.8f * dist + 0.2f * j) * (1f - TILE_FRAC);
            }
        }
    }

    float delayOf(int i) { return delay[i]; }

    /** Progress of one tile, 0 to 1. */
    float local(int i, float p) { return TransitionMath.clamp01((p - delay[i]) / TILE_FRAC);
    }

    /** How big a tile is, 0 (gone) to 1 (full). in: growing, otherwise shrinking away. */
    float scale(int i, float p, boolean in) {
        float s = TransitionMath.ease(local(i, p));
        return in ? s : 1f - s;
    }

    /** The visible rectangle of a tile as {l, t, r, b}. False when the tile is not visible at all. */
    boolean rect(int i, float p, boolean in, float[] out) {
        float s = scale(i, p, in);
        if (s <= 0.002f) return false;
        int r = i / cols, c = i % cols;
        float cx = (c + 0.5f) * tw, cy = (r + 0.5f) * th;
        float hw = tw / 2f * s, hh = th / 2f * s;
        float bleed = s >= 0.999f ? 1f : 0f;   // a full tile overlaps its neighbours by a pixel, so no seam shows
        out[0] = cx - hw - bleed; out[1] = cy - hh - bleed; out[2] = cx + hw + bleed; out[3] = cy + hh + bleed;
        return true;
    }
}
