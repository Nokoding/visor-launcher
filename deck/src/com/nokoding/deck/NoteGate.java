package com.nokoding.deck;

/**
 * 2.23: which keys a notification card takes. Pure Java. Key codes are android.view.KeyEvent values. Since 2.40 the FLYOUT
 * is the only action style (CLASSIC and its key tables are gone), for the remote and the gamepad alike.
 *
 * A collapsed toast takes ONLY the expand key (default OK) on a remote. On a gamepad it takes the PS button, and on Deck
 * home, the screensaver and the NOTE SCENE (takes = true) also A. Both open the flyout (FLY_OPEN).
 * While the flyout is open it takes the four D-pad keys, OK and Back. On a gamepad: D-pad, A (FLY_A: confirms the previewed
 * direction, else opens the app), B (cancel), L1 and R1 (the other notes). Holding Up or Down also moves between notes.
 * The expanded card is only the APP MENU now: Up and Down move, OK chooses, Back or Left closes.
 * Every other remote key (volume, mute, home, menu, media) still reaches the app. Back never gets trapped, and only in the
 * NOTE SCENE does a collapsed toast take Back (or B): it leaves the scene, which covers the whole screen.
 */
final class NoteGate {
    static final int PASS = 0, SWALLOW = 1, EXPAND = 2, COLLAPSE = 3, OPEN = 4, DISMISS = 5, DELETE = 6, MUTE = 7,
            PREV = 8, NEXT = 9, DND = 10, CLEAR = 11, MENU = 12, LIST = 13, LEAVE = 14,
            FLY_OPEN = 15, FLY_UP = 16, FLY_DOWN = 17, FLY_LEFT = 18, FLY_RIGHT = 19, FLY_CANCEL = 20, HOLD_TAKE = 21, FLY_A = 22;
    static final String[] NAMES = {"PASS", "SWALLOW", "EXPAND", "COLLAPSE", "OPEN", "DISMISS", "DELETE", "MUTE",
            "PREV", "NEXT", "DND", "CLEAR", "MENU", "LIST", "LEAVE",
            "FLY_OPEN", "FLY_UP", "FLY_DOWN", "FLY_LEFT", "FLY_RIGHT", "FLY_CANCEL", "HOLD_TAKE", "FLY_A"};

    static final int BACK = 4, UP = 19, DOWN = 20, LEFT = 21, RIGHT = 22, CENTER = 23, ENTER = 66, ESCAPE = 111, NUMPAD_ENTER = 160,
            A = 96, B = 97, X = 99, Y = 100, L1 = 102, R1 = 103, L2 = 104, R2 = 105, START = 108, SELECT = 109, MODE = 110;
    static final int DEFAULT_EXPAND_KEY = CENTER;

    /** The APP MENU card, for a remote and a gamepad: {key, action}. */
    static final int[][] APP_MENU = {
            {CENTER, OPEN}, {ENTER, OPEN}, {NUMPAD_ENTER, OPEN}, {A, OPEN},
            {UP, PREV}, {DOWN, NEXT}, {LEFT, COLLAPSE},
            {BACK, COLLAPSE}, {ESCAPE, COLLAPSE}, {B, COLLAPSE},
    };

    private static int look(int[][] table, int code) {
        for (int[] r : table) if (r[0] == code) return r[1];
        return PASS;
    }

    static boolean isExpandAlias(int code, int expandKey) {
        if (code == expandKey) return true;
        return expandKey == CENTER && (code == ENTER || code == NUMPAD_ENTER);
    }

    /** True for a key code that is a gamepad button (BUTTON_A to BUTTON_MODE, BUTTON_1 to 16). */
    static boolean padButton(int code) { return InputMode.isGamepadButton(code); }

    /**
     * The decision for one first key down.
     * @param showing   a toast or card is on screen
     * @param expanded  the APP MENU card is open
     * @param pad       this event came from a gamepad
     * @param takes     Deck home, the screensaver or the NOTE SCENE is in front: a collapsed toast takes A at once
     * @param psOk      the PS button may open the flyout (the app in front does not keep the PS button)
     */
    static int decide(int code, boolean pad, boolean showing, boolean expanded, boolean takes, boolean psOk, int expandKey) {
        return decide(code, pad, showing, expanded, takes, psOk, expandKey, false, false);
    }

