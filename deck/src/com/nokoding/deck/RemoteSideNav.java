package com.nokoding.deck;

/**
 * 2.28 remote mode only: Samsung style Left and Right in Setup and the control center. Right on a row that opens a deeper page
 * enters it, like OK. Left on a plain row at the leftmost column, or anywhere on a sub page, goes back, like Back. A row that
 * holds a value still steps the value with both keys. Everything else moves as before. A gamepad is never affected, the caller
 * only asks while the last input is a remote (RemoteUi.live). Pure decision, no Android.
 * 2.33: none of this applies while the focus is on a section strip (the tabs of Setup or the control center). There Left and Right
 * only move between sections and wrap at both ends, in remote mode and with a gamepad. 2.28 to 2.32 let Left on the first section
 * count as "leftmost" and go back, so Left never reached the last section.
 */
final class RemoteSideNav {
    private RemoteSideNav() {}

    /** What the key does. */
    static final int STEP = 0, ENTER = 1, BACK = 2;
    /** What the focused row is. VALUE steps with Left and Right. ENTRY opens a deeper page. PLAIN is anything else. */
    static final int VALUE = 0, ENTRY = 1, PLAIN = 2;

    /**
     * @param dx      -1 for Left, 1 for Right
     * @param kind    VALUE, ENTRY or PLAIN
     * @param atLeft  nothing to the left of the focus on this page (the first section, the first column)
     * @param atRight nothing to the right of the focus (always true for a Setup row)
     * @param subPage this page is below another one (a Setup sub page, the actions page of an app)
     */
    static int decide(int dx, int kind, boolean atLeft, boolean atRight, boolean subPage) {
        return decide(dx, kind, atLeft, atRight, subPage, false);
    }

    /** 2.33: the whole gate. A gamepad (remote false) always steps, so does the focus on a section strip. */
    static int act(boolean remote, int dx, int kind, boolean atLeft, boolean atRight, boolean subPage, boolean onStrip) {
        return remote ? decide(dx, kind, atLeft, atRight, subPage, onStrip) : STEP;
    }

    /** Same, with onStrip: the focus is on a section strip, where the rule never applies (2.33). */
    static int decide(int dx, int kind, boolean atLeft, boolean atRight, boolean subPage, boolean onStrip) {
        if (onStrip) return STEP;
        if (kind == VALUE) return STEP;
        if (dx > 0) return kind == ENTRY && atRight ? ENTER : STEP;
        if (dx < 0) return subPage || atLeft ? BACK : STEP;
        return STEP;
    }
}
