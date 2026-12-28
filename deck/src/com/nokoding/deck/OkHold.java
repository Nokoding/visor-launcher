package com.nokoding.deck;

/**
 * 2.43: tap or hold of OK, the default REPLY KEY. A short press keeps what OK always did (open the app in the flyout,
 * send in the review). Holding it for HOLD_MS starts the recording and letting go ends it. Pure Java: the caller runs the
 * timer and passes the times.
 */
final class OkHold {
    static final long HOLD_MS = 600;
    /** What a release means. */
    static final int NONE = 0, SHORT = 1, END_HOLD = 2;

    private int code = -1;
    private long at;
    private boolean fired;

    /** A first key down that may become a hold. */
    void down(int keyCode, long now) { code = keyCode; at = now; fired = false; }

    boolean holds(int keyCode) { return code == keyCode && code >= 0; }

    boolean pending() { return code >= 0 && !fired; }

    /** The timer ran. @return true once, when the key has been down long enough: start recording */
    boolean timer(long now) {
        if (code < 0 || fired || now - at < HOLD_MS) return false;
        fired = true;
        return true;
    }

    int up(int keyCode, long now) {
        if (!holds(keyCode)) return NONE;
        boolean was = fired;
        cancel();
        return was ? END_HOLD : SHORT;
    }

    void cancel() { code = -1; fired = false; }
}