    /**
     * @param scene     the NOTE SCENE is up (a wake scene): a collapsed toast takes Back, Escape and B and leaves the scene
     * @param flyActive the flyout is open
     */
    static int decide(int code, boolean pad, boolean showing, boolean expanded, boolean takes, boolean psOk, int expandKey, boolean scene,
                      boolean flyActive) {
        if (!showing) return PASS;
        if (pad && code == MODE && (expanded || flyActive)) return PASS;   // the second PS press goes to the control center
        boolean padKey = pad && (padButton(code) || (code >= UP && code <= CENTER));
        if (expanded) {
            int a = look(APP_MENU, code);
            if (a == PASS && !pad && isExpandAlias(code, expandKey)) a = OPEN;
            return a != PASS ? a : (padKey ? SWALLOW : PASS);
        }
        if (flyActive) {
            if (code == BACK || code == ESCAPE || (pad && code == B)) return FLY_CANCEL;
            if (pad && code == A) return FLY_A;
            if (code == UP) return FLY_UP;
            if (code == DOWN) return FLY_DOWN;
            if (code == LEFT) return FLY_LEFT;
            if (code == RIGHT) return FLY_RIGHT;
            if (pad && code == L1) return PREV;
            if (pad && code == R1) return NEXT;
            if (code == CENTER || code == ENTER || code == NUMPAD_ENTER || isExpandAlias(code, expandKey)) return pad ? FLY_A : OPEN;
            return padKey ? SWALLOW : PASS;
        }
        if (scene && (code == BACK || code == ESCAPE || (pad && code == B))) return LEAVE;
        if (pad) {
            if (code == MODE) return psOk ? FLY_OPEN : PASS;
            return takes && code == A ? FLY_OPEN : PASS;
        }
        return isExpandAlias(code, expandKey) ? FLY_OPEN : PASS;
    }

    // ------------------------------------------------------------------ pairs

    private static final int MAX_CODE = 512;
    private final boolean[] eaten = new boolean[MAX_CODE];
    int expandKey = DEFAULT_EXPAND_KEY;
    /** The NOTE SCENE is up. The hub sets it before each key. */
    boolean scene;
    /** The flyout is open. The hub sets it before each key. */
    boolean flyActive;
    /**
     * 2.28: a remote key that opens the control center when held (the PS menu key). While a collapsed toast shows its first
     * press is taken (HOLD_TAKE) and the hub decides on the release: short expands, long opens the control center. -1 for none.
     */
    int holdKey = -1;

    /** One key event. Down repeats and the up of a taken press are taken with it. */
    int onKey(int code, boolean down, int repeat, boolean pad, boolean showing, boolean expanded, boolean takes, boolean psOk) {
        boolean known = code >= 0 && code < MAX_CODE;
        if (!down) {
            if (known && eaten[code]) { eaten[code] = false; return SWALLOW; }
            return PASS;
        }
        if (repeat != 0) return known && eaten[code] ? SWALLOW : PASS;
        int a = !pad && holdKey == code && code > 0 && showing && !expanded && !flyActive
                ? HOLD_TAKE : decide(code, pad, showing, expanded, takes, psOk, expandKey, scene, flyActive);
        if (a != PASS && known) eaten[code] = true;
        return a;
    }

    boolean eaten(int code) { return code >= 0 && code < MAX_CODE && eaten[code]; }

    void reset() { java.util.Arrays.fill(eaten, false); }

    /** A key a user may choose as the expand key: not Back, Home, power, volume, or a gamepad button. */
    static boolean validExpandKey(int code) {
        if (code <= 0 || code > 1000) return false;
        if (code == BACK || code == 3 || code == 26 || code == 24 || code == 25 || code == 164 || code == ESCAPE) return false;
        return !padButton(code);
    }
}
