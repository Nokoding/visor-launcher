package com.nokoding.deck;

/**
 * 2.33: the section strips (Setup tabs, control center sections) wrap at both ends. Left on the first section goes to the last,
 * Right on the last goes to the first. The same for L1 and R1 and the channel keys. Pure, no Android.
 */
final class TabWrap {
    private TabWrap() {}

    /** The section after a step of d (negative or positive, any size) from idx on a strip of n sections. n below 1 gives 0. */
    static int next(int idx, int d, int n) {
        if (n < 1) return 0;
        int r = (idx + d) % n;
        return r < 0 ? r + n : r;
    }
}
