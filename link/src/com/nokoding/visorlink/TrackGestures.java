package com.nokoding.visorlink;

/**
 * 1.12 mouse and keyboard: what fingers on the trackpad mean. One finger moves, a tap clicks, two fingers scroll, a two finger
 * tap is a right click, and a tap followed at once by a finger that stays is a held button (double tap and drag). Pure Java,
 * positions in dp and time in ms come with every call. Positions are the middle of all fingers.
 */
final class TrackGestures {
    interface Out {
        /** dx and dy in dp, over dt ms. */
        void move(float dx, float dy, long dt);
        /** Two finger travel in dp. */
        void scroll(float dx, float dy);
        void button(int button, boolean down);
        /** A click or the start of a drag: the screen gives a tick. */
        void tick();
    }

    static final long TAP_MS = 250, AGAIN_MS = 300;
    static final float SLOP = 5f, AGAIN_DP = 60f;

    private final Out out;
    private boolean touching, moved, two, pressed, ignore;
    private long downAt, lastAt, tapAt = Long.MIN_VALUE / 2;
    private float startX, startY, lastX, lastY, tapX, tapY;
    private int fingers;

    TrackGestures(Out out) { this.out = out; }

    /** The first finger. */
    void down(long t, float x, float y) {
        touching = true;
        moved = two = ignore = false;
        fingers = 1;
        downAt = lastAt = t;
        startX = lastX = x;
        startY = lastY = y;
        if (t - tapAt <= AGAIN_MS && Math.hypot(x - tapX, y - tapY) <= AGAIN_DP) {
            pressed = true;
            out.button(CtlMsg.LEFT, true);
            out.tick();
        }
        tapAt = Long.MIN_VALUE / 2;
    }

    /** A finger came or went, others stay. x and y are the middle of those now down. */
    void fingers(long t, int count, float x, float y) {
        if (!touching) return;
        if (count >= 2 && fingers < 2) {
            // a second finger ends a drag that only just began
            if (pressed && !moved) release();
            if (!pressed) two = true;
        }
        if (count > 2) ignore = true;
        fingers = count;
        startX += x - lastX;   // the middle jumped: that is not travel
        startY += y - lastY;
        lastX = x;
        lastY = y;
        lastAt = t;
    }

    void motion(long t, float x, float y) {
        if (!touching || ignore) return;
        float dx = x - lastX, dy = y - lastY;
        if (!moved) {
            if (Math.hypot(x - startX, y - startY) <= SLOP) return;   // lastX stays, so nothing is lost
            moved = true;
        }
        long dt = Math.max(1, t - lastAt);
        lastX = x;
        lastY = y;
        lastAt = t;
        if (two) {
            if (fingers == 2) out.scroll(dx, dy);
        } else {
            out.move(dx, dy, dt);
        }
    }

    /** The last finger left. */
    void up(long t) {
        if (!touching) return;
        touching = false;
        boolean quick = !moved && !ignore && t - downAt <= (two ? TAP_MS + 50 : TAP_MS);
        if (pressed) {
            release();   // a quick second tap ends as a double click
        } else if (quick) {
            int b = two ? CtlMsg.RIGHT : CtlMsg.LEFT;
            out.button(b, true);
            out.button(b, false);
            out.tick();
            if (!two) {
                tapAt = t;
                tapX = startX;
                tapY = startY;
            }
        }
    }

    /** The system took the touch away: nothing is clicked, and a held button is let go. */
    void cancel() {
        touching = false;
        tapAt = Long.MIN_VALUE / 2;
        if (pressed) release();
    }

    private void release() {
        pressed = false;
        out.button(CtlMsg.LEFT, false);
    }
}
