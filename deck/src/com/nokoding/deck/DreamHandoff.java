package com.nokoding.deck;

/**
 * 2.32: the short note from the screensaver to Deck's home. When the dream has faded to black and calls wakeUp(), it marks the
 * time here. HomeActivity comes to the front a moment later (a different component, same process) and claims the mark, once,
 * to fade in from black. A mark nobody claims in HANDOFF_WINDOW_MS is stale (the system showed another app), so a later start of
 * Deck does not fade in for no reason. Pure Java: the caller passes the clock.
 */
final class DreamHandoff {
    private DreamHandoff() {}

    private static long markedAt = -1;

    static synchronized void mark(long now) { markedAt = now; }

    /** True once for each mark, and only inside the window. */
    static synchronized boolean claim(long now) {
        long m = markedAt;
        markedAt = -1;
        return m >= 0 && now >= m && now - m <= DreamExitPlan.HANDOFF_WINDOW_MS;
    }

    static synchronized void clear() { markedAt = -1; }

    static synchronized boolean pending() { return markedAt >= 0; }
}
