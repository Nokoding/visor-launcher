package com.nokoding.deck;

/** 2.47: the pure rules of a note's flyout opened from the control center's NOTIFICATIONS list. */
final class NoteListPlan {
    private NoteListPlan() {}

    /** The flyout has to stay: something is still open over the note. */
    static final long KEEP = -1;

    /**
     * How long until the flyout leaves the list: KEEP while it is in use, 0 for now, else the wait for the closing
     * movement (closedAt, 0 when there is none) and for a message under the card (hintUntil, 0 when there is none).
     */
    static long endIn(boolean noteThere, boolean flyActive, boolean voiceActive, boolean expanded, long now, long closedAt, long hintUntil) {
        if (!noteThere) return 0;
        if (flyActive || voiceActive || expanded) return KEEP;
        long at = closedAt > 0 ? closedAt + NoteFlyout.CLOSE_MS : 0;
        at = Math.max(at, hintUntil);
        return Math.max(0, at - now);
    }

    /** The next note row from index from in direction d (-1 or 1), or -1 when there is none. */
    static int step(boolean[] isNote, int from, int d) {
        for (int i = from + d; i >= 0 && i < isNote.length; i += d) if (isNote[i]) return i;
        return -1;
    }

    /**
     * Who gets a key while the list owns a flyout. A down goes to the flyout while it is busy, or when the flyout already
     * took this key (its repeats). An up goes where its down went.
     */
    static boolean toFlyout(boolean down, boolean busy, boolean tookDown) {
        return down ? busy || tookDown : tookDown;
    }

    /** Puts a card of cw by ch with its middle at cx, cy, kept inside w by h with a margin. out[0] left, out[1] top. */
    static void place(float w, float h, float cw, float ch, float cx, float cy, float margin, float[] out) {
        out[0] = Math.max(margin, Math.min(w - margin - cw, cx - cw / 2f));
        out[1] = Math.max(margin, Math.min(h - margin - ch, cy - ch / 2f));
    }
}
