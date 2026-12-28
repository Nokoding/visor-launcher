package com.nokoding.deck;

/**
 * 2.23: the one place that knows which kind of device was used last. HomeActivity (its own window),
 * PsService (the accessibility key filter, which sees every key in every app) and DeckDream (the screensaver)
 * all write here, and every surface reads from here when it draws and on each key. Before this, Deck
 * kept the mode in HomeActivity only, so a key that never reached its window (a game in front, the PS menu,
 * a test screen, a remapped button) never changed it, and the PS menu decided once when it opened.
 *
 * The last input wins: the mode is whatever device sent the last event. A gamepad that stays paired and
 * idle sends nothing, so it stops counting the moment the remote is pressed. Pure Java, no Android types:
 * the Android side passes plain numbers (InputWatch). Written and read on the main thread, the fields are
 * volatile for the odd read from another thread.
 */
final class InputTrack {
    private InputTrack() {}

    private static volatile int mode = InputMode.REMOTE, deviceId = -1, style = InputMode.STYLE_GENERIC;
    /** The last gamepad that sent anything, kept for rumble, glyphs and the gyro, even while the remote is the last input. */
    private static volatile int padId = -1, padStyle = InputMode.STYLE_GENERIC;
    private static volatile boolean seen;
    private static volatile long at;
    private static volatile int count;
    // what the INPUT LAB shows
    private static volatile String devName = "";
    private static volatile int evSource, devSources, vendor, keyCode;
    private static volatile boolean virt, motion;
    private static volatile int rawVerdict;
    private static volatile int winKeys, svcKeys;
    // 2.23.1: evidence per device, the saved manual overrides, and the last verdict with its reason
    private static final java.util.HashMap<String, InputEvidence.Device> devices = new java.util.HashMap<>();
    private static java.util.HashMap<String, Integer> overrides = new java.util.HashMap<>();
    private static volatile InputEvidence.Device lastDev;
    private static volatile InputEvidence.Result lastRes;

    /** Forget everything (tests). */
    static void reset() {
        mode = InputMode.REMOTE; deviceId = -1; style = InputMode.STYLE_GENERIC;
        padId = -1; padStyle = InputMode.STYLE_GENERIC;
        seen = false; at = 0; count = 0;
        devName = ""; evSource = 0; devSources = 0; vendor = 0; keyCode = 0; virt = false; motion = false; rawVerdict = 0;
        winKeys = 0; svcKeys = 0;
        synchronized (devices) { devices.clear(); overrides = new java.util.HashMap<>(); }
        lastDev = null; lastRes = null;
    }

    /** The evidence record of a device, or null when this device has not been seen yet. */
    static InputEvidence.Device device(String key) {
        synchronized (devices) { return devices.get(key); }
    }

    /** Keeps a new device record. Applies the saved override for its descriptor. */
    static InputEvidence.Device register(InputEvidence.Device d) {
        synchronized (devices) {
            Integer ov = overrides.get(d.key);
            if (ov != null) d.override = ov;
            devices.put(d.key, d);
            return d;
        }
    }

    static int overrideFor(String key) {
        synchronized (devices) { Integer v = overrides.get(key); return v == null ? InputEvidence.OV_AUTO : v; }
    }

    /** Loads the saved overrides (from prefs) and applies them to devices already seen. */
    static void loadOverrides(String saved) {
        synchronized (devices) {
            overrides = InputEvidence.loadOverrides(saved);
            for (InputEvidence.Device d : devices.values()) { Integer v = overrides.get(d.key); d.override = v == null ? InputEvidence.OV_AUTO : v; }
        }
    }

    /** Sets or clears the override of one device. @return the text to save in prefs. */
    static String setOverride(String key, int ov) {
        synchronized (devices) {
            if (ov == InputEvidence.OV_AUTO) overrides.remove(key); else overrides.put(key, ov);
            InputEvidence.Device d = devices.get(key);
            if (d != null) d.override = ov;
            return InputEvidence.saveOverrides(overrides);
        }
    }

    /** One event with its evidence verdict. Same as note(), plus the device record and the reason for the lab. */
    static boolean noteEvidence(InputEvidence.Device d, InputEvidence.Result r, int dev, int eventSource, int key, boolean isMotion, long nowMs) {
        lastDev = d;
        lastRes = r;
        return note(r.verdict, dev, d.name, eventSource, d.sources, d.virtual, d.vendor, key, isMotion, nowMs);
    }

    static InputEvidence.Device lastDevice() { return lastDev; }
    static InputEvidence.Result lastResult() { return lastRes; }

    /** A key press reached Deck's window (service false) or the overlay service's key filter (service true). */
    static void witness(boolean service) { if (service) svcKeys++; else winKeys++; }
    static int windowKeys() { return winKeys; }
    static int serviceKeys() { return svcKeys; }

    /**
     * One input event.
     * @param m        InputMode.REMOTE, GAMEPAD or POINTER, already decided
     * @param key      key code, or 0 for a motion event
     * @return true when the mode changed (the caller redraws)
     */
    static boolean note(int m, int dev, String name, int eventSource, int deviceSrc, boolean virtual, int vendorId, int key, boolean isMotion, long nowMs) {
        boolean changed = !seen || m != mode;
        seen = true;
        mode = m;
        deviceId = dev;
        at = nowMs;
        count++;
        devName = name == null ? "" : name;
        evSource = eventSource;
        devSources = deviceSrc;
        virt = virtual;
        vendor = vendorId;
        keyCode = key;
        motion = isMotion;
        rawVerdict = m;
        int st = m == InputMode.GAMEPAD ? InputMode.style(vendorId) : style;
        if (m == InputMode.GAMEPAD && !virtual) {
            if (padId != dev || padStyle != st) changed = true;
            padId = dev;
            padStyle = st;
        }
        if (st != style) { style = st; if (m == InputMode.GAMEPAD) changed = true; }
        return changed;
    }

    static boolean seen() { return seen; }
    static int mode() { return mode; }
    static boolean gamepad() { return mode == InputMode.GAMEPAD; }
    static int deviceId() { return deviceId; }
    /** Glyph style of the last gamepad used (Sony, Xbox, generic). */
    static int padStyle() { return padStyle; }
    static int padId() { return padId; }
    static long at() { return at; }
    static int count() { return count; }
    static String devName() { return devName; }
    static int eventSource() { return evSource; }
    static int deviceSources() { return devSources; }
    static boolean virtual() { return virt; }
    static int vendor() { return vendor; }
    static int keyCode() { return keyCode; }
    static boolean wasMotion() { return motion; }

    /** True when the last input is newer than ms ago. */
    static boolean recent(long nowMs, long ms) { return seen && nowMs - at <= ms; }

    static String hex(int v) { return "0x" + Integer.toHexString(v).toUpperCase(java.util.Locale.ROOT); }
}
