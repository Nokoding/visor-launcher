package com.nokoding.deck;

/**
 * 2.59 NIGHT LIGHT TEST: the steps. Pure Java, the caller gives the clock and does the switching.
 *
 * Each method is switched on (APPLY), then shown for up to 15 seconds with a question (ASK). OK saves it. RIGHT, no
 * answer or a refusal goes to the next one. BACK stops. Whenever the step changes without a yes, the caller switches
 * the old method off first, so a wrong picture cannot stay.
 */
final class NightTest {
    static final int APPLY = 0, ASK = 1, DONE = 2;
    static final long ASK_MS = 15_000, APPLY_MS = 15_000;

    private final int[] list;
    private int i, state;
    private long deadline;
    /** The method that got the yes, else 0. */
    int chosen;
    boolean stopped;
    /** How many the box took and showed the question for. */
    int shown;
    /** 2.60: an index in NightColor.BOOSTS. UP and DOWN change it while a matrix is asked about. */
    int boost;

    NightTest(int[] methods, long now) {
        list = methods.clone();
        state = list.length == 0 ? DONE : APPLY;
        deadline = now + APPLY_MS;
    }

    int state() { return state; }

    /** The method being tried, or 0 when done. */
    int method() { return state == DONE ? 0 : list[i]; }

    /** Which step this is, so a late answer of an earlier one is ignored. */
    int step() { return i; }

    long secondsLeft(long now) { return Math.max(0, (deadline - now + 999) / 1000); }

    /** The switching of step s ended. */
    void applied(int s, boolean ok, long now) {
        if (state != APPLY || s != i) return;
        if (!ok) { next(now); return; }
        state = ASK;
        shown++;
        deadline = now + ASK_MS;
    }

    void yes() {
        if (state != ASK) return;
        chosen = list[i];
        state = DONE;
    }

    /** UP or DOWN. True when the picture has to be sent again. It gives the full time to look. */
    boolean brighter(int by, long now) {
        if (state != ASK || NightLadder.base(list[i]) != NightLadder.MATRIX) return false;
        int b = NightColor.boostIndex(boost + by);
        deadline = now + ASK_MS;
        if (b == boost) return false;
        boost = b;
        return true;
    }

    /** RIGHT. */
    void skip(long now) { if (state == ASK) next(now); }

    void stop() {
        if (state == DONE) return;
        stopped = true;
        state = DONE;
    }

    void tick(long now) { if (state != DONE && now >= deadline) next(now); }

    private void next(long now) {
        if (i + 1 < list.length) {
            i++;
            boost = 0;
            state = APPLY;
            deadline = now + APPLY_MS;
        } else {
            state = DONE;
        }
    }
}
