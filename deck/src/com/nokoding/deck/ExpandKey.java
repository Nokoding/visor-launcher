package com.nokoding.deck;

/**
 * 2.28: which remote key expands a collapsed notification toast. Pure Java.
 *
 * The expand key follows the PS menu key. On a gamepad that is the PS button (NoteGate already takes it). On a remote
 * it is the REMOTE MENU KEY (a HOLD key), or a key the REMAP action OPEN DECK PS MENU is bound to. The EXPAND KEY row
 * can still override it with one fixed key (OK, for example). The saved value PS_MENU (0) means "follow the PS menu key".
 *
 * Two kinds of key:
 * - PRESS: the key acts on its first press, like OK did. An override key, or a REMAP key whose short press opens the PS menu.
 * - HOLD: the key opens the control center when held (REMOTE MENU KEY, or a REMAP key whose long press does). While a toast
 *   shows, a short press of it (released before the hold time) expands the toast and a hold still opens the control center.
 */
final class ExpandKey {
    static final int PS_MENU = 0;
    static final int NONE = 0, PRESS = 1, HOLD = 2;
    static final int MAX = 16;

    final int[] press = new int[MAX], hold = new int[MAX];
    int nPress, nHold;

    void clear() { nPress = 0; nHold = 0; }

    /** Collects the plain key codes of the REMAP rules that open the PS menu: short press (PRESS) or long press only (HOLD). */
    void scan(RemapTable t) {
        clear();
        if (t == null) return;
        for (int i = 0; i < t.size(); i++) {
            int code = RemapKey.code(t.keyAt(i));
            if (code <= 0) continue;
            RemapTable.Rule r = t.ruleAt(i);
            if (r.shortA == RemapAction.DECK_PS) { if (nPress < MAX) press[nPress++] = code; }
            else if (r.longA == RemapAction.DECK_PS) { if (nHold < MAX) hold[nHold++] = code; }
        }
    }

    static boolean validPref(int p) { return p == PS_MENU || NoteGate.validExpandKey(p); }

    static int clampPref(int p) { return validPref(p) ? p : PS_MENU; }

    private static boolean has(int[] a, int n, int code) {
        for (int i = 0; i < n; i++) if (a[i] == code) return true;
        return false;
    }

    /** True when something on the remote opens the PS menu, so the PS menu key can expand a toast. */
    boolean hasPsKey(int menuChoice) { return hasPsKey(menuChoice, 0L); }

    boolean hasPsKey(int menuChoice, long learned) {
        boolean learnedOk = RemoteCcKey.clamp(menuChoice) == RemoteCcKey.LEARNED && RemapKey.valid(learned);
        return RemoteCcKey.primaryCode(menuChoice) > 0 || learnedOk || nPress > 0 || nHold > 0;
    }

    /**
     * What a remote key does while a collapsed toast shows.
     * @param pref       the saved EXPAND KEY value (PS_MENU or a key code)
     * @param menuChoice the REMOTE MENU KEY choice
     */
    int kind(int code, int pref, int menuChoice) { return kind(code, RemapKey.pack(code, 0, 0, 0), pref, menuChoice, 0L); }

    /** The same with the key as a REMAP style key id and the learned key of REMOTE MENU KEY, PRESS A KEY. */
    int kind(int code, long evKey, int pref, int menuChoice, long learned) {
        pref = clampPref(pref);
        if (pref > 0) return NoteGate.isExpandAlias(code, pref) ? PRESS : NONE;
        if (RemoteCcKey.matchesKey(menuChoice, learned, evKey)) return HOLD;
        if (has(press, nPress, code)) return PRESS;
        if (has(hold, nHold, code)) return HOLD;
        // nothing on this remote opens the PS menu: OK expands, so a toast never has to be ignored
        if (!hasPsKey(menuChoice, learned) && NoteGate.isExpandAlias(code, NoteGate.CENTER)) return PRESS;
        return NONE;
    }

    /**
     * What the release of a taken HOLD key does. A release before the hold time, with the hold not fired, still showing a
     * collapsed toast, opens the flyout. A hold opened the control center already, so nothing happens.
     * @return NoteGate.FLY_OPEN or NoteGate.PASS (nothing)
     */
    static int releaseAction(boolean holdFired, long heldMs, boolean showing, boolean expanded, boolean flyActive) {
        if (holdFired || heldMs >= RemoteCcKey.HOLD_MS - 5) return NoteGate.PASS;
        if (!showing || expanded || flyActive) return NoteGate.PASS;
        return NoteGate.FLY_OPEN;
    }

    /** The key code the glyph on the toast shows (a remote). */
    int primary(int pref, int menuChoice) {
        pref = clampPref(pref);
        if (pref > 0) return pref;
        int m = RemoteCcKey.primaryCode(menuChoice);
        if (m > 0) return m;
        if (nPress > 0) return press[0];
        if (nHold > 0) return hold[0];
        return NoteGate.CENTER;
    }

    /** The word on the glyph. */
    String label(int pref, int menuChoice) { return label(pref, menuChoice, 0L); }

    String label(int pref, int menuChoice, long learned) {
        if (clampPref(pref) == PS_MENU && RemoteCcKey.clamp(menuChoice) == RemoteCcKey.LEARNED && RemapKey.valid(learned)) {
            String n = RemapKey.name(learned);
            return n.isEmpty() ? "KEY" : n;
        }
        return keyName(primary(pref, menuChoice));
    }

    /** The EXPAND KEY row value. */
    static String prefText(int pref) { return clampPref(pref) == PS_MENU ? "PS MENU KEY" : keyName(pref); }

    static String keyName(int code) {
        switch (code) {
            case 23: case 66: case 160: return "OK";
            case 82: return "MENU";
            case 19: return "UP";
            case 20: return "DOWN";
            case 21: return "LEFT";
            case 22: return "RIGHT";
            default: {
                String n = RemapKey.name(RemapKey.pack(code, 0, 0, 0));
                return n.isEmpty() ? "KEY " + code : n;
            }
        }
    }
}
