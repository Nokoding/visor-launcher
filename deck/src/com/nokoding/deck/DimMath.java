package com.nokoding.deck;

/**
 * 2.31 software dim: the numbers. Pure Java, no Android types, no allocation.
 *
 * A level is the visible brightness in percent: 100 is the screen as it is, lower is darker. The overlay is a black
 * layer whose alpha is 1 minus the level. A floor (default 15, never below 5) keeps the picture readable, so the user
 * can never blank the screen and lose the UI. The idle dim multiplies the manual level down, and may go under the floor
 * but never under HARD_MIN. The night light's colour is in NightColor, and only its overlay layer is mixed in here.
 */
final class DimMath {
    private DimMath() {}

    static final int LEVEL_MAX = 100, HARD_MIN = 5, FLOOR_DEFAULT = 15, FLOOR_MAX = 50;
    /** The most black the overlay may ever have: the screen is never fully covered. */
    static final float ALPHA_CAP = 0.95f;

    /** DIM FLOOR choices (percent). */
    static final int[] FLOORS = {5, 10, 15, 20, 30, 40};
    /** IDLE DIM LEVEL choices (percent of the manual level). */
    static final int[] IDLE_LEVELS = {15, 25, 35, 50, 65};
    static final int IDLE_LEVEL_DEFAULT = 35;

    static int floor(int f) { return f < HARD_MIN ? HARD_MIN : (f > FLOOR_MAX ? FLOOR_MAX : f); }

    static int floorIndex(int f) {
        int best = 0;
        for (int i = 0; i < FLOORS.length; i++) if (Math.abs(FLOORS[i] - f) < Math.abs(FLOORS[best] - f)) best = i;
        return best;
    }

    static int idleLevelIndex(int v) {
        int best = 0;
        for (int i = 0; i < IDLE_LEVELS.length; i++) if (Math.abs(IDLE_LEVELS[i] - v) < Math.abs(IDLE_LEVELS[best] - v)) best = i;
        return best;
    }

    /** A manual level held between the floor and 100. */
    static int clampLevel(int level, int floor) {
        int f = floor(floor);
        return level < f ? f : (level > LEVEL_MAX ? LEVEL_MAX : level);
    }

    static float clampF(float v, float lo, float hi) { return Float.isNaN(v) ? hi : (v < lo ? lo : (v > hi ? hi : v)); }

    /**
     * The visible level the screen should show: the manual level (never under the floor), times the idle level when the
     * idle dim is on, never under HARD_MIN.
     */
    static float effective(int manual, int floor, boolean idle, int idleLevel) {
        float base = clampLevel(manual, floor);
        if (idle) base = base * clampF(idleLevel, HARD_MIN, LEVEL_MAX) / 100f;
        return base < HARD_MIN ? HARD_MIN : base;
    }

    /** The safety rule when Deck starts or the screen wakes: a very low saved level comes back to at least the floor. */
    static int safeStart(int saved, int floor) { return clampLevel(saved, floor); }

    /** Black alpha (0 to ALPHA_CAP) for a visible level in percent. */
    static float blackAlpha(float visible) {
        float v = clampF(visible, 0f, LEVEL_MAX);
        return clampF(1f - v / 100f, 0f, ALPHA_CAP);
    }

    /**
     * The single ARGB colour of the overlay: the night layer (NightColor.tint, or 0) under the black dim layer, composed
     * with source over so one fill does the work of two windows.
     * @param visible visible level in percent (100 draws nothing)
     * @param tint    the night layer as ARGB
     */
    static int overlayColor(float visible, int tint) {
        float amber = alphaOf(tint) / 255f;
        float black = blackAlpha(visible);
        float a = black + amber * (1f - black);
        if (a > ALPHA_CAP) a = ALPHA_CAP;
        if (a <= 0.0005f) return 0;
        float k = Math.min(1f, amber * (1f - black) / a);   // the night layer's share of the colour
        int r = Math.round(((tint >> 16) & 0xFF) * k), g = Math.round(((tint >> 8) & 0xFF) * k), b = Math.round((tint & 0xFF) * k);
        int al = Math.round(a * 255f);
        if (al > 255) al = 255;
        return (al << 24) | (r << 16) | (g << 8) | b;
    }

    static int alphaOf(int argb) { return (argb >>> 24) & 0xFF; }

    /** Extra Dim strength (0 to 100) for a visible level: the darker the level, the stronger the strength. */
    static int extraStrength(float visible) {
        float v = clampF(visible, HARD_MIN, LEVEL_MAX);
        return Math.round(100f - v);
    }

    /** Text such as "60 PERCENT" for the HUD and the rows. */
    static String label(int level) { return level + " PERCENT"; }
}
