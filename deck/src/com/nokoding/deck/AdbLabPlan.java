package com.nokoding.deck;

/**
 * 2.47 ADB LAB: what the short screen says and what its two buttons do. CONNECT pairs or reconnects, whichever is
 * needed. SETUP MYSELF also does what GRANT MYSELF did. Pure Java.
 */
final class AdbLabPlan {
    private AdbLabPlan() {}

    // ---- CONNECT
    static final int ALREADY = 0, BUSY = 1, USE_PORT = 2, RECONNECT = 3, PAIR = 4, NO_CLIENT = 5;

    /** A port read off the screen is newer than the saved one, so it goes first. Both need a key from an earlier pairing. */
    static int connect(boolean client, boolean connected, boolean busy, boolean hasKey, boolean paired, boolean portRead) {
        if (!client) return NO_CLIENT;
        if (connected) return ALREADY;
        if (busy) return BUSY;
        if (hasKey && portRead) return USE_PORT;
        return paired ? RECONNECT : PAIR;
    }

    // ---- STATUS
    static final String PAIRING_SERVICE = "PAIRING: STARTING THE OVERLAY SERVICE",
            PAIRING_PRESS = "NOW PRESS PAIR DEVICE WITH PAIRING CODE ON THE TV",
            PAIRING_WORK = "PAIRING AND CONNECTING", CONNECTING = "CONNECTING",
            OFF = "NOT CONNECTED. TURN ON WIRELESS DEBUGGING, THEN PRESS CONNECT",
            NEVER = "NOT PAIRED YET. PRESS CONNECT";

    /** One line: connected, or the next step. */
    static String status(boolean client, boolean connected, String where, int flowPhase, boolean tailActive, boolean connecting, boolean paired) {
        if (!client) return AdbResult.NEEDS_CLIENT;
        if (connected) return "CONNECTED TO " + where;
        if (flowPhase == AdbPairFlow.WAIT_SERVICE) return PAIRING_SERVICE;
        if (flowPhase == AdbPairFlow.WAIT_DIALOG) return PAIRING_PRESS;
        if (tailActive) return PAIRING_WORK;
        if (connecting) return CONNECTING;
        return paired ? OFF : NEVER;
    }

    // ---- SETUP MYSELF
    static final int RUN_LIST = 0, GRANT_ONLY = 1, NEED_CONNECT = 2, RUNNING = 3;

    /** With adb: the setup lines, then Deck's own two entries. Without it, the entries alone when Deck may write them. */
    static int setup(boolean client, boolean connected, boolean holdsSecure, boolean running) {
        if (running) return RUNNING;
        if (client && connected) return RUN_LIST;
        return holdsSecure ? GRANT_ONLY : NEED_CONNECT;
    }
}
