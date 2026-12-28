package com.nokoding.deck;

/**
 * 2.31: the timing of the note scene transitions against the real events. Pure Java, no clock inside.
 *
 * The TV panel is switched on by HDMI CEC when the box wakes, and it takes about 1 to 5 seconds to show a picture. The box
 * itself says "interactive" much earlier, so before 2.31 the wake transition ran and ended before the panel had a picture.
 * WAKE PANEL DELAY holds the scene black for a few seconds after the screen is on, then the transition starts.
 * SLEEP SETTLE is a short wait after the sleep transition ended (the scene is black) and before the lock action.
 * The CEC standby that turns the panel off is sent by Android when the box goes to sleep, so only the order of Deck's
 * own actions can be set here: transition fully played, settle, lock screen.
 *
 * Reduce effects makes both zero.
 */
final class TransitionTiming {
    private TransitionTiming() {}

    static final String PREF_WAKE = "wakePanelDelay", PREF_SETTLE = "sleepSettle";

    /** WAKE PANEL DELAY choices, in seconds (the row shows them, the index is saved). */
    static final int[] WAKE_SECONDS = {0, 1, 2, 3, 4};
    static final int WAKE_DEFAULT = 2;
    static final String[] WAKE_NAMES = {"0 S", "1 S", "2 S", "3 S", "4 S"};

    /** SLEEP SETTLE choices, in milliseconds. */
    static final int[] SETTLE_MS = {0, 200, 400, 800, 1500};
    static final int SETTLE_DEFAULT = 2;
    static final String[] SETTLE_NAMES = {"0 MS", "200 MS", "400 MS", "800 MS", "1500 MS"};

    /** The wait for the screen to be on, at most (the 2.23.1 limit). The delay comes on top of it. */
    static final long SCREEN_MAX_MS = SceneFade.HOLD_MAX_MS;
    /** The sleep callback runs this long after the transition's own time (the 2.23.1 margin). */
    static final long OUT_MARGIN_MS = 40;

    static int clampWake(int idx) { return idx < 0 || idx >= WAKE_SECONDS.length ? WAKE_DEFAULT : idx; }

    static int clampSettle(int idx) { return idx < 0 || idx >= SETTLE_MS.length ? SETTLE_DEFAULT : idx; }

    /** The panel delay for a saved index, in ms. 0 with Reduce effects. */
    static long wakeDelayMs(int idx, boolean reduce) { return reduce ? 0 : WAKE_SECONDS[clampWake(idx)] * 1000L; }

    /** The settle for a saved index, in ms. 0 with Reduce effects. */
    static long settleMs(int idx, boolean reduce) { return reduce ? 0 : SETTLE_MS[clampSettle(idx)]; }

    /** How long the black layer or the transition may hold in all: the screen wait, the delay and a margin. A last guard, the gate decides first. */
    static long holdCeilingMs(long delayMs) { return SCREEN_MAX_MS + Math.max(0, delayMs) + 1000; }

    /**
     * From the wake request to the moment the picture is meant to be up: the delay plus a little time for the screen itself.
     * A card that arrives with the wake gets this much extra time on screen, so the delay does not eat its scene time.
     */
    static long cardExtraMs(long now, long wakeStartedAt, long delayMs) {
        if (wakeStartedAt <= 0 || delayMs <= 0) return 0;
        long until = wakeStartedAt + delayMs + 700;
        return Math.max(0, until - now);
    }

    /** From the start of the sleep transition to the lock action: the transition, the margin and the settle. */
    static long lockAfterMs(long transitionMs, long settleMs) {
        return Math.max(0, transitionMs) + OUT_MARGIN_MS + Math.max(0, settleMs);
    }
}
