package com.nokoding.deck;

import java.util.BitSet;
import java.util.HashMap;
import java.util.Locale;

/**
 * 2.23.1: decides REMOTE or GAMEPAD for an input device from evidence, never from a device name. Pure Java.
 *
 * Why: in 2.23 the verdict came from the source bits a device declares. A third party Bluetooth remote that
 * declares gamepad source bits was called a GAMEPAD. Declared sources are a weak hint. What a device really sends
 * is strong: a pad only key (BUTTON_A, L1, THUMBL, MODE) is a gamepad, a TV key (TV_INPUT, CHANNEL_UP, a colour
 * key, media keys, voice assist, letters from a keyboard) is not.
 *
 * Per event, last strong evidence wins:
 *  1. A manual override saved for the device descriptor (THIS DEVICE IS in INPUT LAB).
 *  2. A virtual device (HDMI CEC, adb) is a remote, except for a pad only key.
 *  3. A pad only key, or a real stick or trigger push, is a GAMEPAD.
 *  4. A TV key or a keyboard key is a REMOTE.
 *  5. A remote leaning key (OK, Menu, Home, number keys, volume) is a REMOTE, unless the last strong evidence from
 *     this device was a pad button.
 *  6. Any other key (D-pad, Back) follows the last strong evidence from this device. With none, a device that has
 *     already sent a remote leaning key is a REMOTE, and a brand new device is a GAMEPAD only when its static facts
 *     (declared sources, real stick and trigger axes, pad keys in its layout) clearly say so (score gap of
 *     STATIC_GAP or more). A pad shaped device that has sent nothing yet can still be guessed wrong on its very
 *     first D-pad key. The next key that proves otherwise corrects it.
 */
final class InputEvidence {
    private InputEvidence() {}

    static final int REMOTE = InputMode.REMOTE, GAMEPAD = InputMode.GAMEPAD;
    static final int OV_AUTO = 0, OV_REMOTE = 1, OV_GAMEPAD = 2;
    static final String[] OV_NAMES = {"AUTO", "REMOTE", "GAMEPAD"};
    /** Static score gap (pad minus remote) a device needs before an unknown key is read as a gamepad. */
    static final int STATIC_GAP = 5;
    static final int RING = 12;

    // key classes
    static final int K_NEUTRAL = 0, K_PAD = 1, K_REMOTE = 2, K_SOFT = 3, K_KEYBOARD = 4;

    // axis bits (the Android axis numbers are mapped by axisBit)
    static final int AX_X = 1, AX_Y = 2, AX_Z = 4, AX_RZ = 8, AX_RX = 16, AX_RY = 32, AX_HAT = 64, AX_LT = 128, AX_RT = 256,
            AX_GAS = 512, AX_BRAKE = 1024;
    static final int AX_STICKS = AX_X | AX_Y | AX_Z | AX_RZ | AX_RX | AX_RY;
    static final int AX_TRIGGERS = AX_LT | AX_RT | AX_GAS | AX_BRAKE;

    static final int SRC_KEYBOARD = 0x101, SRC_DPAD = 0x201;

    /** Same numbers as android.view.MotionEvent.AXIS_*. */
    static int axisBit(int axis) {
        switch (axis) {
            case 0: return AX_X;
            case 1: return AX_Y;
            case 11: return AX_Z;
            case 12: return AX_RX;
            case 13: return AX_RY;
            case 14: return AX_RZ;
            case 15: case 16: return AX_HAT;
            case 17: return AX_LT;
            case 18: return AX_RT;
            case 22: return AX_GAS;
            case 23: return AX_BRAKE;
            default: return 0;
        }
    }

