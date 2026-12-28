package com.nokoding.deck;

import static com.nokoding.deck.LogicTests.check;
import static com.nokoding.deck.LogicTests.section;

/** 2.23 input mode: the classifier for remote, gamepad and mixed devices, and the shared last input tracker. */
final class Tests223A {
    private Tests223A() {}

    static final int KEYBOARD = 0x101, DPAD = 0x201;
    static final int DUALSENSE = InputMode.SRC_GAMEPAD | InputMode.SRC_JOYSTICK | DPAD | KEYBOARD;
    static final int KC_DPAD_CENTER = 23, KC_DPAD_UP = 19, KC_BACK = 4, KC_A = 96, KC_MODE = 110, KC_MENU = 82, KC_VOL_UP = 24;

    static void run() {
        section("2.23 input mode: classifier");
        // a remote: keyboard and D-pad sources, a real (not virtual) device
        check(InputMode.classifyKey(KEYBOARD | DPAD, KEYBOARD | DPAD, KC_DPAD_CENTER, false) == InputMode.REMOTE, "remote OK is REMOTE");
        check(InputMode.classifyKey(KEYBOARD, KEYBOARD | DPAD, KC_BACK, false) == InputMode.REMOTE, "remote Back is REMOTE");
        check(InputMode.classifyKey(KEYBOARD, KEYBOARD, KC_VOL_UP, false) == InputMode.REMOTE, "remote volume is REMOTE");
        check(InputMode.classifyKey(KEYBOARD, KEYBOARD, KC_MENU, true) == InputMode.REMOTE, "a key from a virtual device (HDMI CEC, adb) is REMOTE");
        check(InputMode.classifyKey(0, 0, KC_DPAD_CENTER, false) == InputMode.REMOTE, "an event that knows nothing about itself is REMOTE");
        // a gamepad
        check(InputMode.classifyKey(KEYBOARD, DUALSENSE, KC_A, false) == InputMode.GAMEPAD, "BUTTON_A is GAMEPAD even with a plain keyboard source");
        check(InputMode.classifyKey(KEYBOARD, KEYBOARD, KC_MODE, true) == InputMode.GAMEPAD, "BUTTON_MODE (the PS button) is GAMEPAD even from a virtual device");
        check(InputMode.classifyKey(DPAD | InputMode.SRC_GAMEPAD, DUALSENSE, KC_DPAD_UP, false) == InputMode.GAMEPAD, "a D-pad key with a gamepad event source is GAMEPAD");
        check(InputMode.classifyKey(DPAD, DUALSENSE, KC_DPAD_UP, false) == InputMode.GAMEPAD, "a D-pad key with a plain source from a device that lists gamepad sources is GAMEPAD");
        // mixed
        check(InputMode.classifyKey(DPAD, DUALSENSE, KC_DPAD_UP, true) == InputMode.REMOTE, "the same key from a virtual device is REMOTE");
        check(InputMode.classifyKey(InputMode.SRC_JOYSTICK, KEYBOARD, 0, true) == InputMode.GAMEPAD, "a joystick event source is GAMEPAD whatever the device says");
        check(InputMode.classifyKey(KEYBOARD | DPAD, KEYBOARD | DPAD, KC_DPAD_CENTER, false) == InputMode.classify(KEYBOARD | DPAD, KEYBOARD | DPAD, false, false), "classifyKey agrees with classify");
        // the button table
        check(!InputMode.isGamepadButton(95) && InputMode.isGamepadButton(96) && InputMode.isGamepadButton(110) && !InputMode.isGamepadButton(111), "gamepad buttons are 96 to 110");
        check(!InputMode.isGamepadButton(187) && InputMode.isGamepadButton(188) && InputMode.isGamepadButton(203) && !InputMode.isGamepadButton(204), "BUTTON_1 to BUTTON_16 are gamepad buttons");
        check(!InputMode.isGamepadButton(KC_DPAD_CENTER) && !InputMode.isGamepadButton(KC_BACK) && !InputMode.isGamepadButton(KC_MENU), "OK, Back and Menu are not gamepad buttons");
        check(InputMode.pointerOnly(0x2002) && !InputMode.pointerOnly(DUALSENSE | 0x2) && !InputMode.pointerOnly(KEYBOARD), "pointerOnly: a mouse yes, a joystick or a keyboard no");
        check(InputMode.name(InputMode.REMOTE).equals("REMOTE") && InputMode.name(InputMode.GAMEPAD).equals("GAMEPAD") && InputMode.name(InputMode.POINTER).equals("POINTER"), "verdict names");

        section("2.23 input mode: the shared last input tracker");
        InputTrack.reset();
        check(!InputTrack.seen() && InputTrack.mode() == InputMode.REMOTE && !InputTrack.gamepad(), "before any input the mode is REMOTE and nothing was seen");
        boolean ch = InputTrack.note(InputMode.REMOTE, 5, "Remote", KEYBOARD | DPAD, KEYBOARD | DPAD, false, 0x18d1, KC_DPAD_CENTER, false, 1000);
        check(ch && InputTrack.seen() && InputTrack.mode() == InputMode.REMOTE && InputTrack.deviceId() == 5, "the first event counts as a change");
        ch = InputTrack.note(InputMode.REMOTE, 5, "Remote", KEYBOARD | DPAD, KEYBOARD | DPAD, false, 0x18d1, KC_DPAD_UP, false, 1100);
        check(!ch, "the same kind again is no change");
        ch = InputTrack.note(InputMode.GAMEPAD, 9, "Wireless Controller", DUALSENSE, DUALSENSE, false, 0x054c, KC_A, false, 2000);
        check(ch && InputTrack.gamepad() && InputTrack.padId() == 9 && InputTrack.padStyle() == InputMode.STYLE_SONY, "a pad button flips to GAMEPAD and remembers the pad and its glyphs");
        ch = InputTrack.note(InputMode.REMOTE, 5, "Remote", KEYBOARD | DPAD, KEYBOARD | DPAD, false, 0x18d1, KC_DPAD_CENTER, false, 3000);
        check(ch && !InputTrack.gamepad() && InputTrack.mode() == InputMode.REMOTE, "the remote after the pad flips back: the idle pad stops counting");
        check(InputTrack.padId() == 9 && InputTrack.padStyle() == InputMode.STYLE_SONY, "the last pad is still known for rumble and glyphs");
        check(InputTrack.devName().equals("Remote") && InputTrack.keyCode() == KC_DPAD_CENTER && !InputTrack.virtual() && InputTrack.vendor() == 0x18d1 && !InputTrack.wasMotion(), "the lab fields are the last event's");
        check(InputTrack.recent(3500, 1000) && !InputTrack.recent(5000, 1000), "recent() looks at the time of the last event");
        ch = InputTrack.note(InputMode.GAMEPAD, 11, "Xbox Wireless Controller", DUALSENSE, DUALSENSE, false, 0x045e, 0, true, 4000);
        check(ch && InputTrack.wasMotion() && InputTrack.padStyle() == InputMode.STYLE_XBOX && InputTrack.padId() == 11, "a stick push from another pad switches the pad and the glyph style");
        ch = InputTrack.note(InputMode.POINTER, 12, "Mouse", 0x2002, 0x2002, false, 0, 0, true, 4100);
        check(ch && InputTrack.mode() == InputMode.POINTER && InputTrack.padId() == 11, "a pointer is its own mode and does not forget the pad");
        ch = InputTrack.note(InputMode.GAMEPAD, -1, "", KEYBOARD, KEYBOARD, true, 0, KC_MODE, false, 4200);
        check(InputTrack.gamepad() && InputTrack.padId() == 11, "a virtual gamepad button flips the mode but never replaces the real pad");
        InputTrack.witness(false); InputTrack.witness(true); InputTrack.witness(true);
        check(InputTrack.windowKeys() == 1 && InputTrack.serviceKeys() == 2, "the witness counters count the window and the service apart");
        check(InputTrack.hex(0x1000511).equals("0x1000511") && InputTrack.hex(255).equals("0xFF"), "hex text for the lab");
        InputTrack.reset();
        check(!InputTrack.seen() && InputTrack.count() == 0 && InputTrack.padId() == -1, "reset forgets everything");
    }
}
