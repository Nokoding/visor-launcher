package com.nokoding.deck;

/**
 * 2.31 clear animation: the timeline of dismissed notification cards, like a phone's notification center. Pure Java, a
 * fake clock tests it, nothing is allocated while it runs.
 *
 * FULL: every dismissed card slides up and fades, together, with a small stagger (the first six cards only, so the whole
 * thing stays under 900 ms for any number of cards), and its text is backspaced away, last character first, body then
 * title, for the first 80 characters only. The cards that stay close up behind them with one eased move. FADE ONLY:
 * the cards fade together and the rest close up, no typing and no slide. OFF, or Reduce effects: nothing runs, the
 * final state shows at once.
 *
 * Any key finishes it at once (finish()), like the other Deck animations.
 */
final class NoteClear {
    static final int FULL = 0, FADE = 1, OFF = 2;
    static final String[] NAMES = {"FULL", "FADE ONLY", "OFF"};
    static final int DEFAULT = FULL;
    /** The most characters of a card that are typed away. */
    static final int TYPE_MAX = 80;
    /** Only this many cards are staggered. */
    static final int STAGGER_CAP = 6;
    static final long MAX_MS = 900, CARD_FULL_MS = 420, CARD_FADE_MS = 260, STEP_MS = 70;
    static final long CLOSE_AT_FULL = 60, CLOSE_MS_FULL = 340, CLOSE_AT_FADE = 40, CLOSE_MS_FADE = 220;
    /** How far a card rises while it leaves, as a share of its height. */
    static final float RISE = 0.45f;

    private int mode = OFF, count;
    private long start, total;

    static int clampMode(int m) { return m < 0 || m > OFF ? DEFAULT : m; }

    /**
     * Starts a run for n cards. With OFF or Reduce effects, or no cards, nothing is active and the final state is the
     * current one.
     */
    void begin(long now, int n, int mode, boolean reduce) {
        this.mode = clampMode(mode);
        this.count = n < 0 ? 0 : n;
        this.start = now;
        if (this.mode == OFF || reduce || n <= 0) { this.mode = OFF; total = 0; return; }
        long card = this.mode == FULL ? CARD_FULL_MS : CARD_FADE_MS;
        long lastCardEnd = card + stagger(Math.min(count, STAGGER_CAP) - 1);
        long closeEnd = (this.mode == FULL ? CLOSE_AT_FULL + CLOSE_MS_FULL : CLOSE_AT_FADE + CLOSE_MS_FADE);
        total = Math.max(lastCardEnd, closeEnd);
    }

    /** The start delay of the card with index i (0 first). FADE ONLY has none. */
    long stagger(int i) {
        if (mode != FULL || count <= 1) return 0;
        int m = Math.min(count, STAGGER_CAP);
        long step = Math.min(STEP_MS, (MAX_MS - CARD_FULL_MS) / Math.max(1, m - 1));
        int k = i < 0 ? 0 : (i > m - 1 ? m - 1 : i);
        return step * k;
    }

    long totalMs() { return total; }

    boolean active(long now) { return mode != OFF && total > 0 && now - start >= 0 && now - start < total; }

    int mode() { return mode; }

    /** A key was pressed: the run is over, the final state shows. */
    void finish() { total = 0; }

    private static float clamp01(float v) { return v < 0f ? 0f : (v > 1f ? 1f : v); }

    /** Eased 0 to 1, the same curve as the dim fades. */
    static float ease(float t) { return DimFade.ease(t); }

    /** Progress 0 to 1 of the card with index i. 1 when nothing runs. */
    float cardP(long now, int i) {
        if (!active(now)) return 1f;
        long card = mode == FULL ? CARD_FULL_MS : CARD_FADE_MS;
        return clamp01((now - start - stagger(i)) / (float) card);
    }

    /** Opacity of a leaving card. */
    float alpha(long now, int i) { return 1f - ease(cardP(now, i)); }

    /** How far up a leaving card has risen, 0 to RISE of its height. FADE ONLY does not rise. */
    float rise(long now, int i) { return mode == FULL ? RISE * ease(cardP(now, i)) : 0f; }

    /** Closing up of the cards that stay: 0 at the start (still at the old place) to 1 (at the new place). */
    float closeP(long now) {
        if (!active(now)) return 1f;
        long at = mode == FULL ? CLOSE_AT_FULL : CLOSE_AT_FADE, ms = mode == FULL ? CLOSE_MS_FULL : CLOSE_MS_FADE;
        return ease(clamp01((now - start - at) / (float) ms));
    }

    /** Where a staying card is drawn: from its old place to its new one. */
    float closeY(long now, float oldY, float newY) {
        float p = closeP(now);
        return oldY + (newY - oldY) * p;
    }

    /**
     * The characters still shown of a card's title and body while they are backspaced away: the body goes first, then
     * the title, and only the first TYPE_MAX characters of each are typed (a longer text is cut at TYPE_MAX at once).
     * Typing takes the first 80 percent of the card's time. Writes the two counts to out[0] (title) and out[1] (body).
     */
    void visible(long now, int i, int titleLen, int bodyLen, int[] out) {
        int t = Math.min(Math.max(0, titleLen), TYPE_MAX), b = Math.min(Math.max(0, bodyLen), TYPE_MAX);
        if (mode != FULL) { out[0] = Math.max(0, titleLen); out[1] = Math.max(0, bodyLen); return; }   // FADE ONLY: the text stays as it is
        if (!active(now)) { out[0] = 0; out[1] = 0; return; }
        float tp = clamp01(cardP(now, i) / 0.8f);
        int gone = Math.round((t + b) * tp);
        int bodyGone = Math.min(b, gone);
        out[1] = b - bodyGone;
        out[0] = t - Math.min(t, gone - bodyGone);
    }

    /** True while characters are being deleted for card i (the caret shows). */
    boolean typing(long now, int i) { return mode == FULL && active(now) && cardP(now, i) < 0.8f; }
}
