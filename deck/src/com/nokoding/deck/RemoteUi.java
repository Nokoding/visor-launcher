package com.nokoding.deck;

/**
 * 2.24 remote mode UI pass: the decisions, as pure Java. When the last input device is a remote (InputTrack,
 * which every surface already writes), the screens adapt to a D-pad remote: a key cap hint bar, a stronger
 * focus, Channel and Page keys that switch sections, rows and tiles that need a gamepad greyed with a
 * GAMEPAD ONLY tag, and a remote key that opens the control center. The gamepad screens are not changed:
 * every branch is behind live().
 *
 * The mode is live. Nothing here caches the verdict, each draw and each key asks again, so a pad press
 * switches the screens back and the next remote press switches them forward again.
 */
final class RemoteUi {
    private RemoteUi() {}

    /** Setup, REMOTE MODE UI: AUTO (true) or OFF. Written by RemoteBar.load from the saved setting. */
    static volatile boolean enabled = true;
    /** Setup, REMOTE MENU KEY: a RemoteCcKey choice. */
    static volatile int menuKey = RemoteCcKey.DEFAULT;
    /** 2.28: the key learned with REMOTE MENU KEY, PRESS A KEY (a RemapKey id), or 0. */
    static volatile long learned;

    /** The remote UI is on: the setting allows it and the last input was a remote. */
    static boolean live() { return enabled && InputTrack.mode() == InputMode.REMOTE; }

    // android.view.KeyEvent key codes of the keys that step through sections
    static final int PAGE_UP = 92, PAGE_DOWN = 93, CHANNEL_UP = 166, CHANNEL_DOWN = 167;

    /**
     * -1 previous section, 1 next section, 0 not a section key. Channel and Page keys are free inside Deck, so in
     * remote mode they switch tabs in Setup and the control center and jump a few apps on the home screen. Rewind and
     * fast forward are left alone on purpose: they are media keys and Deck must not take them from a player.
     */
    static int tabStep(int keyCode) {
        switch (keyCode) {
            case CHANNEL_UP: case PAGE_UP: return -1;
            case CHANNEL_DOWN: case PAGE_DOWN: return 1;
            default: return 0;
        }
    }

    // ---------------------------------------------------------------- gamepad only rows

    /** The tag shown in place of the value. */
    static final String TAG = "GAMEPAD ONLY";

    /** The Setup rows only a gamepad can use: haptics, light bar, player lights, gyro, sticks, touchpad, the PS button and the pad tests. */
    private static final String[] PAD_ROWS = {"WHEEL STICK", "WHEEL STICK SPEED", "GYRO SWAY", "GYRO SENSOR", "GYRO DIRECTION", "GYRO STRENGTH",
            "TOUCHPAD VOLUME", "TOUCHPAD DIRECTION", "TOUCHPAD SENSITIVITY", "TOUCHPAD INVERT", "TOUCHPAD SEEN", "STICK VOLUME", "STICK VOLUME SPEED",
            "STICK VOLUME INVERT", "HAPTICS", "RUMBLE STRENGTH", "RUMBLE ON NEW NOTE", "FEEL", "WHEEL HUM", "RUMBLE STATUS", "LOW BATTERY NOTE",
            "TEST HAPTICS", "LIGHT BAR", "LIGHT COLOR", "LIGHT BRIGHTNESS", "PULSE ON LOCK-ON", "LIGHT STATUS", "PLAYER LEDS", "PLAYER LEDS STATUS",
            "GAMEPAD TEST", "GYRO TEST", "3D MODEL DETAIL", "GYRO CALIBRATION", "CALIBRATION", "RESET CALIBRATION", "CONTROLLER REPORT",
            "PS BUTTON STATUS", "OPENING APPS FROM THE OVERLAY", "SHOW ENABLE COMMANDS", "TEST PS OVERLAY", "OVERLAY CAPTURE",
            "GAMES KEEP THE PS BUTTON", "PS BUTTON APPS"};
    /** The Setup panel kinds those rows can sit in. */
    private static final String[] PAD_KINDS = {"settings", "ctladv", "appsadv", "soundfeel", "soundadv", "testmenu"};
    /** 2.35: the gamepad only tiles left with the CONTROLLER section. */
    private static final String[] CC_PAD = {};

    /**
     * True for a Setup row that only a gamepad can use (PAD_ROWS, in the Setup screens). Everything else works with a
     * remote and is never greyed. 2.36: the rows moved, so this goes by the row, not by the tab.
     */
    static boolean padOnlyRow(String kind, String tab, String label) {
        if (kind == null || label == null) return false;
        for (String k : PAD_KINDS) {
            if (!k.equals(kind)) continue;
            for (String s : PAD_ROWS) if (s.equals(label)) return true;
        }
        return false;
    }

    /** True for a control center tile that only a gamepad can use. */
    static boolean padOnlyTile(String id) {
        if (id == null) return false;
        for (String s : CC_PAD) if (s.equals(id)) return true;
        return false;
    }

