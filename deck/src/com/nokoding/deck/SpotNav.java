package com.nokoding.deck;

/**
 * 2.55 SPOTIFY: where the highlight is inside the tile. The tile itself, the two controls under the song, or a row of
 * the device list. Pure Java.
 */
final class SpotNav {
    static final int TILE = 0, PLAY = 1, SWITCH = 2, PREV = 3, NEXT = 4, VOLUME = 5;
    /** 2.56: the controls from left to right. */
    static final int[] ORDER = {PREV, PLAY, NEXT, SWITCH, VOLUME};
    /** move(): the volume is grabbed and the arrow changes it, see turn. */
    static final int TURN = 3;
    static final int ROWS = 4;
    /** move(): used here, nothing to do, or for the menu. */
    static final int MOVED = 1, STAY = 2, LEAVE = 0;
    private static final float VOL_W = 148;

    /** 2.56: a control's sides from TEXT_X, on a text column w wide. SWITCH DEVICE takes what is left. */
    static float left(int at, float w) {
        switch (at) {
            case SpotNav.PREV: return 0;
            case SpotNav.PLAY: return 80;
            case SpotNav.NEXT: return 188;
            case SpotNav.SWITCH: return 272;
            default: return w - VOL_W;
        }
    }

    static float right(int at, float w) {
        switch (at) {
            case SpotNav.PREV: return 68;
            case SpotNav.PLAY: return 176;
            case SpotNav.NEXT: return 256;
            case SpotNav.SWITCH: return w - VOL_W - 16;
            default: return w;
        }
    }

    /** ok() */
    static final int NOTHING = 0, TOGGLE = 1, LIST = 2, PICK = 3, SKIP_PREV = 4, SKIP_NEXT = 5, GRAB = 6, RELEASE = 7;

    int at = TILE;
    boolean list;
    int row, top;
    /** 2.56: the volume takes the arrows, as the control center's boxes do. */
    final KnobMath.Grab grab = new KnobMath.Grab();
    /** After a TURN: +1 louder, -1 quieter. */
    int turn;

    void reset() {
        at = TILE;
        list = false;
        row = 0;
        top = 0;
        grab.reset();
    }

    /** True when arrows belong to the tile. */
    boolean inside() { return list || at != TILE; }

    int move(int dx, int dy, int devices, boolean signedIn) {
        if (list) {
            if (dy != 0) {
                int to = Math.max(0, Math.min(devices - 1, row + dy));
                if (to == row) return STAY;
                select(to);
                return MOVED;
            }
            if (dx < 0) { back(); return MOVED; }
            return STAY;
        }
        if (at == TILE) {
            if (dy > 0 && signedIn) { at = PLAY; return MOVED; }
            return LEAVE;
        }
        if (grab.holding()) {
            if (grab.arrow(KnobMath.BAR, dx, dy, false) != KnobMath.TURN) return STAY;
            turn = KnobMath.delta(dx, dy);
            return TURN;
        }
        if (dy < 0) { at = TILE; return MOVED; }
        int i = 0;
        while (i < ORDER.length - 1 && ORDER[i] != at) i++;
        int to = ORDER[Math.max(0, Math.min(ORDER.length - 1, i + Integer.signum(dx)))];
        if (to == at) return STAY;
        at = to;
        return MOVED;
    }

    void select(int i) {
        row = i;
        if (row < top) top = row;
        if (row >= top + ROWS) top = row - ROWS + 1;
    }

    /** OK. @param devices how many rows the list has @param volume the volume can be changed */
    int ok(int devices, boolean volume) {
        if (list) return row >= 0 && row < devices ? PICK : NOTHING;
        if (at == VOLUME) {
            if (grab.holding()) { grab.reset(); return RELEASE; }
            if (!volume) return NOTHING;
            grab.ok();
            return GRAB;
        }
        if (at == PREV) return SKIP_PREV;
        if (at == NEXT) return SKIP_NEXT;
        if (at == SWITCH) {
            list = true;
            row = 0;
            top = 0;
            return LIST;
        }
        return TOGGLE;
    }

    /** Back lets go of the volume or closes the list first. @return true when it did */
    boolean back() {
        if (grab.release()) return true;
        if (!list) return false;
        list = false;
        at = SWITCH;
        return true;
    }
}
