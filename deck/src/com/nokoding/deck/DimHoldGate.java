package com.nokoding.deck;

/**
 * 2.31 brightness hold key: tracks the hold key (R1 by default) like stick volume does and never takes it, and sees the
 * right stick click (R3) while it is held, which toggles night light. Pure Java, no allocation.
 *
 * Inside Deck R1 is also the shoulder key. So that R1 alone still does that, Deck reads TAP: the key came up and no
 * brightness gesture happened while it was down (gestureSerial is the same as when it went down).
 */
final class DimHoldGate {
    static final int KEY_R3 = 107;
    static final int NONE = 0, TOGGLE_NIGHT = 1, TAP = 2;

    private final HoldKey key = new HoldKey();
    private int holdKey;
    private long serialAtDown;
    private boolean r3Taken;

    /** Results of the last onKey call, reused. */
    int act;
    boolean taken;

    void config(int holdKey) {
        this.holdKey = holdKey > 0 ? holdKey : 0;
        if (this.holdKey == 0) reset();
    }

    int holdKey() { return holdKey; }

    boolean enabled() { return holdKey != 0; }

    boolean held(long now) { return holdKey != 0 && key.held(now); }

    /** A stick event happened while held: keeps the hold from going stale. */
    void touch(long now) { key.touch(now); }

    void reset() { key.reset(); r3Taken = false; }

    /**
     * One key event.
     * @param repeat the repeat count (only first presses count)
     * @param gestureSerial a number that grows with every brightness gesture, from the hub
     * Sets act and taken. The hold key itself is never taken.
     */
    void onKey(int code, boolean down, int repeat, long now, long gestureSerial) {
        act = NONE;
        taken = false;
        if (holdKey == 0) return;
        if (code == holdKey) {
            if (down) {
                if (repeat == 0 && key.press(now)) serialAtDown = gestureSerial;
            } else if (key.release()) {
                if (gestureSerial == serialAtDown) act = TAP;
            }
            return;
        }
        if (code == KEY_R3) {
            if (down) {
                if (repeat == 0 && key.held(now)) { r3Taken = true; act = TOGGLE_NIGHT; taken = true; }
                else if (r3Taken) taken = true;
            } else if (r3Taken) {
                r3Taken = false;
                taken = true;
            }
        }
    }
}
