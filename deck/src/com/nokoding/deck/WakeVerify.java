package com.nokoding.deck;

/**
 * 2.29: the decisions of a wake that checks itself, pure Java. A wake request asks Android to turn the screen on. After CHECK_MS
 * the runner (WakeVerifyRun) reads the screen state and asks next(): done, try again with the stronger path, or give up and say so.
 * The first try is the one that worked before 2.29 (a SCREEN_BRIGHT wake lock that causes a wake up). The stronger try uses a
 * fresh FULL wake lock and also asks the overlay window to carry FLAG_TURN_SCREEN_ON for a moment.
 */
final class WakeVerify {
    private WakeVerify() {}

    static final long CHECK_MS = 1500;
    static final int MAX_ATTEMPTS = 2;
    static final int PATH_NORMAL = 1, PATH_STRONG = 2;
    static final int DONE_OK = 0, RETRY = 1, GIVE_UP = 2;
    /** android.view.Display.STATE_OFF, repeated here so this class stays pure. */
    static final int DISPLAY_OFF = 1;

    /** The box counts as awake when it is interactive and the display is not off. An unknown display state does not count against it. */
    static boolean awake(boolean interactive, int displayState) {
        return interactive && displayState != DISPLAY_OFF;
    }

    /** attempt is the number of the try that was just checked (1 or 2). */
    static int next(int attempt, boolean awakeNow) {
        if (awakeNow) return DONE_OK;
        return attempt < MAX_ATTEMPTS ? RETRY : GIVE_UP;
    }

    static int pathFor(int attempt) { return attempt <= 1 ? PATH_NORMAL : PATH_STRONG; }

    static String pathName(int path) { return path == PATH_STRONG ? "STRONG PATH" : "NORMAL PATH"; }

    /** The line for the log and for the screen once the wake is settled. tookMs counts from the request to the last check. */
    static String outcome(boolean wasAwake, int attempts, boolean awakeNow, long tookMs) {
        if (wasAwake) return "THE SCREEN WAS ALREADY ON, NOTHING TO WAKE";
        if (awakeNow && attempts <= 1) return "WOKE ON THE FIRST TRY AFTER " + tookMs + " MS";
        if (awakeNow) return "WOKE ONLY ON THE SECOND TRY (STRONG PATH) AFTER " + tookMs + " MS";
        return "DID NOT WAKE AFTER " + attempts + " TRIES AND " + tookMs + " MS";
    }

    /** True when a failed wake should say what to check first. */
    static String advice(String appop, boolean lowPowerStandby) {
        if (appop != null && !appop.equals("ALLOW")) return "THE TURN_SCREEN_ON APPOP IS " + appop + ". RUN: adb shell appops set com.nokoding.deck TURN_SCREEN_ON allow";
        if (lowPowerStandby) return "LOW POWER STANDBY IS ON. ANDROID MAY DISABLE WAKE LOCKS FOR APPS IN THE BACKGROUND, SEE docs/link-keepalive.md";
        return "THE APPOP IS FINE. SEE docs/link-keepalive.md FOR THE POWER STATE CHECKS";
    }

    /** The name of an AppOps mode (0 allowed, 1 ignored, 2 errored, 3 default, 4 foreground). */
    static String modeName(int mode) {
        switch (mode) {
            case 0: return "ALLOW";
            case 1: return "IGNORE";
            case 2: return "DENY";
            case 3: return "DEFAULT";
            case 4: return "FOREGROUND";
            default: return "UNKNOWN";
        }
    }
}
