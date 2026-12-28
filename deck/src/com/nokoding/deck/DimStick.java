package com.nokoding.deck;

/**
 * 2.31 brightness stick: the right thumbstick while the hold key is down. Pure Java, no allocation.
 *
 * SPIN works like stick volume: spin the stick round its rim, clockwise is brighter (same angle logic, StickDial).
 * UP DOWN is the second choice: push the stick up for brighter and down for darker, with a repeat while it is held.
 * A flick without rotation does nothing in SPIN. The result is signed steps (positive brighter), capped per call.
 */
final class DimStick {
    static final int SPIN = 0, UPDOWN = 1;
    static final String[] MODE_NAMES = {"SPIN", "UP AND DOWN"};
    static final int MAX_JUMP = 4;
    /** Degrees of rotation for one brightness step in SPIN mode. */
    static final int SPIN_DEG = 40;

    private final StickDial dial = new StickDial();
    private final PsStick vert = new PsStick();
    private int mode = SPIN;
    private boolean invert;

    DimStick() { config(SPIN, false); }

    void config(int mode, boolean invert) {
        this.mode = mode == UPDOWN ? UPDOWN : SPIN;
        this.invert = invert;
        dial.detent = Math.toRadians(SPIN_DEG);
        reset();
    }

    int mode() { return mode; }

    /**
     * One stick position, -1 to 1 on each axis, y down as Android sends it.
     * @return signed steps, positive brighter (clockwise, or up), at most MAX_JUMP either way
     */
    int feed(float x, float y, long tMs) {
        if (Float.isNaN(x) || Float.isNaN(y) || Float.isInfinite(x) || Float.isInfinite(y)) return 0;
        int t;
        if (mode == UPDOWN) {
            t = vert.feed(-y, tMs);
        } else {
            dial.update(x, y, tMs);
            t = dial.ticks;
        }
        if (t > MAX_JUMP) t = MAX_JUMP;
        if (t < -MAX_JUMP) t = -MAX_JUMP;
        return invert ? -t : t;
    }

    /** The repeat of UP AND DOWN while the stick stays pushed. @return signed steps due now. */
    int poll(long tMs) {
        if (mode != UPDOWN) return 0;
        int t = vert.poll(tMs);
        return invert ? -t : t;
    }

    /** True while a repeat is wanted (the user posts a timer). */
    boolean repeating() { return mode == UPDOWN && vert.dir() != 0; }

    void reset() {
        dial.update(0f, 0f, 0L);
        vert.reset();
    }
}
