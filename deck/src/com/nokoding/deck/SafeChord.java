package com.nokoding.deck;

/**
 * 2.40: the emergency key that opens the SAFE MENU. Three ways, all hard to press by accident:
 * - remote: hold BACK and DOWN together for 5 seconds
 * - gamepad: hold SELECT, START and L1 together for 5 seconds
 * - any remote that cannot send two keys at once: press BACK 8 times within 5 seconds
 * Pure Java. Feed every key down and up, then ask due() on a timer.
 */
final class SafeChord {
    static final int BACK = 4, DOWN = 20, L1 = 102, START = 108, SELECT = 109;
    static final long HOLD_MS = 5000, TAP_WINDOW_MS = 5000;
    static final int TAPS = 8;

    private static final int[] KEYS = {BACK, DOWN, L1, START, SELECT};
    private final boolean[] held = new boolean[KEYS.length];
    private final long[] taps = new long[TAPS];
    private int tapCount;
    private long since = -1;
    private boolean fired;

    private static int slot(int code) {
        for (int i = 0; i < KEYS.length; i++) if (KEYS[i] == code) return i;
        return -1;
    }

    /** True while one of the two chords is fully held. */
    boolean armed() { return since >= 0; }

    /** A key went down (repeat is the event's repeat count). Returns true when this press completes the BACK taps. */
    boolean down(int code, int repeat, long now) {
        int s = slot(code);
        if (s >= 0) held[s] = true;
        update(now);
        if (code != BACK || repeat != 0) return false;
        taps[tapCount % TAPS] = now;
        tapCount++;
        if (tapCount >= TAPS && now - taps[tapCount % TAPS] <= TAP_WINDOW_MS) { tapCount = 0; return true; }
        return false;
    }

    void up(int code, long now) {
        int s = slot(code);
        if (s >= 0) held[s] = false;
        update(now);
    }

    void reset() {
        for (int i = 0; i < held.length; i++) held[i] = false;
        since = -1;
        fired = false;
        tapCount = 0;
    }

    private void update(long now) {
        boolean on = (held[0] && held[1]) || (held[2] && held[3] && held[4]);
        if (on) { if (since < 0) since = now; }
        else { since = -1; fired = false; }
    }

    /** True once, when a chord has been held long enough. */
    boolean due(long now) {
        if (since < 0 || fired || now - since < HOLD_MS) return false;
        fired = true;
        return true;
    }
}
