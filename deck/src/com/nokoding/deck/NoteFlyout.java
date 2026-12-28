package com.nokoding.deck;

/**
 * 2.23.1: the notification FLYOUT, since 2.40 the only action style. Pure Java: the state machine and the geometry, no Android types.
 *
 * Press the key shown on the toast's glyph. The remote now belongs to the note. Four hints (Up OPEN APP, Down DISMISS,
 * Left MUTE 1 H, Right APP MENU) slide in around the glyph. A direction first previews: the glyph tilts toward that
 * side and the action name shows. The same direction again confirms. A different direction moves the preview. Back
 * cancels. OK opens the app. Nothing else is taken (NoteGate). Reduce effects: no slide and no tilt, only the
 * highlight and the confirm.
 *
 * Stacked notes: the flyout always works on the note the hub has selected, which is the newest one. Dismiss it or open
 * it and the next one is the focus. Back cancels the flyout and the control center list reaches any older note.
 */
final class NoteFlyout {
    static final int NONE = 0, UP = 1, DOWN = 2, LEFT = 3, RIGHT = 4;
    static final String[] DIR_NAMES = {"", "UP", "DOWN", "LEFT", "RIGHT"};
    /** What a direction does. Same four actions as the PS style card map, only the way to trigger them changes. */
    static final String[] ACTION_NAMES = {"", "OPEN APP", "DISMISS", "MUTE 1 H", "APP MENU"};
    static final int[] ACTIONS = {NoteGate.PASS, NoteGate.OPEN, NoteGate.DISMISS, NoteGate.MUTE, NoteGate.MENU};

    /** What one key press did. */
    static final int R_IGNORED = 0, R_OPENED = 1, R_PREVIEW = 2, R_CONFIRM = 3, R_CANCEL = 4;

    /** 2.37: what each direction does (FlyoutMap choices, by direction). The hub sets it before the flyout opens. */
    final int[] choice = {FlyoutMap.NOTHING, FlyoutMap.OPEN, FlyoutMap.DISMISS, FlyoutMap.MUTE, FlyoutMap.MENU};
    /** The flyout is open. */
    boolean active;
    /** The direction that is previewed (the glyph is tilted toward it), or NONE. */
    int armed = NONE;
    /** The direction that was just confirmed (valid after R_CONFIRM). */
    int confirmed = NONE;
    /** Uptime ms of the last key (idle timeout), of the opening (slide in) and of the closing (the short spring back). */
    long lastKeyAt, openedAt, closedAt;
    /** What was previewed when it closed, for the closing frames. */
    int closedArmed = NONE;

    /** 2.40: how long Up or Down is held before the flyout moves to another note. */
    static final long HOLD_NEXT_MS = 450;

    private int stickDir = NONE;

    /** 2.40: a stick position. Returns a direction once for each push past 0.6, and arms again after it falls under 0.4. */
    int stick(float x, float y) {
        float m = Math.max(Math.abs(x), Math.abs(y));
        if (m < 0.4f) { stickDir = NONE; return NONE; }
        if (m < 0.6f || stickDir != NONE) return NONE;
        stickDir = Math.abs(x) > Math.abs(y) ? (x > 0 ? RIGHT : LEFT) : (y > 0 ? DOWN : UP);
        return stickDir;
    }

    /** Closes it at once (Back, the card went away, the PS menu opened). */
    void reset(long now) {
        if (active) { closedAt = now; closedArmed = armed; }
        active = false;
        armed = NONE;
    }

    /** True for the short time after it closed, while the glyph springs back and the panel fades. */
    boolean closing(long now) { return !active && closedAt > 0 && now - closedAt < CLOSE_MS; }

    /** 0 to 1 over the closing time. */
    float closeProgress(long now) { return Math.max(0f, Math.min(1f, (now - closedAt) / (float) CLOSE_MS)); }

    /** The expand key was pressed on a collapsed toast. */
    int begin(long now) {
        active = true;
        armed = NONE;
        confirmed = NONE;
        closedAt = 0;
        openedAt = now;
        lastKeyAt = now;
        return R_OPENED;
    }

    /** 2.43.2: brings the flyout back after a confirm or OK, without sliding in again. */
    void resume(long now) {
        if (openedAt == 0) { begin(now); return; }
        active = true;
        armed = NONE;
        closedAt = 0;
        lastKeyAt = now;
    }

    /** A direction key. First press previews, the same direction again confirms, another direction moves the preview. */
    int press(int dir, long now) {
        if (!active || dir < UP || dir > RIGHT) return R_IGNORED;
        lastKeyAt = now;
        if (choice[dir] == FlyoutMap.NOTHING) return R_IGNORED;
        if (armed == dir) {
            confirmed = dir;
            closedArmed = armed;
            closedAt = now;
            active = false;
            armed = NONE;
            return R_CONFIRM;
        }
        armed = dir;
        return R_PREVIEW;
    }

    /** The NoteGate action the current choices give a direction. */
    int actionFor(int dir) { return dir >= UP && dir <= RIGHT ? FlyoutMap.action(choice[dir]) : NoteGate.PASS; }

    /** The name of what a direction does. */
    String nameOf(int dir) { return dir >= UP && dir <= RIGHT ? FlyoutMap.name(choice[dir]) : ""; }

    /** 2.37: the one line in the middle of the card. */
    String centerText(int armedDir) {
        if (armedDir >= UP && armedDir <= RIGHT) return nameOf(armedDir);
        for (int d = UP; d <= RIGHT; d++) if (choice[d] != FlyoutMap.NOTHING) return "PICK A DIRECTION";
        return "OK OPENS";
    }

    /** Back. */
    int cancel(long now) {
        if (!active) return R_IGNORED;
        reset(now);
        return R_CANCEL;
    }