    static String axesText(int m) {
        if (m == 0) return "NONE";
        StringBuilder b = new StringBuilder();
        if ((m & AX_X) != 0) b.append("X ");
        if ((m & AX_Y) != 0) b.append("Y ");
        if ((m & AX_Z) != 0) b.append("Z ");
        if ((m & AX_RZ) != 0) b.append("RZ ");
        if ((m & AX_RX) != 0) b.append("RX ");
        if ((m & AX_RY) != 0) b.append("RY ");
        if ((m & AX_HAT) != 0) b.append("HAT ");
        if ((m & AX_LT) != 0) b.append("LTRIGGER ");
        if ((m & AX_RT) != 0) b.append("RTRIGGER ");
        if ((m & AX_GAS) != 0) b.append("GAS ");
        if ((m & AX_BRAKE) != 0) b.append("BRAKE ");
        return b.toString().trim();
    }

    // ------------------------------------------------------------------ key classes

    private static final int[] REMOTE_KEYS = {
            84,                         // SEARCH
            85, 86, 87, 88, 89, 90,     // MEDIA_PLAY_PAUSE, STOP, NEXT, PREVIOUS, REWIND, FAST_FORWARD
            126, 127, 130,              // MEDIA_PLAY, MEDIA_PAUSE, MEDIA_RECORD
            165, 166, 167,              // INFO, CHANNEL_UP, CHANNEL_DOWN
            170, 171, 172, 173, 174, 175, 176, 177,   // TV, WINDOW, GUIDE, DVR, BOOKMARK, CAPTIONS, SETTINGS, TV_POWER
            178, 179, 180, 181, 182,    // TV_INPUT, STB_POWER, STB_INPUT, AVR_POWER, AVR_INPUT
            183, 184, 185, 186,         // PROG_RED, GREEN, YELLOW, BLUE
            187,                        // APP_SWITCH
            219, 226, 229, 230, 231, 233,   // ASSIST, MEDIA_TOP_MENU, LAST_CHANNEL, TV_DATA_SERVICE, VOICE_ASSIST, TV_TELETEXT
            243, 244, 245, 246,         // TV_INPUT_HDMI_1 to 4
            258, 284, 288, 289,         // TV_TIMER_PROGRAMMING, ALL_APPS, PROFILE_SWITCH, DASHBOARD
    };

    private static final int[] SOFT_KEYS = {
            3, 82,                      // HOME, MENU
            23, 66, 160,                // DPAD_CENTER, ENTER, NUMPAD_ENTER
            24, 25, 91, 164, 26,        // VOLUME_UP, VOLUME_DOWN, MUTE, VOLUME_MUTE, POWER
            7, 8, 9, 10, 11, 12, 13, 14, 15, 16,   // 0 to 9
    };

    private static final boolean[] REMOTE_SET = new boolean[512], SOFT_SET = new boolean[512];

    static {
        for (int k : REMOTE_KEYS) REMOTE_SET[k] = true;
        for (int k : SOFT_KEYS) SOFT_SET[k] = true;
    }

    /** A button only a gamepad has. Same ranges as KeyEvent.isGamepadButton. */
    static boolean padKey(int code) {
        return (code >= 96 && code <= 110) || (code >= 188 && code <= 203);
    }

    /** A key only a keyboard has: letters, space, tab, delete, escape, function keys, modifiers, paging. */
    static boolean keyboardKey(int code) {
        if (code >= 29 && code <= 54) return true;                  // A to Z
        if (code >= 131 && code <= 142) return true;                // F1 to F12
        if (code >= 113 && code <= 118) return true;                // CTRL, META, ALT
        if (code >= 57 && code <= 60) return true;                  // ALT and SHIFT
        if (code >= 61 && code <= 62) return true;                  // TAB, SPACE
        if (code == 67 || code == 111 || code == 112) return true;  // DEL, ESCAPE, FORWARD_DEL
        if (code == 92 || code == 93 || code == 115) return true;   // PAGE_UP, PAGE_DOWN, CAPS_LOCK
        if (code >= 122 && code <= 124) return true;                // MOVE_HOME, MOVE_END, INSERT
        return false;
    }

    static int keyClass(int code) {
        if (code <= 0) return K_NEUTRAL;
        if (padKey(code)) return K_PAD;
        if (code < 512 && REMOTE_SET[code]) return K_REMOTE;
        if (keyboardKey(code)) return K_KEYBOARD;
        if (code < 512 && SOFT_SET[code]) return K_SOFT;
        return K_NEUTRAL;
    }