    // ---------------------------------------------------------------- hint bar

    static final int C_HOME = 0, C_TOP = 1, C_DOCK = 2, C_TABS = 3, C_VALUE = 4, C_ACTION = 5, C_LIST = 6, C_LOCKED = 7, C_CC = 8;
    static final int MAX_HINTS = 5;

    /**
     * The hint bar for a screen: key cap, word, key cap, word... Never more than MAX_HINTS pairs and never a gamepad
     * glyph. The control center key is added to the home hints and to the control center's own list when it is on.
     *
     * @param tabs  the screen has sections (Setup, the control center)
     * @param menuKey a RemoteCcKey choice
     */
    static String[] hints(int ctx, boolean tabs, int menuKey) {
        String cc = RemoteCcKey.cap(menuKey);
        boolean hasCc = !cc.isEmpty();
        java.util.ArrayList<String> o = new java.util.ArrayList<>();
        switch (ctx) {
            case C_TOP:
                add(o, "OK", "OPEN"); add(o, "< >", "SWITCH"); add(o, "DOWN", "APPS"); add(o, "MENU", "SETUP");
                if (hasCc) add(o, cc, "CONTROL CENTER");
                break;
            case C_DOCK:
                add(o, "OK", "OPEN"); add(o, "HOLD OK", "OPTIONS"); add(o, "< >", "BROWSE"); add(o, "UP", "APPS");
                if (hasCc) add(o, cc, "CONTROL CENTER");
                break;
            case C_TABS:
                add(o, "< >", "SECTIONS"); add(o, "DOWN", "ROWS"); add(o, "BACK", "CLOSE");
                break;
            case C_VALUE:
                add(o, "< >", "CHANGE"); add(o, "UP DOWN", "MOVE");
                if (tabs) add(o, "CH UP DOWN", "SECTIONS");
                add(o, "BACK", "CLOSE");
                break;
            case C_ACTION:
                add(o, "OK", "SELECT"); add(o, "UP DOWN", "MOVE");
                if (tabs) add(o, "CH UP DOWN", "SECTIONS");
                add(o, "BACK", "CLOSE");
                break;
            case C_LIST:
                add(o, "OK", "SELECT"); add(o, "UP DOWN", "MOVE"); add(o, "BACK", "CLOSE");
                break;
            case C_LOCKED:
                add(o, "UP DOWN", "MOVE");
                if (tabs) add(o, "CH UP DOWN", "SECTIONS");
                add(o, "BACK", "CLOSE");
                break;
            case C_CC:
                add(o, "OK", "SELECT"); add(o, "< >", "SECTIONS OR VOLUME"); add(o, "CH UP DOWN", "SECTIONS"); add(o, "MENU", "SETUP"); add(o, "BACK", "CLOSE");
                break;
            default:
                add(o, "OK", "OPEN"); add(o, "HOLD OK", "OPTIONS"); add(o, "< >", "BROWSE"); add(o, "MENU", "SETUP");
                if (hasCc) add(o, cc, "CONTROL CENTER");
                break;
        }
        while (o.size() > MAX_HINTS * 2) { o.remove(o.size() - 1); o.remove(o.size() - 1); }
        return o.toArray(new String[0]);
    }

    private static void add(java.util.ArrayList<String> o, String key, String word) { o.add(key); o.add(word); }

    /** One line of the hint bar, for the tests and the docs: "OK OPEN   HOLD OK OPTIONS". */
    static String line(String[] h) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i + 1 < h.length; i += 2) {
            if (b.length() > 0) b.append("   ");
            b.append(h[i]).append(' ').append(h[i + 1]);
        }
        return b.toString();
    }

    /**
     * Which hint set a Setup style panel needs for its focus.
     * @param onTabs   the focus is on the section strip
     * @param locked   the focused row is greyed as GAMEPAD ONLY
     * @param value    the focused row changes with left and right (value row or slider)
     * @param action   the focused row does something on OK
     */
    static int panelCtx(boolean tabs, boolean onTabs, boolean locked, boolean value, boolean action) {
        if (tabs && onTabs) return C_TABS;
        if (locked) return C_LOCKED;
        if (value) return C_VALUE;
        if (action) return C_ACTION;
        return tabs ? C_ACTION : C_LIST;
    }

    // ---------------------------------------------------------------- focus

    /** Stroke and glow scale of the focus frame in remote mode. */
    static final float FOCUS_SCALE = 1.8f;
    /** Alpha of the fill behind the focused Setup row in remote mode. */
    static final float ROW_FILL = 0.20f;

    /** The Setup row labels that need a gamepad (the tests check each one still exists in Setup). */
    static String[] padRowLabels() { return PAD_ROWS.clone(); }

    /** The control center tile ids that need a gamepad (the tests check each one still exists in the tile list). */
    static String[] padTileIds() { return CC_PAD.clone(); }
}