    /** True when nothing was pressed for idleMs (the hub then closes it, like an expanded card). */
    boolean idle(long now, long idleMs) { return active && now - lastKeyAt >= idleMs; }

    /** The NoteGate action for a direction (OPEN, DISMISS, MUTE or MENU). */
    static int actionOf(int dir) { return dir >= UP && dir <= RIGHT ? ACTIONS[dir] : NoteGate.PASS; }

    static int dirOfKey(int code) {
        switch (code) {
            case NoteGate.UP: return UP;
            case NoteGate.DOWN: return DOWN;
            case NoteGate.LEFT: return LEFT;
            case NoteGate.RIGHT: return RIGHT;
            default: return NONE;
        }
    }

    /** The text under the glyph. */
    static String status(int armed) {
        if (armed == NONE) return "PRESS A DIRECTION  //  OK OPENS  //  BACK CANCELS";
        return DIR_NAMES[armed] + " AGAIN: " + ACTION_NAMES[armed] + "  //  ANOTHER DIRECTION CHANGES IT";
    }

    // ------------------------------------------------------------------ geometry and motion

    static final long SLIDE_MS = 190, STAGGER_MS = 40, CLOSE_MS = 160;

    /**
     * How far a hint has come in, 0 (outside, invisible) to 1 (in place). Hints come in one after another in the order
     * Up, Right, Down, Left. With reduce effects they are there at once.
     */
    static float slide(int dir, long now, long openedAt, boolean reduce) {
        if (reduce) return 1f;
        int order = dir == UP ? 0 : (dir == RIGHT ? 1 : (dir == DOWN ? 2 : 3));
        float t = (now - openedAt - order * STAGGER_MS) / (float) SLIDE_MS;
        if (t <= 0f) return 0f;
        if (t >= 1f) return 1f;
        float u = 1f - t;
        return 1f - u * u * u;   // ease out
    }

    /** The side a hint comes from: out = {dx, dy} unit vector from the glyph to the hint. */
    static void side(int dir, float[] out) {
        out[0] = dir == LEFT ? -1 : (dir == RIGHT ? 1 : 0);
        out[1] = dir == UP ? -1 : (dir == DOWN ? 1 : 0);
    }

    /** True when the finished slide has run its course and nothing moves any more. */
    static boolean slideDone(long now, long openedAt, boolean reduce) {
        return reduce || now - openedAt >= SLIDE_MS + 3 * STAGGER_MS;
    }

    /** The tilt target for a previewed direction: out = {tx, ty}, each -1 to 1. Up gives ty = 1 and Down ty = -1 (2.43.1 flipped these after a TV test). */
    static void tiltTarget(int armed, boolean reduce, float[] out) {
        out[0] = out[1] = 0f;
        if (reduce) return;
        if (armed == LEFT) out[0] = -1f; else if (armed == RIGHT) out[0] = 1f;
        else if (armed == UP) out[1] = 1f; else if (armed == DOWN) out[1] = -1f;
    }

    /**
     * 2.28: the flyout lives INSIDE the card, not beside it. Lays out the glyph and the four hints in a card.
     * Sizes follow the card's height (a toast is 150 design px high), so any card size works.
     * out (10 numbers): [0] glyph centre x, [1] glyph centre y, [2] glyph width, [3] glyph height, [4] hint height,
     * [5] centre y of the UP hint, [6] centre y of the DOWN hint, [7] left x of the LEFT hint, [8] right x of the RIGHT hint,
     * [9] the scale used (card height over 150). UP and DOWN hints are centred on the card, LEFT and RIGHT hints sit at the
     * middle height, each next to its own edge. The glyph is in the middle.
     */
    static void layout(float x, float y, float w, float h, float[] out) {
        float s = h / 150f;
        out[0] = x + w / 2f;
        out[1] = y + h / 2f;
        out[2] = 88f * s;
        out[3] = 56f * s;
        out[4] = 32f * s;
        out[5] = y + 8f * s + out[4] / 2f;
        out[6] = y + h - 8f * s - out[4] / 2f;
        out[7] = x + 14f * s;
        out[8] = x + w - 14f * s;
        out[9] = s;
    }

    /** The left x of a hint of the given width in its final place. */
    static float hintLeft(int dir, float hintW, float[] lay) {
        if (dir == LEFT) return lay[7];
        if (dir == RIGHT) return lay[8] - hintW;
        return lay[0] - hintW / 2f;
    }

    /** The top y of a hint in its final place. */
    static float hintTop(int dir, float[] lay) {
        if (dir == UP) return lay[5] - lay[4] / 2f;
        if (dir == DOWN) return lay[6] - lay[4] / 2f;
        return lay[1] - lay[4] / 2f;
    }

    /**
     * How far a hint travels from outside its own card edge to its place, in px along the direction away from the glyph.
     * A hint slides in from the edge it belongs to (UP from the top edge, LEFT from the left edge) and is clipped to the card.
     */
    static float travel(int dir, float hintW, float[] lay, float cardX, float cardY, float cardW, float cardH) {
        switch (dir) {
            case UP: return hintTop(UP, lay) + lay[4] - cardY;
            case DOWN: return cardY + cardH - hintTop(DOWN, lay);
            case LEFT: return hintLeft(LEFT, hintW, lay) + hintW - cardX;
            case RIGHT: return cardX + cardW - hintLeft(RIGHT, hintW, lay);
            default: return 0f;
        }
    }

    /** The short line inside the card: what the next press does. */
    String shortStatus(int armedDir) {
        return armedDir == NONE ? "OK OPENS" : "AGAIN: " + nameOf(armedDir);
    }

    static final String BACK_HINT = "BACK CANCELS";
}
