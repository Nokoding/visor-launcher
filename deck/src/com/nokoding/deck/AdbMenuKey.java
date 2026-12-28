package com.nokoding.deck;

/**
 * 2.28 ADB LAB, OVERLAY KEYPAD: what the Menu key does. Pure Java.
 *
 * Hidden pad: Menu shows it at once, as in 2.27. Shown pad: a short press moves it to the next corner, a long press
 * (the key repeat after the first press) hides it. Back also closes it, as before. The same corner move is on the
 * channel keys (AdbKeypad), for a remote with no Menu key.
 *
 * A down that this class took is also taken on its up, so no orphan key up reaches the app in front.
 */
final class AdbMenuKey {
    static final int NONE = 0, SHOW = 1, CYCLE = 2, HIDE = 3;

    private boolean held, longDone, showedOnDown;

    /** True between a down this class took and its up. The caller returns true (key taken) while this holds. */
    boolean holding() { return held; }

    /** A key down. repeat is 0 for the first press. Returns what to do now. */
    int down(int repeat, boolean padVisible) {
        if (repeat <= 0) {
            held = true;
            longDone = false;
            showedOnDown = !padVisible;
            return showedOnDown ? SHOW : NONE;
        }
        if (!held || showedOnDown || longDone || !padVisible) return NONE;
        longDone = true;
        return HIDE;
    }

    /** The key up. Returns what to do now: a short press on a shown pad moves it. */
    int up() {
        if (!held) return NONE;
        held = false;
        return !showedOnDown && !longDone ? CYCLE : NONE;
    }

    void reset() { held = false; longDone = false; showedOnDown = false; }
}
