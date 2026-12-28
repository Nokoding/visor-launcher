package com.nokoding.deck;

/** Casting settings as plain values: modes, the receiver's name and the choices in ADVANCED. No Android imports. */
final class AirConfig {
    private AirConfig() {
    }

    static final int OFF = 0, ALWAYS = 1, TOGGLE = 2;
    static final String[] MODE_NAMES = { "OFF", "ALWAYS ON", "CONTROL CENTER TOGGLE" };

    static final String P_MODE = "airMode", P_CODE = "airCode",
            P_HD = "air1080", P_H265 = "airH265", P_DELAY = "airDelay", P_DEBUG = "airDebug", P_ID = "airId";
    /** 2.46: PICTURE FIT and OVERSCAN, applied to the running session as they change. */
    static final String P_FIT = "airFit", P_OVER = "airOver", P_OVER_W = "airOverW", P_OVER_H = "airOverH";
    static final String[] FIT_NAMES = { "FIT", "STRETCH", "ZOOM" };
    // 2.45: one name and one control center switch for both receivers, and Miracast's own mode and GUID
    static final String P_NAME = "castName", P_ON = "castOn", P_MIRA = "miraMode", P_GUID = "miraGuid";
    /** The keys of 2.44 and what they are called now. */
    static final String[][] RENAMED = { { "airName", P_NAME }, { "airOn", P_ON } };

    /** The names RECEIVER NAME steps through. TYPE A NAME and adb set any other. */
    static final String[] NAMES = { "Visor", "Living Room", "Bedroom", "Office", "TV" };
    /** mDNS labels hold 63 bytes and the audio record puts 13 before the name. */
    static final int NAME_BYTES = 48;
    /** 2.46: how many characters TYPE A NAME takes. */
    static final int TYPED_MAX = 40;

    /** What a typed name is saved as: trimmed, 40 characters at most and short enough for mDNS. Null saves nothing. */
    static String typedName(String raw) {
        if (raw == null) return null;
        String s = raw.trim();
        if (s.codePointCount(0, s.length()) > TYPED_MAX) s = s.substring(0, s.offsetByCodePoints(0, TYPED_MAX));
        for (int i = 0; i < s.length(); ) {
            int c = s.codePointAt(i);
            i += Character.charCount(c);
            if (!Character.isISOControl(c) && !Character.isWhitespace(c) && (c < 0xD800 || c > 0xDFFF)) return cleanName(s);
        }
        return null;   // nothing anybody could read
    }

    static final int[] DELAYS_MS = { 0, 100, 250, 500, 1000 };
    static final int DELAY_DEFAULT_MS = 250;
    static final int FPS = 30;

    static int clampMode(int mode) {
        return mode == ALWAYS || mode == TOGGLE ? mode : OFF;
    }

    /** ALWAYS ON runs whatever the tile says; the tile's state only counts in toggle mode. */
    static boolean shouldRun(int mode, boolean tileOn) {
        return mode == ALWAYS || (mode == TOGGLE && tileOn);
    }

    /** The CAST tile is there when either receiver is set to CONTROL CENTER TOGGLE. */
    static boolean tileShown(int airMode, int miraMode) {
        return airMode == TOGGLE || miraMode == TOGGLE;
    }

    /**
     * What an update from 2.44 has to write: the new key with the old value for every old key that has no new one
     * yet. The old keys are removed by the caller.
     */
    static java.util.Map<String, Object> migration(java.util.Map<String, ?> all) {
        java.util.HashMap<String, Object> out = new java.util.HashMap<>();
        for (String[] r : RENAMED) if (all.get(r[0]) != null && all.get(r[1]) == null) out.put(r[1], all.get(r[0]));
        return out;
    }

    /** The STATUS row: both receivers, whether Win+K can see the TV, and its address. */
    static String statusLine(String air, String mira, String beacon, String ip) {
        StringBuilder o = new StringBuilder("AIRPLAY ").append(air).append(", MIRACAST ").append(mira);
        if (!beacon.isEmpty()) o.append(", WIN+K ").append(beacon.equals("ON") ? "CAN SEE IT" : beacon);
        if (ip != null && !ip.isEmpty()) o.append(", IP ").append(ip);
        return o.toString();
    }

    /** A GUID as Windows' mDNS record writes it. */
    static boolean validGuid(String g) {
        return g != null && g.matches("\\{[0-9A-F]{8}-[0-9A-F]{4}-[0-9A-F]{4}-[0-9A-F]{4}-[0-9A-F]{12}\\}");
    }

