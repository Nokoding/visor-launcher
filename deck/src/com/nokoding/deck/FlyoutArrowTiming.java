package com.nokoding.deck;

/**
 * When the flyout arrows show, pure Java with a caller supplied clock.
 *
 * 2.37: they start to fade in the moment the flyout opens (ease out cubic over FADE_MS while they drift outward), the
 * bars first and the chevrons CHEV_LAG_MS later. The most they ever reach is MAX_ALPHA. When the flyout ends they fade
 * out and drift back over OUT_MS from wherever they were. Reduce effects: they are there at once and they go at once.
 */
final class FlyoutArrowTiming {
    static final long FADE_MS = 450, CHEV_LAG_MS = 40, OUT_MS = 200;
    static final float MAX_ALPHA = 0.75f;

    private boolean on, ending;
    private long startAt, endAt;
    private float endBar, endChev;

    /** The flyout opened at openedAt. */
    void begin(long openedAt) {
        on = true;
        ending = false;
        startAt = openedAt;
    }

    /** The flyout was dismissed, cancelled, confirmed or its card left. The arrows fade out from where they are. */
    void end(long now, boolean reduce) {
        if (!on || ending) return;
        endBar = bar(now, reduce);
        endChev = chev(now, reduce);
        ending = true;
        endAt = now;
        if (reduce) { endBar = endChev = 0f; }
    }

    /** Back to nothing (the card is gone and the fade out is over, or a new flyout is about to start). */
    void clear() { on = false; ending = false; }

    boolean isOn() { return on; }

    boolean isEnding() { return on && ending; }

    static float easeOutCubic(float t) {
        if (t <= 0f) return 0f;
        if (t >= 1f) return 1f;
        float u = 1f - t;
        return 1f - u * u * u;
    }

    private float rising(long now, long lag) {
        return easeOutCubic((now - startAt - lag) / (float) FADE_MS);
    }

    /** The progress 0 to 1 of the bars and the labels. */
    float bar(long now, boolean reduce) {
        if (!on) return 0f;
        if (ending) return falling(now, endBar);
        return reduce ? 1f : rising(now, 0);
    }

    /** The progress 0 to 1 of the chevrons (CHEV_LAG_MS behind the bars). */
    float chev(long now, boolean reduce) {
        if (!on) return 0f;
        if (ending) return falling(now, endChev);
        return reduce ? 1f : rising(now, CHEV_LAG_MS);
    }

    private float falling(long now, float from) {
        float t = (now - endAt) / (float) OUT_MS;
        if (t <= 0f) return from;
        if (t >= 1f) return 0f;
        return from * (1f - easeOutCubic(t));
    }

    /** The opacity of a part for its progress. A previewed (lit) arrow goes up to full opacity. */
    static float alpha(float progress, boolean lit) { return progress * (lit ? 1f : MAX_ALPHA); }

    /** True while the arrows can be seen or still move: draw them. */
    boolean live(long now, boolean reduce) {
        if (!on) return false;
        if (ending) return !reduce && now - endAt < OUT_MS;
        return true;
    }

    /** True while something changes from frame to frame (the fade in or the fade out): keep invalidating. */
    boolean animating(long now, boolean reduce) {
        if (!on || reduce) return false;
        if (ending) return now - endAt < OUT_MS;
        return now - startAt < FADE_MS + CHEV_LAG_MS;
    }
}