    private static final HashMap<Integer, String> NAMES = new HashMap<>();

    static {
        String[] pad = {"BUTTON_A", "BUTTON_B", "BUTTON_C", "BUTTON_X", "BUTTON_Y", "BUTTON_Z", "BUTTON_L1", "BUTTON_R1", "BUTTON_L2",
                "BUTTON_R2", "BUTTON_THUMBL", "BUTTON_THUMBR", "BUTTON_START", "BUTTON_SELECT", "BUTTON_MODE"};
        for (int i = 0; i < pad.length; i++) NAMES.put(96 + i, pad[i]);
        for (int i = 0; i < 16; i++) NAMES.put(188 + i, "BUTTON_" + (i + 1));
        n(3, "HOME"); n(4, "BACK"); n(19, "DPAD_UP"); n(20, "DPAD_DOWN"); n(21, "DPAD_LEFT"); n(22, "DPAD_RIGHT"); n(23, "DPAD_CENTER");
        n(24, "VOLUME_UP"); n(25, "VOLUME_DOWN"); n(26, "POWER"); n(66, "ENTER"); n(82, "MENU"); n(84, "SEARCH"); n(85, "MEDIA_PLAY_PAUSE");
        n(86, "MEDIA_STOP"); n(87, "MEDIA_NEXT"); n(88, "MEDIA_PREVIOUS"); n(89, "MEDIA_REWIND"); n(90, "MEDIA_FAST_FORWARD");
        n(91, "MUTE"); n(126, "MEDIA_PLAY"); n(127, "MEDIA_PAUSE"); n(130, "MEDIA_RECORD"); n(160, "NUMPAD_ENTER"); n(164, "VOLUME_MUTE");
        n(165, "INFO"); n(166, "CHANNEL_UP"); n(167, "CHANNEL_DOWN"); n(170, "TV"); n(171, "WINDOW"); n(172, "GUIDE"); n(173, "DVR");
        n(174, "BOOKMARK"); n(175, "CAPTIONS"); n(176, "SETTINGS"); n(177, "TV_POWER"); n(178, "TV_INPUT"); n(179, "STB_POWER");
        n(180, "STB_INPUT"); n(181, "AVR_POWER"); n(182, "AVR_INPUT"); n(183, "PROG_RED"); n(184, "PROG_GREEN"); n(185, "PROG_YELLOW");
        n(186, "PROG_BLUE"); n(187, "APP_SWITCH"); n(219, "ASSIST"); n(226, "MEDIA_TOP_MENU"); n(229, "LAST_CHANNEL");
        n(230, "TV_DATA_SERVICE"); n(231, "VOICE_ASSIST"); n(233, "TV_TELETEXT"); n(243, "TV_INPUT_HDMI_1"); n(244, "TV_INPUT_HDMI_2");
        n(245, "TV_INPUT_HDMI_3"); n(246, "TV_INPUT_HDMI_4"); n(258, "TV_TIMER_PROGRAMMING"); n(284, "ALL_APPS"); n(288, "PROFILE_SWITCH");
        n(289, "DASHBOARD"); n(61, "TAB"); n(62, "SPACE"); n(67, "DEL"); n(111, "ESCAPE"); n(112, "FORWARD_DEL"); n(92, "PAGE_UP");
        n(93, "PAGE_DOWN");
        for (int i = 0; i < 10; i++) NAMES.put(7 + i, "" + i);
        for (int i = 0; i < 26; i++) NAMES.put(29 + i, "" + (char) ('A' + i));
        for (int i = 0; i < 12; i++) NAMES.put(131 + i, "F" + (i + 1));
    }

    private static void n(int code, String name) { NAMES.put(code, name); }

    static String keyName(int code) {
        String s = NAMES.get(code);
        return s != null ? s : "KEY " + code;
    }

    // ------------------------------------------------------------------ one device

    /** What Android says about a device (static facts) and what it has sent so far (evidence). */
    static final class Device {
        final String key, name;
        final int vendor, product, sources, axes, kbType, padCaps, remoteCaps;
        final boolean virtual;
        int override = OV_AUTO;

