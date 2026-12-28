package com.nokoding.visorlink;

/**
 * 1.17 when the phone's keyboard opens and closes by itself, from the TV's FOCUS messages (docs/specs/mouse-keyboard.md).
 * A keyboard the person opened is theirs, and one they closed stays closed until the field is gone and another comes.
 * Pure Java: it only says what to do.
 */
final class AutoKeyboard {
    static final int NOTHING = 0, OPEN = 1, CLOSE = 2, RELAYOUT = 3;
    /** The kinds of the contract. */
    static final int UNKNOWN = 0, TEXT = 1, NUMBER = 2, ADDRESS = 3, SEARCH = 4, PASSWORD = 5;

    boolean enabled = true;
    private boolean field, byTv, closedByHand;
    private int kind;

    int kind() { return field ? kind : UNKNOWN; }

    /** A FOCUS message. typing is whether the phone's keyboard is open now. */
    int focus(boolean on, int what, boolean typing) {
        if (!on) {
            boolean close = byTv && typing && enabled;
            reset();
            return close ? CLOSE : NOTHING;
        }
        int k = what >= TEXT && what <= PASSWORD ? what : UNKNOWN;
        boolean other = field && k != kind;
        field = true;
        kind = k;
        if (!enabled) return NOTHING;
        if (typing) return other && byTv ? RELAYOUT : NOTHING;
        return apply(false);
    }

    /** When the connection is ready, or the switch was turned on: a field that waits gets its keyboard. */
    int apply(boolean typing) {
        if (!enabled || !field || typing || closedByHand) return NOTHING;
        byTv = true;
        return OPEN;
    }

    void openedByHand() { byTv = false; }

    void closedByHand() {
        byTv = false;
        if (field) closedByHand = true;
    }

    /** Closed for another reason, such as a phone that shows no keyboard. */
    void closed() { byTv = false; }

    void reset() {
        field = false;
        byTv = false;
        closedByHand = false;
        kind = UNKNOWN;
    }
}
