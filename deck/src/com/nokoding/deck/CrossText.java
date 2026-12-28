package com.nokoding.deck;

/** 2.37: one line of text that cross fades to the next one. Pure Java, the caller supplies the clock. */
final class CrossText {
    static final long FADE_MS = 200;

    String now = "", before = "";
    private long since;
    private boolean instant = true;

    /** Shows text. A change fades over FADE_MS, or swaps at once when instant (Reduce effects). */
    void set(String text, long at, boolean atOnce) {
        String t = text == null ? "" : text;
        if (t.equals(now)) return;
        before = now;
        now = t;
        since = at;
        instant = atOnce;
    }

    /** The opacity of the new line, 0 to 1. The old one has 1 minus this. */
    float in(long at) { return instant ? 1f : KnobMath.clamp((at - since) / (float) FADE_MS); }

    boolean running(long at) { return !instant && at - since < FADE_MS; }

    void clear() { now = before = ""; instant = true; }
}