        // evidence from events
        final BitSet padSeen = new BitSet(), remoteSeen = new BitSet(), softSeen = new BitSet(), kbSeen = new BitSet();
        boolean stick, trigger, hat;
        /** The last strong evidence: -1 none, else REMOTE or GAMEPAD. */
        int last = -1;
        final int[] ring = new int[RING];
        int ringN, total;

        Device(String key, String name, int vendor, int product, int sources, int axes, int kbType, int padCaps, int remoteCaps, boolean virtual) {
            this.key = key == null ? "" : key;
            this.name = name == null ? "" : name;
            this.vendor = vendor;
            this.product = product;
            this.sources = sources;
            this.axes = axes;
            this.kbType = kbType;
            this.padCaps = padCaps;
            this.remoteCaps = remoteCaps;
            this.virtual = virtual;
        }

        boolean has(int src) { return InputMode.has(sources, src); }

        /** Pad points from facts only: declared sources, real stick and trigger axes, pad keys in the key layout. Max 7. */
        int staticPad() {
            int s = 0;
            if (has(InputMode.SRC_GAMEPAD)) s++;
            if (has(InputMode.SRC_JOYSTICK)) s++;
            if (Integer.bitCount(axes & AX_STICKS) >= 2) s += 2;
            if ((axes & AX_TRIGGERS) != 0) s++;
            if (padCaps >= 4) s += 2;
            return s;
        }

        /** Remote points from facts only: an alphabetic keyboard, TV keys in the key layout, a plain keyboard or D-pad device. */
        int staticRemote() {
            int s = 0;
            if (kbType == 2) s += 3;
            if (remoteCaps >= 3) s += 2;
            if (!has(InputMode.SRC_GAMEPAD) && !has(InputMode.SRC_JOYSTICK) && (has(SRC_DPAD) || has(SRC_KEYBOARD))) s++;
            return s;
        }

        int padScore() { return staticPad() + 3 * padSeen.cardinality() + (stick ? 3 : 0) + (trigger ? 2 : 0) + (hat ? 1 : 0); }

        int remoteScore() { return staticRemote() + 3 * (remoteSeen.cardinality() + kbSeen.cardinality()) + softSeen.cardinality(); }

        boolean keyboardLike() { return kbType == 2 || kbSeen.cardinality() > 0; }

        /** The last up to 12 key codes, oldest first. */
        int[] lastKeys() {
            int n = Math.min(ringN, RING);
            int[] out = new int[n];
            for (int i = 0; i < n; i++) out[i] = ring[(total - n + i) % RING];
            return out;
        }

        private void push(int code) {
            ring[total % RING] = code;
            total++;
            ringN = Math.min(ringN + 1, RING);
        }
    }

    // ------------------------------------------------------------------ the verdict

    static final class Result {
        final int verdict, keyClass;
        final String why;
        final boolean keyboard;

        Result(int verdict, int keyClass, String why, boolean keyboard) {
            this.verdict = verdict;
            this.keyClass = keyClass;
            this.why = why;
            this.keyboard = keyboard;
        }
    }

    /** One key press. Records it as evidence. */
    static Result onKey(Device d, int code) { return decide(d, code, true); }

    /** The same verdict without recording (repeats, key ups, a second look). */
    static Result peekKey(Device d, int code) { return decide(d, code, false); }

