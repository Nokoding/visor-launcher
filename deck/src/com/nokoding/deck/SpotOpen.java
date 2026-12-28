package com.nokoding.deck;

/**
 * 2.55 SPOTIFY: how far the tile is open, 0 to 1. It waits a moment after the highlight arrives, so moving past it moves
 * nothing, and closes as soon as the highlight leaves. With Reduce effects there is no slide, only the wait. Pure Java.
 */
final class SpotOpen {
    static final long WAIT_MS = 150, OPEN_MS = 220, CLOSE_MS = 180;

    private boolean focused, instant;
    private long start;
    private float from;

    void focus(boolean on, long now, boolean effects) {
        instant = !effects;
        if (on == focused) return;
        from = value(now);
        focused = on;
        // a tile still part open carries on at once
        start = on && from <= 0f ? now + WAIT_MS : now;
    }

    /** Opens without the wait (Down was pressed on the closed tile). */
    void hurry(long now) {
        if (focused && now < start) start = now;
    }

    float value(long now) {
        if (now < start) return from;
        if (instant) return focused ? 1f : 0f;
        float p = Math.min(1f, (now - start) / (float) (focused ? OPEN_MS : CLOSE_MS));
        float e = 1f - (1f - p) * (1f - p) * (1f - p);
        return focused ? from + (1f - from) * e : from * (1f - e);
    }

    /** True while another frame is needed, the wait included. */
    boolean running(long now) {
        if (focused) return now < start || (!instant && now < start + OPEN_MS);
        return !instant && from > 0f && now < start + CLOSE_MS;
    }

    boolean focused() { return focused; }
}
