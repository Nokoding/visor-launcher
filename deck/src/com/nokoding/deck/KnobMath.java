package com.nokoding.deck;

/**
 * 2.37: the volume and brightness boxes of the control center. Styles, dial geometry, which arrows turn a grabbed box (2.39) and the
 * short ease of a value that changed. Pure Java, no Android.
 *
 * Angles are Android canvas angles: 0 is three o'clock and they grow clockwise. The dial covers 270 degrees with the gap at
 * the bottom.
 */
final class KnobMath {
    private KnobMath() {}

    static final int BAR = 0, VERTICAL = 1, KNOB = 2;
    static final String[] STYLE_NAMES = {"BAR", "VERTICAL", "KNOB"};
    /** The index is the pref value of KNOB DIRECTION. */
    static final String[] DIR_NAMES = {"CLOCKWISE UP", "COUNTERCLOCKWISE UP"};
    static final String K_VOL_STYLE = "ccVolStyle", K_BRIGHT_STYLE = "ccBrightStyle", K_KNOB_DIR = "ccKnobDir";
    static final float SWEEP = 270f;
    private static final float START_CW = 135f, START_CCW = 45f;

    /** A saved style, or KNOB (the default) for anything else. */
    static int style(int saved) { return saved >= BAR && saved <= KNOB ? saved : KNOB; }

    static float clamp(float f) { return f >= 0f ? Math.min(1f, f) : 0f; }

    /** Where the dial's arc starts (the empty end). */
    static float arcStart(boolean ccwUp) { return ccwUp ? START_CCW : START_CW; }

    /** The signed sweep of the lit arc for a value of f (0..1). Positive is clockwise. */
    static float arcSweep(float f, boolean ccwUp) { return (ccwUp ? -SWEEP : SWEEP) * clamp(f); }

    /** The angle of the pointer for a value of f. */
    static float angle(float f, boolean ccwUp) { return arcStart(ccwUp) + arcSweep(f, ccwUp); }

    /** True when a box of this style uses this arrow. BAR takes left and right, VERTICAL up and down, KNOB all four. */
    static boolean takes(int style, int dx, int dy) {
        if (dx == 0 && dy == 0) return false;
        if (style == BAR) return dx != 0;
        if (style == VERTICAL) return dy != 0;
        return true;
    }

    /** +1 raises (Right or Up), -1 lowers (Left or Down). */
    static int delta(int dx, int dy) {
        if (dx != 0) return dx > 0 ? 1 : -1;
        return dy < 0 ? 1 : (dy > 0 ? -1 : 0);
    }

    /** What an arrow does on a focused box: move the focus, change the value, or nothing at all. */
    static final int MOVE = 0, TURN = 1, STAY = 2;

    /**
     * 2.39: whether the focused box is grabbed. Focus alone never takes the arrows. OK grabs the box and OK or BACK lets go.
     * While grabbed the arrows of the box style change the value and the other arrows do nothing. A held key that was
     * already down when the box was grabbed never turns it.
     */
    static final class Grab {
        private boolean on, turned;

        /** Call whenever the focus moves or the page is rebuilt. */
        void reset() { on = false; turned = false; }

        boolean holding() { return on; }

        /** OK on the box: grabs it, or lets go. @return true when it is grabbed now. */
        boolean ok() {
            on = !on;
            turned = false;
            return on;
        }

        /** BACK. @return true when it let go (the menu then stays open). */
        boolean release() {
            if (!on) return false;
            reset();
            return true;
        }

        /** One arrow press or repeat on a focused box. @return MOVE, TURN or STAY. */
        int arrow(int style, int dx, int dy, boolean held) {
            if (!on) return MOVE;
            if (!takes(style, dx, dy) || (held && !turned)) return STAY;
            turned = true;
            return TURN;
        }
    }

    /** A value that glides to where it was last set, so nothing cuts. The first set and every set with instant jump. */
    static final class Ease {
        private float from, to;
        private long t0, ms;
        private boolean set;

        void set(float target, long now, long duration, boolean instant) {
            if (set && target == to && !instant) return;
            from = !set || instant ? target : value(now);
            to = target;
            t0 = now;
            ms = !set || instant ? 0 : duration;
            set = true;
        }

        float value(long now) {
            if (ms <= 0 || now - t0 >= ms) return to;
            float p = Math.max(0f, (now - t0) / (float) ms);
            float q = 1f - (1f - p) * (1f - p);
            return from + (to - from) * q;
        }

        boolean running(long now) { return ms > 0 && now - t0 < ms && from != to; }

        boolean isSet() { return set; }

        /** Forget the value, so the next set jumps. */
        void clear() { set = false; ms = 0; from = to = 0f; }
    }
}