    private static Result decide(Device d, int code, boolean rec) {
        int kc = keyClass(code);
        if (rec) {
            d.push(code);
            if (kc == K_PAD) d.padSeen.set(code);
            else if (kc == K_REMOTE) d.remoteSeen.set(code);
            else if (kc == K_SOFT) d.softSeen.set(code);
            else if (kc == K_KEYBOARD) d.kbSeen.set(code);
        }
        String k = keyName(code);
        if (d.override != OV_AUTO) {
            int v = d.override == OV_GAMEPAD ? GAMEPAD : REMOTE;
            if (rec && kc == K_PAD) d.last = GAMEPAD;
            return new Result(v, kc, "YOU SET THIS DEVICE TO " + OV_NAMES[d.override], d.keyboardLike() && v == REMOTE);
        }
        if (kc == K_PAD) {
            if (rec) d.last = GAMEPAD;
            return new Result(GAMEPAD, kc, k + " IS A PAD ONLY BUTTON", false);
        }
        if (d.virtual) return new Result(REMOTE, kc, "VIRTUAL DEVICE (HDMI CEC OR ADB), NO PAD BUTTON", false);
        if (kc == K_REMOTE) {
            if (rec) d.last = REMOTE;
            return new Result(REMOTE, kc, k + " IS A TV REMOTE KEY", false);
        }
        if (kc == K_KEYBOARD) {
            if (rec) d.last = REMOTE;
            return new Result(REMOTE, kc, k + " IS A KEYBOARD KEY, COUNTED AS REMOTE", true);
        }
        if (kc == K_SOFT) {
            if (d.last == GAMEPAD) return new Result(GAMEPAD, kc, k + " LEANS REMOTE BUT THE LAST STRONG KEY WAS A PAD BUTTON", false);
            return new Result(REMOTE, kc, k + " LEANS REMOTE AND NO PAD BUTTON WAS SEEN", d.keyboardLike());
        }
        return neutral(d, k);
    }

    private static Result neutral(Device d, String k) {
        if (d.last == GAMEPAD) return new Result(GAMEPAD, K_NEUTRAL, k + " IS SHARED, THE LAST STRONG KEY WAS A PAD BUTTON", false);
        if (d.last == REMOTE) return new Result(REMOTE, K_NEUTRAL, k + " IS SHARED, THE LAST STRONG KEY WAS A REMOTE KEY", d.keyboardLike());
        if (d.softSeen.cardinality() > 0) return new Result(REMOTE, K_NEUTRAL, k + " IS SHARED, THIS DEVICE SENT A REMOTE LEANING KEY", d.keyboardLike());
        int sp = d.staticPad(), sr = d.staticRemote();
        if (sp - sr >= STATIC_GAP) return new Result(GAMEPAD, K_NEUTRAL, k + " IS SHARED, NOTHING ELSE SEEN, THE DEVICE FACTS SAY PAD " + sp + " AGAINST REMOTE " + sr, false);
        return new Result(REMOTE, K_NEUTRAL, k + " IS SHARED, NOTHING ELSE SEEN, THE DEVICE FACTS ARE NOT PAD ENOUGH (PAD " + sp + " REMOTE " + sr + ")", d.keyboardLike());
    }

    /**
     * A stick, trigger or hat movement that really counts (the caller has checked the dead zone).
     * Sticks and triggers are pad evidence. A hat is shared: a remote's D-pad can be a hat, so it follows the
     * device's last strong evidence like any shared key.
     */
    static Result onMotion(Device d, boolean stickPush, boolean triggerPush, boolean hatPush) {
        if (d.override != OV_AUTO) {
            int v = d.override == OV_GAMEPAD ? GAMEPAD : REMOTE;
            return new Result(v, K_NEUTRAL, "YOU SET THIS DEVICE TO " + OV_NAMES[d.override], false);
        }
        if (stickPush || triggerPush) {
            if (stickPush) d.stick = true;
            if (triggerPush) d.trigger = true;
            d.last = GAMEPAD;
            return new Result(GAMEPAD, K_PAD, (stickPush ? "A STICK" : "A TRIGGER") + " MOVED, ONLY A GAMEPAD HAS THAT", false);
        }
        if (hatPush) {
            d.hat = true;
            return neutral(d, "THE HAT");
        }
        return neutral(d, "THIS MOVEMENT");
    }

    // ------------------------------------------------------------------ report

    static String kind(Device d, Result r) {
        if (r == null) return "UNKNOWN";
        if (r.verdict == GAMEPAD) return "GAMEPAD";
        return r.keyboard || d.keyboardLike() ? "KEYBOARD (COUNTS AS REMOTE)" : "REMOTE";
    }

    static String hex(int v) { return "0x" + Integer.toHexString(v).toUpperCase(Locale.ROOT); }

