package com.nokoding.deck;

import java.util.Locale;

/**
 * 2.53: who may answer the card. Pure Java. A press counts only from a real device on Bluetooth or USB. Refused: keys
 * made by software (adb input, device id -1), the virtual devices the Google TV phone app types through (the onn box
 * lists "virtual-remote" and "virtual-search", not external), and anything built into the box such as CEC, because Deck
 * cannot tell what sent it. A press is a down and an up of the same key from the same device, started after the card has
 * been up for a moment.
 */
final class TvAdbKeyRule {
    static final int NONE = 0, ALLOW = 1, REFUSE = 2, UNTRUSTED = 3;
    static final long ARM_MS = 1200;

    static final int BACK = 4, DPAD_CENTER = 23, ENTER = 66, BUTTON_A = 96, BUTTON_B = 97, ESCAPE = 111, NUMPAD_ENTER = 160;

    private final long shownAt;
    private int downKey = -1, downDevice;

    TvAdbKeyRule(long shownAt) { this.shownAt = shownAt; }

    static boolean trusted(boolean hasDevice, int deviceId, boolean virtualDevice, boolean external, String name) {
        return hasDevice && deviceId > 0 && !virtualDevice && external && name != null && !name.toLowerCase(Locale.ROOT).contains("virtual");
    }

    static boolean ok(int key) { return key == DPAD_CENTER || key == ENTER || key == NUMPAD_ENTER || key == BUTTON_A; }

    static boolean back(int key) { return key == BACK || key == BUTTON_B || key == ESCAPE; }

    /** down and first: ACTION_DOWN with repeat 0. up: ACTION_UP that was not canceled. */
    int key(int key, boolean down, boolean first, boolean up, int deviceId, boolean trusted, long now) {
        if (!ok(key) && !back(key)) return NONE;
        if (down) {
            if (!first) return NONE;
            downKey = -1;
            if (!trusted) return UNTRUSTED;
            if (now - shownAt < ARM_MS) return NONE;
            downKey = key;
            downDevice = deviceId;
            return NONE;
        }
        boolean mine = trusted && key == downKey && deviceId == downDevice;
        downKey = -1;
        if (!up || !mine) return NONE;
        return ok(key) ? ALLOW : REFUSE;
    }
}
