package com.nokoding.deck;

/** Decides whether an input event came from a gamepad or a remote. Pure Java. */
final class InputMode {
    private InputMode() {}

    static final int REMOTE = 0, GAMEPAD = 1, POINTER = 2;
    /** Same value as android.view.InputDevice.SOURCE_CLASS_POINTER. */
    static final int CLASS_POINTER = 0x00000002;
    static final int STYLE_GENERIC = 0, STYLE_SONY = 1, STYLE_XBOX = 2;
    // Same values as android.view.InputDevice.SOURCE_GAMEPAD and SOURCE_JOYSTICK.
    static final int SRC_GAMEPAD = 0x00000401, SRC_JOYSTICK = 0x01000010;

    static boolean has(int sources, int src) { return (sources & src) == src; }

    static int classify(int eventSource, int deviceSources, boolean gamepadButton, boolean virtualDevice) {
        if (gamepadButton) return GAMEPAD;
        if (has(eventSource, SRC_JOYSTICK) || has(eventSource, SRC_GAMEPAD)) return GAMEPAD;
        if (!virtualDevice && (has(deviceSources, SRC_GAMEPAD) || has(deviceSources, SRC_JOYSTICK))) return GAMEPAD;
        return REMOTE;
    }

    /** Same rule as android.view.KeyEvent.isGamepadButton: BUTTON_A to BUTTON_MODE, and BUTTON_1 to BUTTON_16. */
    static boolean isGamepadButton(int keyCode) {
        return (keyCode >= 96 && keyCode <= 110) || (keyCode >= 188 && keyCode <= 203);
    }

    /**
     * 2.23: one verdict for a key event, the same in every surface (Deck's window, the overlay service's
     * key filter, the screensaver). A gamepad button is always a gamepad. So is any event whose own source
     * says gamepad or joystick. A device that is not virtual and lists gamepad or joystick among its sources
     * counts as a gamepad too (a D-pad key from a controller carries a plain D-pad source). Everything else
     * is the remote: that includes any key from a virtual device (HDMI CEC, adb) and any plain key from a
     * device with no gamepad or joystick source.
     */
    static int classifyKey(int eventSource, int deviceSources, int keyCode, boolean virtualDevice) {
        return classify(eventSource, deviceSources, keyCode != 0 && isGamepadButton(keyCode), virtualDevice);
    }

    /** A pointer class source (mouse, touchpad, touchscreen, trackball) with no gamepad or joystick part. */
    static boolean pointerOnly(int eventSource) {
        return (eventSource & CLASS_POINTER) != 0 && !has(eventSource, SRC_JOYSTICK) && !has(eventSource, SRC_GAMEPAD);
    }

    static String name(int mode) {
        return mode == GAMEPAD ? "GAMEPAD" : (mode == POINTER ? "POINTER" : "REMOTE");
    }

    static int style(int vendorId) {
        if (vendorId == 0x054c) return STYLE_SONY;
        if (vendorId == 0x045e) return STYLE_XBOX;
        return STYLE_GENERIC;
    }
}