    static String keysText(Device d) {
        int[] k = d.lastKeys();
        if (k.length == 0) return "NONE YET";
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < k.length; i++) {
            if (i > 0) b.append(' ');
            b.append(keyName(k[i]));
        }
        return b.toString();
    }

    static String kbTypeText(int t) { return t == 2 ? "ALPHABETIC" : (t == 1 ? "NON ALPHABETIC" : "NONE"); }

    /** The plain text report the LOG chip writes. sourceWords turns a source number into words. */
    static String report(Device d, Result r, String sourceWords) {
        StringBuilder b = new StringBuilder();
        b.append("INPUT LAB REPORT\n");
        b.append("NAME  ").append(d.name.isEmpty() ? "UNKNOWN" : d.name.toUpperCase(Locale.ROOT)).append('\n');
        b.append("DESCRIPTOR  ").append(d.key.isEmpty() ? "NONE" : d.key).append('\n');
        b.append("VENDOR  ").append(hex(d.vendor)).append("  PRODUCT  ").append(hex(d.product)).append('\n');
        b.append("SOURCES  ").append(hex(d.sources)).append("  ").append(sourceWords).append('\n');
        b.append("AXES  ").append(axesText(d.axes)).append('\n');
        b.append("KEYBOARD TYPE  ").append(kbTypeText(d.kbType)).append("  VIRTUAL  ").append(d.virtual ? "YES" : "NO").append('\n');
        b.append("LAYOUT KEYS  PAD ").append(d.padCaps).append("  REMOTE ").append(d.remoteCaps).append('\n');
        b.append("LAST KEYS  ").append(keysText(d)).append('\n');
        b.append("SCORE  REMOTE ").append(d.remoteScore()).append("  PAD ").append(d.padScore())
                .append("  (FACTS REMOTE ").append(d.staticRemote()).append(" PAD ").append(d.staticPad()).append(")\n");
        b.append("OVERRIDE  ").append(OV_NAMES[d.override]).append('\n');
        if (r != null) {
            b.append("VERDICT  ").append(kind(d, r)).append('\n');
            b.append("WHY  ").append(r.why);
        } else {
            b.append("VERDICT  NOTHING SEEN YET");
        }
        return b.toString();
    }

    // ------------------------------------------------------------------ saved overrides (per device descriptor)

    /** "descriptor=1,descriptor=2". Only AUTO is left out. */
    static String saveOverrides(HashMap<String, Integer> m) {
        StringBuilder b = new StringBuilder();
        java.util.ArrayList<String> keys = new java.util.ArrayList<>(m.keySet());
        java.util.Collections.sort(keys);
        for (String k : keys) {
            Integer v = m.get(k);
            if (v == null || v == OV_AUTO || !stableKey(k)) continue;
            if (b.length() > 0) b.append(',');
            b.append(k).append('=').append(v);
        }
        return b.toString();
    }

    static HashMap<String, Integer> loadOverrides(String s) {
        HashMap<String, Integer> m = new HashMap<>();
        if (s == null) return m;
        for (String part : s.split(",")) {
            int eq = part.lastIndexOf('=');
            if (eq <= 0 || eq == part.length() - 1) continue;
            String k = part.substring(0, eq);
            if (!stableKey(k) || m.size() >= 64) continue;
            try {
                int v = Integer.parseInt(part.substring(eq + 1).trim());
                if (v == OV_REMOTE || v == OV_GAMEPAD) m.put(k, v);
            } catch (NumberFormatException ignored) { }
        }
        return m;
    }

    /** A real descriptor: not empty, not a fallback made from a device id, plain characters only, short. */
    static boolean stableKey(String k) {
        if (k == null || k.isEmpty() || k.length() > 80 || k.startsWith("id:")) return false;
        for (int i = 0; i < k.length(); i++) {
            char c = k.charAt(i);
            if (c == ',' || c == '=' || c < 33 || c > 126) return false;
        }
        return true;
    }

    static int nextOverride(int ov) { return (ov + 1) % 3; }
}
