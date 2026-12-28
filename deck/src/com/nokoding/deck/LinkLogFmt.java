package com.nokoding.deck;

/**
 * 2.29: the words of the LINK LOG, pure Java. One line per event: a stamp (month-day and time), a short kind, then
 * the facts in plain capitals. Nothing here takes a token, a note text or a request body, so none of them can reach the file.
 * Peers and paths are filtered to the characters they can really have.
 */
final class LinkLogFmt {
    /** 2.48: the phone asks GET /replies over and over while a reply waits. A good answer is not worth a LINK LOG line. */
    static boolean quietPoll(String method, String path, int status) {
        return status == 200 && "GET".equals(method) && ("/replies".equals(path) || (path != null && path.startsWith("/adb/pair/")));
    }

    private LinkLogFmt() {}

    static final String K_START = "START", K_STOP = "STOP", K_REQ = "REQ", K_WAKE = "WAKE", K_LOCK = "LOCK", K_POWER = "POWER",
            K_NET = "NET", K_PROC = "PROC", K_WATCH = "WATCH", K_NOTE = "NOTE", K_ADB = "ADB";

    private static String two(long v) { return v < 10 ? "0" + v : String.valueOf(v); }

    /** "11-26 14:03:22" from a wall clock time and the zone offset, both in milliseconds. */
    static String stamp(long wallMs, int offsetMs) {
        long local = wallMs + offsetMs;
        long days = Math.floorDiv(local, 86400000L);
        long ms = Math.floorMod(local, 86400000L);
        long z = days + 719468;
        long era = Math.floorDiv(z, 146097L);
        long doe = z - era * 146097L;
        long yoe = (doe - doe / 1460 + doe / 36524 - doe / 146096) / 365;
        long doy = doe - (365 * yoe + yoe / 4 - yoe / 100);
        long mp = (5 * doy + 2) / 153;
        long d = doy - (153 * mp + 2) / 5 + 1;
        long m = mp < 10 ? mp + 3 : mp - 9;
        long h = ms / 3600000L, mi = ms / 60000L % 60, s = ms / 1000L % 60;
        return two(m) + "-" + two(d) + " " + two(h) + ":" + two(mi) + ":" + two(s);
    }

    /** The stamp, the kind padded to 5 characters, then the text. */
    static String line(long wallMs, int offsetMs, String kind, String text) {
        String k = kind == null ? "" : kind;
        StringBuilder b = new StringBuilder(stamp(wallMs, offsetMs)).append("  ").append(k);
        for (int i = k.length(); i < 5; i++) b.append(' ');
        return b.append("  ").append(text == null ? "" : text).toString();
    }

    /** A length of time in words: 850 MS, 12 S, 4 MIN 20 S, 3 H 02 MIN, 2 D 4 H. A negative value means none. */
    static String since(long ms) {
        if (ms < 0) return "NONE";
        if (ms < 1000) return ms + " MS";
        long s = ms / 1000;
        if (s < 60) return s + " S";
        long m = s / 60;
        if (m < 60) return s % 60 == 0 ? m + " MIN" : m + " MIN " + (s % 60) + " S";
        long h = m / 60;
        if (h < 24) return h + " H " + two(m % 60) + " MIN";
        return (h / 24) + " D " + (h % 24) + " H";
    }

    /** Keeps letters, digits and / . _ - only, at most 40 characters. Anything else is a question mark. */
    static String safePath(String p) {
        if (p == null || p.isEmpty()) return "?";
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < p.length() && b.length() < 40; i++) {
            char c = p.charAt(i);
            boolean ok = (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9') || c == '/' || c == '.' || c == '_' || c == '-';
            b.append(ok ? c : '?');
        }
        return b.toString();
    }

