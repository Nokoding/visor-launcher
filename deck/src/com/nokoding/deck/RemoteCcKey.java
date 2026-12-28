package com.nokoding.deck;

/**
 * 2.24 remote mode: the remote key that opens the control center. A remote has no PS button, so one
 * key is chosen in Setup (REMOTE MENU KEY) and holding it for HOLD_MS opens the control center, in
 * Deck's own window and over other apps (the overlay service). Pure Java: the caller gives plain
 * numbers and runs its own timer, because the key filter of the overlay service does not get the
 * auto repeat of a held key. A short press of the key is not touched, so Menu still opens Setup.
 * Any other remote button can also be given the action OPEN DECK PS MENU in the REMAP tab.
 */
final class RemoteCcKey {
    static final int OFF = 0, MENU = 1, ASSIST = 2, SETTINGS = 3, INFO = 4, LEARNED = 5, COUNT = 6;
    static final int DEFAULT = MENU;
    static final long HOLD_MS = 700;
    static final String[] NAMES = {"OFF", "HOLD MENU", "HOLD ASSISTANT", "HOLD SETTINGS KEY", "HOLD INFO KEY", "PRESS A KEY"};
    /** What the hint bar shows as the key cap. */
    private static final String[] CAP = {"", "HOLD MENU", "HOLD ASSIST", "HOLD SETTINGS", "HOLD INFO", "HOLD KEY"};

    // android.view.KeyEvent key codes
    static final int KEY_MENU = 82, KEY_ASSIST = 219, KEY_VOICE_ASSIST = 231, KEY_SETTINGS = 176, KEY_INFO = 165;

    static final int NONE = 0, ARM = 1, DISARM = 2;

    private long heldCode = -1;
    private boolean fired, upFired;
    private long downAt;

    static int clamp(int choice) { return choice < 0 || choice >= COUNT ? DEFAULT : choice; }

    static boolean matches(int choice, int code) {
        switch (clamp(choice)) {
            case MENU: return code == KEY_MENU;
            case ASSIST: return code == KEY_ASSIST || code == KEY_VOICE_ASSIST;
            case SETTINGS: return code == KEY_SETTINGS;
            case INFO: return code == KEY_INFO;
            default: return false;
        }
    }

    /** The main key code of a choice, 0 for OFF. */
    static int primaryCode(int choice) {
        switch (clamp(choice)) {
            case MENU: return KEY_MENU;
            case ASSIST: return KEY_ASSIST;
            case SETTINGS: return KEY_SETTINGS;
            case INFO: return KEY_INFO;
            default: return 0;
        }
    }

    static String name(int choice) { return NAMES[clamp(choice)]; }

    /** The key cap text for the hint bar, or "" when the key is off. */
    static String cap(int choice) { return CAP[clamp(choice)]; }

    /**
     * One key event.
     * @param first  a first down (not an auto repeat)
     * @param remote the last input device is a remote (RemoteUi.live)
     * @return ARM when the caller should start its timer for HOLD_MS, DISARM when it should cancel it
     */
    int onKey(int choice, int code, boolean down, boolean first, boolean remote, long now) {
        return onKeyEv(choice, 0L, RemapKey.pack(code, 0, 0, 0), down, first, remote, now);
    }

    /**
     * 2.28: the same with the key as a REMAP style key id (RemapKey.pack: a key code, or a scan code with the device ids when the
     * key has no code) and the learned key of the PRESS A KEY choice.
     */
    int onKeyEv(int choice, long learned, long evKey, boolean down, boolean first, boolean remote, long now) {
        if (!down) {
            if (evKey != heldCode) return NONE;
            upFired = fired;
            heldCode = -1;
            fired = false;
            return DISARM;
        }
        if (!first || !remote || !matchesKey(choice, learned, evKey)) return NONE;
        heldCode = evKey;
        downAt = now;
        fired = false;
        upFired = false;
        return ARM;
    }

    /** True when the key is the one the choice names. LEARNED compares the whole key id, the others the key code. */
    static boolean matchesKey(int choice, long learned, long evKey) {
        if (!RemapKey.valid(evKey)) return false;
        if (clamp(choice) == LEARNED) return RemapKey.valid(learned) && evKey == learned;
        return matches(choice, RemapKey.code(evKey));
    }

    /** The REMAP rule that also takes the key of REMOTE MENU KEY, or null. Checks every key code of the choice. */
    static RemapTable.Rule conflict(int choice, long learned, RemapTable t) {
        if (t == null || clamp(choice) == OFF) return null;
        long[] keys = keysOf(choice, learned);
        for (long k : keys) {
            RemapTable.Rule r = t.get(k);
            if (r != null && r.active() && !yields(r)) return r;
        }
        return null;
    }

    /** The key ids a choice stands for. */
    static long[] keysOf(int choice, long learned) {
        switch (clamp(choice)) {
            case MENU: return new long[]{RemapKey.pack(KEY_MENU, 0, 0, 0)};
            case ASSIST: return new long[]{RemapKey.pack(KEY_ASSIST, 0, 0, 0), RemapKey.pack(KEY_VOICE_ASSIST, 0, 0, 0)};
            case SETTINGS: return new long[]{RemapKey.pack(KEY_SETTINGS, 0, 0, 0)};
            case INFO: return new long[]{RemapKey.pack(KEY_INFO, 0, 0, 0)};
            case LEARNED: return RemapKey.valid(learned) ? new long[]{learned} : new long[0];
            default: return new long[0];
        }
    }

    /**
     * 2.28: a REMAP rule that only opens the PS menu on a short press (nothing on the long press) gives way to REMOTE MENU KEY
     * on the same key, so a short press still opens Setup and a hold opens the control center. Any other rule wins, and Setup
     * and INPUT LAB LOG say so.
     */
    static boolean yields(RemapTable.Rule r) {
        return r != null && r.shortA == RemapAction.DECK_PS && r.longA == RemapAction.DEFAULT;
    }

    /** True when REMOTE MENU KEY owns this key and the rule on it must not take it. */
    static boolean ruleYields(int choice, long learned, long evKey, RemapTable.Rule r) {
        return yields(r) && matchesKey(choice, learned, evKey);
    }

    /** The words for Setup and the log: what the REMAP rule on the key does. */
    static String conflictText(RemapTable.Rule r) {
        return r == null ? "" : "A REMAP RULE TAKES THIS KEY (" + r.summary() + ")";
    }

    /** The REMOTE MENU KEY line of INPUT LAB: which key is in use and whether a REMAP rule also takes it. */
    static String check(int choice, long learned, RemapTable t) {
        int c = clamp(choice);
        if (c == OFF) return "REMOTE MENU KEY IS OFF";
        if (c == LEARNED && !RemapKey.valid(learned)) return "NO KEY LEARNED YET, PICK PRESS A KEY AGAIN";
        RemapTable.Rule r = conflict(c, learned, t);
        String key = c == LEARNED ? RemapKey.name(learned) : name(c).substring(5);
        if (r != null) return key + ": " + conflictText(r);
        return key + ": NO REMAP RULE TAKES IT";
    }

    /** The caller's timer ran. True once per press, when the key is still held long enough. */
    boolean due(long now) {
        if (heldCode < 0 || fired || now - downAt < HOLD_MS - 5) return false;
        fired = true;
        return true;
    }

    /** True once after a release that followed an opening hold, so the short press action (Setup) is skipped. */
    boolean takeUpFired() {
        boolean r = upFired;
        upFired = false;
        return r;
    }

    boolean holding() { return heldCode >= 0; }

    void reset() { heldCode = -1; fired = false; upFired = false; }
}
