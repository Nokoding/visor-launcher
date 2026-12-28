package com.nokoding.deck;

/**
 * The geometry of the notification flyout arrows, pure Java, no Android types.
 *
 * Each direction gets one arrow outside the card edge: a flat bar and a separate chevron beyond it (2.37 removed the
 * labels, made the arrows about 1.5 times bigger and a bit wider). Everything is described in the arrow's LOCAL frame,
 * in design units: the origin is the middle of the card edge, x runs along the edge and OUTWARD IS -y. The units scale
 * with the card (card height over 150, which is the design size of a toast). All four arrows always have one size: a
 * card too near a screen edge is nudged inward, and only when that is not enough do all four shrink together.
 */
final class FlyoutArrowPlan {
    /** Directions, the same numbers as NoteFlyout. */
    static final int UP = NoteFlyout.UP, DOWN = NoteFlyout.DOWN, LEFT = NoteFlyout.LEFT, RIGHT = NoteFlyout.RIGHT;

    /** The bar: x from -BAR_HALF, y from BAR_Y, width 2 * BAR_HALF, height BAR_H. */
    static final float BAR_HALF = 48f, BAR_Y = -14f, BAR_H = 3.75f;
    /** The chevron as a filled polygon: the outer tip and the two outer ends, then the inner ends and the inner tip. */
    static final float[] CHEVRON = {-48f, -19f, 0f, -53.5f, 48f, -19f, 41f, -19f, 0f, -48f, -41f, -19f};
    /** The whole arrow rests this far inward of the numbers above and drifts this far outward while it fades in. */
    static final float REST_IN = 3f, DRIFT = 6f;
    /** How far the outermost point is beyond the card edge when the drift is done. */
    static final float REACH = 53.5f + (DRIFT - REST_IN);
    /** The screen keeps this much free beyond the tip. MIN_FIT is the smallest the four arrows ever get. */
    static final float SCREEN_SAFE = 2f, MIN_FIT = 0.5f;
    /** The design height of a toast, so that the unit is cardHeight / CARD_UNITS. */
    static final float CARD_UNITS = 150f;

    private FlyoutArrowPlan() {}

    /** The unit in pixels for a card of this height. */
    static float unit(float cardH) { return cardH / CARD_UNITS; }

    static boolean valid(int dir) { return dir >= UP && dir <= RIGHT; }

    /** The unit vector pointing away from the card: out = {x, y}. */
    static void outward(int dir, float[] out) {
        out[0] = dir == LEFT ? -1f : (dir == RIGHT ? 1f : 0f);
        out[1] = dir == UP ? -1f : (dir == DOWN ? 1f : 0f);
    }

    /** The middle of the card edge a direction belongs to: out = {x, y}. */
    static void edgeMid(int dir, float x, float y, float w, float h, float[] out) {
        out[0] = dir == LEFT ? x : (dir == RIGHT ? x + w : x + w / 2f);
        out[1] = dir == UP ? y : (dir == DOWN ? y + h : y + h / 2f);
    }

    /**
     * Maps a local point to the screen. lx runs along the edge, ly is negative outward. extra shifts the whole arrow
     * outward in units (the rest and drift offset). scale shrinks the arrow toward its edge midpoint (the screen fit).
     * out = {x, y}.
     */
    static void toScreen(int dir, float lx, float ly, float extra, float scale, float unit, float ex, float ey, float[] out) {
        float d = (-ly + extra) * scale * unit;
        float a = lx * scale * unit;
        // the tangent along the edge: x for UP and DOWN, y for LEFT and RIGHT
        if (dir == LEFT) { out[0] = ex - d; out[1] = ey + a; }
        else if (dir == RIGHT) { out[0] = ex + d; out[1] = ey + a; }
        else if (dir == UP) { out[0] = ex + a; out[1] = ey - d; }
        else { out[0] = ex + a; out[1] = ey + d; }
    }

    /** The outward offset in units for a fade value 0 to 1: -REST_IN at rest, DRIFT further out when done. Reduce effects: final place, no drift. */
    static float offset(float p, boolean reduce) {
        if (reduce) return DRIFT - REST_IN;
        float q = p < 0f ? 0f : (p > 1f ? 1f : p);
        return -REST_IN + q * DRIFT;
    }

    /** The room an arrow needs from the card edge, in pixels. */
    static float need(float unit) { return (REACH + SCREEN_SAFE) * unit; }

    /** The scale that fits an arrow into this room: 1 when it fits, never below MIN_FIT. */
    static float fit(float room, float unit) {
        if (unit <= 0f) return 1f;
        float free = room - SCREEN_SAFE * unit;
        return Math.max(MIN_FIT, Math.min(1f, free / (REACH * unit)));
    }

    /** The room from the card edge to the screen edge, in pixels. */
    static float room(int dir, float cardX, float cardY, float cardW, float cardH, float screenW, float screenH) {
        switch (dir) {
            case UP: return cardY;
            case DOWN: return screenH - (cardY + cardH);
            case LEFT: return cardX;
            case RIGHT: return screenW - (cardX + cardW);
            default: return 0f;
        }
    }

    /** The one scale all four arrows use for a card on a screen: the tightest side decides. */
    static float commonFit(float cardX, float cardY, float cardW, float cardH, float screenW, float screenH) {
        float u = unit(cardH), k = 1f;
        for (int d = UP; d <= RIGHT; d++) k = Math.min(k, fit(room(d, cardX, cardY, cardW, cardH, screenW, screenH), u));
        return k;
    }

    /** How far to move the card inward so every arrow has its room: out = {dx, dy}. A card too big for both sides is centred. */
    static void nudge(float cardX, float cardY, float cardW, float cardH, float screenW, float screenH, float[] out) {
        float need = need(unit(cardH));
        out[0] = shift(cardX, screenW - (cardX + cardW), need);
        out[1] = shift(cardY, screenH - (cardY + cardH), need);
    }

    private static float shift(float before, float after, float need) {
        if (before >= need && after >= need) return 0f;
        if (before + after < 2f * need) return (after - before) / 2f;
        return before < need ? need - before : after - need;
    }

    /** The arrow colour from the theme accent, a light tint. Falls back to lavender. */
    static final int LIGHT_FALLBACK = 0xFFC9C6E8;

    static int lightColor(int accent) { return accent == 0 ? LIGHT_FALLBACK : mix(accent, 0xFFFFFFFF, 0.62f); }

    /** A plain ARGB mix, the same as Ui.mix without the Android Color class (so it can be tested on a JVM). */
    static int mix(int c1, int c2, float t) {
        float s = 1f - t;
        int a = Math.round(((c1 >>> 24) & 255) * s + ((c2 >>> 24) & 255) * t);
        int r = Math.round(((c1 >> 16) & 255) * s + ((c2 >> 16) & 255) * t);
        int g = Math.round(((c1 >> 8) & 255) * s + ((c2 >> 8) & 255) * t);
        int b = Math.round((c1 & 255) * s + (c2 & 255) * t);
        return (a << 24) | (r << 16) | (g << 8) | b;
    }
}