    /** An address as text: digits, hex letters, dots, colons and a percent sign only, at most 45 characters. */
    static String safePeer(String p) {
        if (p == null || p.isEmpty()) return "?";
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < p.length() && b.length() < 45; i++) {
            char c = p.charAt(i);
            boolean ok = (c >= '0' && c <= '9') || (c >= 'a' && c <= 'f') || (c >= 'A' && c <= 'F') || c == '.' || c == ':' || c == '%';
            b.append(ok ? c : '?');
        }
        return b.toString();
    }

    /** One incoming request. sinceMs is the time since the request before it, or a negative value for the first one. */
    static String req(String method, String path, String peer, long sinceMs, long tookMs, int status) {
        String m = method == null || method.isEmpty() ? "?" : safePath(method);
        return m + " " + safePath(path) + "  FROM " + safePeer(peer) + "  STATUS " + status + "  TOOK " + tookMs + " MS  SINCE LAST "
                + (sinceMs < 0 ? "NONE (FIRST SINCE START)" : since(sinceMs));
    }

    /** A request that came after a long quiet time. The log marks it, because that is the case that failed on the TV. */
    static final long QUIET_MS = 10 * 60 * 1000L;

    static boolean afterQuiet(long sinceMs) { return sinceMs >= QUIET_MS; }

    static String yn(int v) { return v > 0 ? "YES" : (v == 0 ? "NO" : "?"); }

    static String onOff(int v) { return v > 0 ? "ON" : (v == 0 ? "OFF" : "?"); }

    static String bucket(int b) {
        switch (b) {
            case 5: return "EXEMPTED";
            case 10: return "ACTIVE";
            case 20: return "WORKING SET";
            case 30: return "FREQUENT";
            case 40: return "RARE";
            case 45: return "RESTRICTED";
            case 50: return "NEVER";
            default: return b < 0 ? "?" : "CODE " + b;
        }
    }

    /**
     * The power facts of one moment. Every flag is 1 (yes), 0 (no) or -1 (this Android cannot say). sleptMs is the time the
     * CPU was in deep sleep since the last check, or a negative value when not known.
     */
    static String power(int doze, int lightDoze, int saver, int lowPowerStandby, int lowPowerExempt, int battOpt, int bucket, int interactive, long sleptMs) {
        return "DOZE " + onOff(doze) + "  LIGHT DOZE " + onOff(lightDoze) + "  BATTERY SAVER " + onOff(saver)
                + "  LOW POWER STANDBY " + onOff(lowPowerStandby) + " (VISOR EXEMPT " + yn(lowPowerExempt) + ")"
                + "  BATTERY OPTIMIZATION OFF FOR VISOR " + yn(battOpt) + "  BUCKET " + bucket(bucket)
                + "  SCREEN " + onOff(interactive) + (sleptMs >= 0 ? "  CPU DEEP SLEEP " + since(sleptMs) : "");
    }

    /** The name of an ApplicationExitInfo reason code. */
    static String exitReason(int code) {
        switch (code) {
            case 0: return "UNKNOWN";
            case 1: return "EXIT SELF";
            case 2: return "KILLED BY A SIGNAL";
            case 3: return "LOW MEMORY";
            case 4: return "CRASH";
            case 5: return "NATIVE CRASH";
            case 6: return "NOT RESPONDING";
            case 7: return "FAILED TO START";
            case 8: return "PERMISSION CHANGE";
            case 9: return "TOO MANY RESOURCES";
            case 10: return "USER REQUESTED";
            case 11: return "USER STOPPED";
            case 12: return "DEPENDENCY DIED";
            case 13: return "OTHER";
            case 14: return "FROZEN AND KILLED (FREEZER)";
            case 15: return "PACKAGE STATE CHANGE";
            case 16: return "PACKAGE UPDATED";
            default: return "CODE " + code;
        }
    }

    /** The name of a process importance code (ActivityManager.RunningAppProcessInfo.IMPORTANCE_*). */
    static String importance(int code) {
        if (code <= 0) return "?";
        if (code <= 100) return "FOREGROUND";
        if (code <= 125) return "FOREGROUND SERVICE";
        if (code <= 200) return "VISIBLE";
        if (code <= 230) return "PERCEPTIBLE";
        if (code <= 325) return "SERVICE OR TOP SLEEPING";
        if (code <= 350) return "CANT SAVE STATE";
        if (code <= 400) return "CACHED";
        return "EMPTY";
    }

    /** What the last process of Deck died of, from the exit record Android keeps. description may be empty. */
    static String exitLine(int reason, int importance, long timestampWallMs, int offsetMs, String description) {
        String d = LinkLogRing.clean(description == null ? "" : description);
        if (d.length() > 60) d = d.substring(0, 60);
        return "PREVIOUS PROCESS ENDED " + stamp(timestampWallMs, offsetMs) + ": " + exitReason(reason) + ", IT WAS " + importance(importance)
                + (d.isEmpty() ? "" : ", " + d.toUpperCase(java.util.Locale.ROOT));
    }

    /** The screen as text: INTERACTIVE or not, and the display state name. */
    static String screen(boolean interactive, int displayState) {
        return (interactive ? "INTERACTIVE" : "NOT INTERACTIVE") + ", DISPLAY " + displayName(displayState);
    }

    static String displayName(int s) {
        switch (s) {
            case 1: return "OFF";
            case 2: return "ON";
            case 3: return "DOZE";
            case 4: return "DOZE SUSPEND";
            case 5: return "VR";
            case 6: return "ON SUSPEND";
            default: return "UNKNOWN";
        }
    }
}
