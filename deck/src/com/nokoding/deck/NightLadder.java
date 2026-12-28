package com.nokoding.deck;

/**
 * 2.59 night light: which way draws it. Pure Java.
 *
 * Best first: COLOR MATRIX (SurfaceFlinger, through Deck's own adb client), NIGHT DISPLAY (Android's own night light
 * setting), OVERLAY (a see through layer). Nothing but the user's eyes can tell whether the first two show anything,
 * so a real method is used only after the user said yes to it in the NIGHT LIGHT TEST, also when its row is picked by
 * hand (2.60: on the user's box both turned the picture nearly black). Until then it is the overlay.
 *
 * 2.60: the yes also says how: with the GPU putting the picture together (SurfaceFlinger 1008, or the Amlogic composer's
 * own switch) the display chip that got the colours wrong is left out.
 */
final class NightLadder {
    private NightLadder() {}

    static final int AUTO = 0, MATRIX = 1, DISPLAY = 2, OVERLAY = 3;
    static final String[] NAMES = {"AUTO", "COLOR MATRIX", "NIGHT DISPLAY", "OVERLAY"};
    /** The range Android keeps the Night Display temperature in. */
    static final int DISPLAY_MIN_K = 2596, DISPLAY_MAX_K = 4082;

    static int way(int w) { return w >= AUTO && w <= OVERLAY ? w : AUTO; }

    /** What the test can say yes to besides plain MATRIX and DISPLAY. */
    static final int MATRIX_GPU = 4, MATRIX_CHIP = 5, DISPLAY_CHIP = 6;
    /** The GPU switches: none, SurfaceFlinger's, the Amlogic composer's. */
    static final int FIX_NONE = 0, FIX_GPU = 1, FIX_CHIP = 2;

    static int tested(int t) { return t == MATRIX || t == DISPLAY || (t >= MATRIX_GPU && t <= DISPLAY_CHIP) ? t : 0; }

    /** MATRIX or DISPLAY, whatever switch it needs, or 0. */
    static int base(int t) { return t == MATRIX || t == MATRIX_GPU || t == MATRIX_CHIP ? MATRIX : (t == DISPLAY || t == DISPLAY_CHIP ? DISPLAY : 0); }

    static int fix(int t) { return t == MATRIX_GPU ? FIX_GPU : (t == MATRIX_CHIP || t == DISPLAY_CHIP ? FIX_CHIP : FIX_NONE); }

    static String label(int t) {
        int b = base(t);
        return NAMES[b == 0 ? OVERLAY : b] + (fix(t) == FIX_GPU ? " THROUGH THE GPU" : fix(t) == FIX_CHIP ? " THROUGH THE GPU, WAY 2" : "");
    }

    /** The test's order: the ways round the display chip first. */
    static int[] candidates(boolean adb, boolean secure) {
        if (adb && secure) return new int[]{MATRIX_GPU, MATRIX_CHIP, DISPLAY_CHIP, MATRIX, DISPLAY};
        if (adb) return new int[]{MATRIX_GPU, MATRIX_CHIP, MATRIX};
        return secure ? new int[]{DISPLAY} : new int[0];
    }

    static final String CHIP_PROP = "debug.hwc.force_gpu";

    /** Switches the GPU way on or off. The property is read back, because setprop says little. */
    static String gpuCommand(int fix, boolean on) {
        String v = on ? "1" : "0";
        return fix == FIX_GPU ? "service call SurfaceFlinger 1008 i32 " + v : "setprop " + CHIP_PROP + " " + v + "; getprop " + CHIP_PROP;
    }

    static boolean gpuTaken(int fix, boolean on, String text) {
        return fix == FIX_GPU ? NightColor.accepted(text, 1) : text != null && text.trim().equals(on ? "1" : "0");
    }

    /**
     * @param way     the method row
     * @param tested  the method the user said yes to, or 0
     * @param matrix  adb is there (or expected) and SurfaceFlinger has not refused
     * @param display WRITE_SECURE_SETTINGS is held and no write has failed
     * @param boxOwn  the box's own Night Display is on and Deck did not switch it on: it is left alone
     */
    static int pick(int way, int tested, boolean matrix, boolean display, boolean boxOwn) {
        int yes = base(tested);
        if (boxOwn || yes == 0 || needsTest(way, tested)) return OVERLAY;
        if (way == OVERLAY) return OVERLAY;
        return (yes == MATRIX ? matrix : display) ? yes : OVERLAY;
    }

    /** A real method was picked by hand that never got a yes. */
    static boolean needsTest(int way, int tested) { return (way == MATRIX || way == DISPLAY) && base(tested) != way; }

    /** The temperature written for NIGHT DISPLAY: a ramp starts at the coolest one Android takes. */
    static int displayKelvin(int kelvin, float level) {
        int k = Math.max(DISPLAY_MIN_K, Math.min(DISPLAY_MAX_K, kelvin));
        float l = Math.max(0f, Math.min(1f, level));
        return Math.round(DISPLAY_MAX_K + (k - DISPLAY_MAX_K) * l);
    }

    static boolean stops(int kelvin) { return kelvin < DISPLAY_MIN_K; }

    // ---- settings from before 2.59

    /** The saved warmth, else the old LOW, MEDIUM, HIGH moved over, else 2700 K. */
    static int warmth(int saved, int oldStrength) {
        if (saved > 0) return NightColor.kelvinOfStep(NightColor.stepOfKelvin(saved));
        if (oldStrength < 0) return NightColor.WARM_DEFAULT;
        return oldStrength == 0 ? 3700 : (oldStrength == 1 ? 3300 : 2900);
    }

    /** The saved method row, else NIGHT DISPLAY for someone who had picked NIGHT DISPLAY (TRY), else AUTO. */
    static int wayFrom(int saved, int oldMethod) {
        if (saved >= 0) return way(saved);
        return oldMethod == 1 ? DISPLAY : AUTO;
    }
}