    /** After a boot only ALWAYS ON starts by itself: the tile is off until it is pressed. */
    static boolean runsAtBoot(int mode) {
        return mode == ALWAYS;
    }

    /** A name that is safe to announce: no control characters, trimmed, at most NAME_BYTES of UTF-8. */
    static String cleanName(String raw) {
        if (raw == null) return NAMES[0];
        StringBuilder out = new StringBuilder();
        int bytes = 0;
        String s = raw.trim();
        for (int i = 0; i < s.length(); ) {
            int c = s.codePointAt(i);
            i += Character.charCount(c);
            if (Character.isISOControl(c) || (c >= 0xD800 && c <= 0xDFFF)) continue;
            int n = c < 0x80 ? 1 : c < 0x800 ? 2 : c < 0x10000 ? 3 : 4;
            if (bytes + n > NAME_BYTES) break;
            bytes += n;
            out.appendCodePoint(c);
        }
        String name = out.toString().trim();
        return name.isEmpty() || name.equals(".local") ? NAMES[0] : name;
    }

    /** The preset list as the row shows it, with a custom name (set by adb) added at the end. */
    static String[] nameChoices(String current) {
        for (String n : NAMES) if (n.equals(current)) return NAMES.clone();
        String[] all = java.util.Arrays.copyOf(NAMES, NAMES.length + 1);
        all[NAMES.length] = current;
        return all;
    }

    static int indexOf(String[] all, String value) {
        for (int i = 0; i < all.length; i++) if (all[i].equals(value)) return i;
        return 0;
    }

    /**
     * 2.52 RESOLUTION: one row, three values. It is saved as two switches so that a saved 720P or 1080P keeps its
     * meaning: P_HD off is 720P 60, P_HD on is 1080P 30, and P_HD with P_HD60 is 1080P 60.
     */
    static final int RES_720P60 = 0, RES_1080P30 = 1, RES_1080P60 = 2;
    static final String P_HD60 = "air1080p60";
    static final String[] RES_NAMES = { "720P 60", "1080P 30", "1080P 60" };

    static int res(boolean hd, boolean sixty) {
        return !hd ? RES_720P60 : sixty ? RES_1080P60 : RES_1080P30;
    }

    static boolean resHd(int res) {
        return res == RES_1080P30 || res == RES_1080P60;
    }

    static boolean resSixty(int res) {
        return res == RES_1080P60;
    }

    /** The most pictures a second AirPlay is told. 2.52.1: 60 at 720P too, as the row says. */
    static int airFps(boolean hd, boolean sixty) {
        return res(hd, sixty) == RES_1080P30 ? FPS : 60;
    }

    /** 2.52 PICTURE TIMING: QUICK shows each picture at once, SMOOTH holds it back a little. */
    static final String P_SMOOTH = "castSmooth";
    static final String[] TIMING_NAMES = { "QUICK", "SMOOTH" };

    static int width(boolean hd) {
        return hd ? 1920 : 1280;
    }

    static int height(boolean hd) {
        return hd ? 1080 : 720;
    }

    static int delayIndex(int ms) {
        for (int i = 0; i < DELAYS_MS.length; i++) if (DELAYS_MS[i] == ms) return i;
        return delayIndex(DELAY_DEFAULT_MS);
    }

    /**
     * The receiver's identity: 6 bytes that stand in for a network card address. Android does not tell apps the real
     * one, so Deck makes its own once and keeps it. 12 hex digits in, a locally administered unicast address out.
     */
    static byte[] hwAddress(String id) {
        byte[] hw = new byte[6];
        for (int i = 0; i < 12; i++) {
            int d = id != null && i < id.length() ? Character.digit(id.charAt(i), 16) : 0;
            hw[i / 2] = (byte) ((hw[i / 2] << 4) | Math.max(0, d));
        }
        hw[0] = (byte) ((hw[0] & 0xFC) | 0x02);
        return hw;
    }

    static boolean validId(String id) {
        if (id == null || id.length() != 12) return false;
        for (int i = 0; i < 12; i++) if (Character.digit(id.charAt(i), 16) < 0) return false;
        return true;
    }

    static String newId(byte[] random) {
        StringBuilder s = new StringBuilder();
        for (int i = 0; i < 6; i++) {
            s.append(Character.forDigit((random[i] >> 4) & 15, 16)).append(Character.forDigit(random[i] & 15, 16));
        }
        return s.toString();
    }
}
