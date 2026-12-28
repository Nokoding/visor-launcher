package com.nokoding.deck;

import java.util.HashSet;

/**
 * 2.46: what a key does while the AirPlay code is up. No Android imports.
 *
 * The card over another app works like a note's flyout with one action: Down shows DISMISS, Down again does it,
 * Back cancels. Every other key goes to the app, and Back is only taken while there is something to cancel. A
 * gamepad whose D-pad is an axis uses the PS button the way it does on a note, and then Down.
 * The full screen on Deck's home has nothing behind it to steer, so Back, Down or OK dismiss at once.
 */
final class CodeKeys {
    static final int OTHER = 0, DOWN = 1, BACK = 2, OK = 3, ARROW = 4, PS = 5;
    static final int PASS = 0, TAKE = 1, ARM = 2, DISARM_TAKE = 3, DISMISS = 4;
    static final long ARM_MS = 4000;

    private long armedUntil;
    private final HashSet<Integer> held = new HashSet<>();

    boolean armed(long now) {
        return now < armedUntil;
    }

    boolean holds(int key) {
        return held.contains(key);
    }

    void reset() {
        armedUntil = 0;
    }

    /**
     * One key event. PASS means the key goes on to whoever would have had it. The release and the repeats of a
     * press that was taken are taken too, so nothing under the code sees half a press.
     *
     * @param key the real key code, to pair a release with its press
     */
    int on(int key, int kind, boolean down, boolean first, boolean full, long now) {
        if (!down) return held.remove(key) ? TAKE : PASS;
        if (!first) return held.contains(key) ? TAKE : PASS;
        int out = decide(kind, full, now);
        if (out == PASS) held.remove(key);
        else held.add(key);
        return out;
    }

    private int decide(int kind, boolean full, long now) {
        if (full) {
            if (kind == BACK || kind == DOWN || kind == OK) return DISMISS;
            return kind == ARROW ? TAKE : PASS;
        }
        boolean was = armed(now);
        if (kind == DOWN) return press(now);
        if (kind == PS && !was) {
            armedUntil = now + ARM_MS;
            return ARM;
        }
        armedUntil = 0;
        if (kind == BACK && was) return DISARM_TAKE;
        return PASS;
    }

    /** Down, from a key or from a gamepad's hat or stick. */
    int press(long now) {
        if (armed(now)) {
            armedUntil = 0;
            return DISMISS;
        }
        armedUntil = now + ARM_MS;
        return ARM;
    }
}
