package com.nokoding.deck;

/**
 * 2.29: the decisions of LINK KEEP ALIVE, pure Java. LinkKeep (Android) asks these questions and does what they say, so the rules can
 * be tested on the JVM.
 *
 * What the setting holds while the receiver runs: a Wi-Fi lock, a partial wake lock that is bounded and renewed, and a quiet foreground
 * service. Each is safe to lose: the receiver keeps working without them, only the standby behaviour is weaker.
 */
final class LinkKeepPlan {
    private LinkKeepPlan() {}

    static final String P_KEEP = "linkKeep";
    static final boolean KEEP_DEFAULT = true;

    // what to do
    static final int A_RUN_SERVER = 1, A_STOP_SERVER = 2, A_HOLD_LOCKS = 4, A_DROP_LOCKS = 8, A_START_FGS = 16, A_STOP_FGS = 32;

    static final long WAKE_LOCK_MS = 10 * 60 * 1000L;      // the lock ends by itself after 10 minutes if nobody renews it
    static final long RENEW_AT_MS = 4 * 60 * 1000L;        // the watchdog renews it when less than this is left
    static final long WATCHDOG_MS = 60 * 1000L;
    static final long HEARTBEAT_MS = 15 * 60 * 1000L;
    static final long NET_DEBOUNCE_MS = 1500;
    static final long REANNOUNCE_DELAY_MS = 700;
    static final long SELF_CHECK_MS = 3 * 60 * 1000L;

    // Android constants repeated here so this class stays pure
    static final int WIFI_FULL_HIGH_PERF = 3, WIFI_FULL_LOW_LATENCY = 4;

    /**
     * What to do now. linkOn is the PHONE LINK setting, keepOn is LINK KEEP ALIVE, hasNet is the INTERNET permission (a public build
     * has none, so nothing runs), serverUp and locksHeld and fgsUp are what runs now.
     */
    static int plan(boolean linkOn, boolean keepOn, boolean hasNet, boolean serverUp, boolean locksHeld, boolean fgsUp) {
        int a = 0;
        boolean want = linkOn && hasNet;
        if (want && !serverUp) a |= A_RUN_SERVER;
        if (!want && serverUp) a |= A_STOP_SERVER;
        boolean keep = want && keepOn;
        if (keep && !locksHeld) a |= A_HOLD_LOCKS;
        if (!keep && locksHeld) a |= A_DROP_LOCKS;
        if (keep && !fgsUp) a |= A_START_FGS;
        if (!keep && fgsUp) a |= A_STOP_FGS;
        return a;
    }

    /**
     * The Wi-Fi lock mode. Android 10 added the low latency mode and Android 14 turned the old high performance mode into the same
     * thing, so API 29 and newer ask for low latency. API 28 only has high performance. Android documents that the low latency lock is
     * active only while the screen is on and the app is in front, so in standby it is a hint at best: the wake lock and the quiet
     * foreground service are what do the work there. The lock still helps the TV answer fast while someone is watching.
     */
    static int wifiMode(int sdk) { return sdk >= 29 ? WIFI_FULL_LOW_LATENCY : WIFI_FULL_HIGH_PERF; }

    /** The wake lock timeout to ask for now: the full time. */
    static long wakeLockMs() { return WAKE_LOCK_MS; }

    /** True when the wake lock should be renewed: it was never taken, or less than RENEW_AT_MS of it is left. */
    static boolean renewWakeLock(long nowMs, long acquiredAtMs) {
        if (acquiredAtMs <= 0) return true;
        return nowMs - acquiredAtMs >= WAKE_LOCK_MS - RENEW_AT_MS;
    }

    /** The wait before the next start try after this many failed starts in a row: 2, 5, 15, 30 and then 60 seconds. */
    static long backoffMs(int failures) {
        switch (Math.max(0, failures)) {
            case 0: return 2000;
            case 1: return 5000;
            case 2: return 15000;
            case 3: return 30000;
            default: return 60000;
        }
    }

    /** Milliseconds the CPU was in deep sleep between two checks: the clock that counts sleep minus the one that does not. */
    static long sleptMs(long elapsedDeltaMs, long uptimeDeltaMs) { return Math.max(0, elapsedDeltaMs - uptimeDeltaMs); }

    /** How late a watchdog tick was, or 0 when it was on time (a tick may be a little late, up to 50 percent). */
    static long lateByMs(long sinceLastTickMs, long periodMs) {
        long late = sinceLastTickMs - periodMs;
        return late > periodMs / 2 ? late : 0;
    }

    static boolean heartbeatDue(long nowMs, long lastMs) { return lastMs <= 0 || nowMs - lastMs >= HEARTBEAT_MS; }

    /** True when a network change should re announce the service: the address changed, or it came back. */
    static boolean reannounce(String oldAddr, String newAddr) {
        String o = oldAddr == null ? "" : oldAddr, n = newAddr == null ? "" : newAddr;
        return !n.isEmpty() && !n.equals(o);
    }

    /** The text of a network event for the log. */
    static String netLine(String what, String addr, String type) {
        String a = addr == null || addr.isEmpty() ? "NO ADDRESS" : addr;
        return what + "  " + (type == null || type.isEmpty() ? "?" : type) + "  " + a;
    }

    /** Why a plan did something, for the log. */
    static String planText(int a) {
        if (a == 0) return "NOTHING TO CHANGE";
        StringBuilder b = new StringBuilder();
        if ((a & A_RUN_SERVER) != 0) b.append("RUN RECEIVER, ");
        if ((a & A_STOP_SERVER) != 0) b.append("STOP RECEIVER, ");
        if ((a & A_HOLD_LOCKS) != 0) b.append("HOLD LOCKS, ");
        if ((a & A_DROP_LOCKS) != 0) b.append("DROP LOCKS, ");
        if ((a & A_START_FGS) != 0) b.append("START SERVICE, ");
        if ((a & A_STOP_FGS) != 0) b.append("STOP SERVICE, ");
        b.setLength(b.length() - 2);
        return b.toString();
    }
}
