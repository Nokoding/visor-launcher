package com.nokoding.deck;

import java.util.ArrayList;
import java.util.List;

/**
 * 2.30 START PAIRING, the second half. AdbPairFlow (2.28) ends when AUTO READ has seen the pairing dialog. When a real
 * adb client is plugged in, this tail takes over and reports two more steps on the same screen, in the same style:
 * 5 PAIR WITH THE TV (the client pairs with the port and code AUTO READ read or the keypad was given) and 6 CONNECT TO
 * THE TV (the client connects to the connect port read off the Wireless debugging page). Pure Java. The Android half
 * (AdbPairRunner) ticks it and gives it an Env that reads the lab's pair and connect state, so the tests run it with
 * a fake clock and a fake lab. Nothing is faked: a step is DONE only when the client's answer said OK.
 */
final class AdbPairTail {
    interface Env {
        /** A real client is plugged in. Without one the tail stays off and the chain ends where 2.28 ended. */
        boolean clientReady();

        /** The lab's pair call: NONE, RUNNING, OK or FAILED. */
        int pairState();

        String pairText();

        /** The lab's connect call, same states. */
        int connectState();

        String connectText();

        /** A connect port is known (read off the Wireless debugging page, or saved). */
        boolean connectPortKnown();

        /** Starts the connect call with the known port. Called at most once per wait. */
        void startConnect();
    }

    static final int NONE = 0, RUNNING = 1, OK = 2, FAILED = 3;

    static final int PAIR = 0, CONNECT = 1, STEPS = 2;
    static final String[] STEP_NAMES = {"PAIR WITH THE TV", "CONNECT TO THE TV"};

    /** A step's state, the same names as AdbPairFlow's. */
    static final int PENDING = 0, WORKING = 1, DONE = 2, STEP_FAILED = 3, MANUAL = 4, SKIPPED = 5;
    static final String[] STATE_NAMES = AdbPairFlow.STATE_NAMES;

    /** The tail. */
    static final int OFF = 0, WAIT_PAIR = 1, WAIT_CONNECT = 2, FINISHED = 3, STOPPED = 4, TIMED_OUT = 5;
    static final String[] PHASE_NAMES = {"NOT STARTED", "WAITING FOR THE PORT AND CODE", "WAITING FOR THE CONNECT PORT", "PAIRED AND CONNECTED", "STOPPED", "NO PORT OR CODE"};

    static final long PAIR_WAIT_MS = 3 * 60 * 1000L, CONNECT_WAIT_MS = 90 * 1000L, POLL_MS = 500;

    private final Env env;
    private final int[] state = new int[STEPS];
    private final String[] text = new String[STEPS];
    private final ArrayList<String> said = new ArrayList<>();
    private int phase = OFF, changes;
    private long since;
    private boolean connectStarted;

    AdbPairTail(Env env) {
        this.env = env;
        clear();
    }

    private void clear() {
        for (int i = 0; i < STEPS; i++) { state[i] = PENDING; text[i] = ""; }
        said.clear();
        connectStarted = false;
    }

    int phase() { return phase; }

    int stepState(int i) { return state[i]; }

    String stepText(int i) { return text[i]; }

    boolean active() { return phase == WAIT_PAIR || phase == WAIT_CONNECT; }

    /** The tail has something to show: it started and was not reset. */
    boolean shown() { return phase != OFF; }

    int changes() { return changes; }

    String phaseText() { return PHASE_NAMES[phase]; }

    /** Lines numbered 5 and 6, like AdbPairFlow's. Empty until the tail starts. */
    List<String> lines() {
        ArrayList<String> out = new ArrayList<>();
        if (phase == OFF) return out;
        for (int i = 0; i < STEPS; i++) {
            String t = (AdbPairFlow.STEPS + i + 1) + " " + STEP_NAMES[i] + ": " + STATE_NAMES[state[i]];
            if (!text[i].isEmpty()) t += ". " + text[i];
            out.add(t);
        }
        return out;
    }

    List<String> drain() {
        ArrayList<String> out = new ArrayList<>(said);
        said.clear();
        return out;
    }

    /** Back to the start. START PAIRING calls this when it starts over. */
    void reset() {
        clear();
        phase = OFF;
        changes++;
    }

    /** Stops the tail where it is. */
    void cancel() {
        if (!active()) return;
        phase = STOPPED;
        for (int i = 0; i < STEPS; i++) {
            if (state[i] == WORKING) { state[i] = STEP_FAILED; text[i] = "CANCELLED"; }
            else if (state[i] == PENDING) { state[i] = SKIPPED; text[i] = "CANCELLED"; }
        }
        changes++;
    }

    private void set(int i, int st, String t) {
        state[i] = st;
        text[i] = t;
        changes++;
    }

    /** The dialog was seen. Starts the tail when a client is plugged in, and returns whether it did. */
    boolean begin(long now) {
        clear();
        if (!env.clientReady()) { phase = OFF; return false; }
        phase = WAIT_PAIR;
        since = now;
        set(PAIR, WORKING, "WAITING FOR THE PORT AND THE CODE. AUTO READ OR THE KEYPAD GIVES THEM");
        changes++;
        return true;
    }

    private void stop(int i, String reason) {
        set(i, STEP_FAILED, reason);
        phase = STOPPED;
        said.add("PAIRING STOPPED AT STEP " + (AdbPairFlow.STEPS + i + 1) + ". " + reason);
        for (int k = i + 1; k < STEPS; k++) { state[k] = SKIPPED; text[k] = "NOT RUN"; }
        changes++;
    }

    /** Call about every POLL_MS while active(). */
    void tick(long now) {
        if (phase == WAIT_PAIR) {
            int ps = env.pairState();
            if (ps == RUNNING) {
                if (state[PAIR] != WORKING || !text[PAIR].startsWith("PAIRING")) set(PAIR, WORKING, "PAIRING WITH THE TV NOW");
                return;
            }
            if (ps == OK) {
                set(PAIR, DONE, clipText(env.pairText(), "PAIRED"));
                set(CONNECT, WORKING, "WAITING FOR THE CONNECT PORT. IT IS ON THE MAIN WIRELESS DEBUGGING SCREEN");
                phase = WAIT_CONNECT;
                since = now;
                said.add("PAIRED. NOW CONNECTING.");
                return;
            }
            if (ps == FAILED) {
                stop(PAIR, clipText(env.pairText(), "THE CLIENT SAID NO") + ". THE CODE CHANGES EACH TIME. PRESS START PAIRING AGAIN");
                return;
            }
            if (now - since >= PAIR_WAIT_MS) {
                set(PAIR, STEP_FAILED, "NO PORT AND CODE IN 3 MINUTES. USE THE KEYPAD (MENU) OR PRESS START PAIRING AGAIN");
                phase = TIMED_OUT;
                said.add("NO PORT AND CODE WERE GIVEN. PRESS MENU FOR THE KEYPAD, OR START PAIRING AGAIN.");
            }
            return;
        }
        if (phase == WAIT_CONNECT) {
            int cs = env.connectState();
            if (cs == NONE && !connectStarted && env.connectPortKnown()) {
                connectStarted = true;
                env.startConnect();
                set(CONNECT, WORKING, "CONNECTING NOW");
                return;
            }
            if (cs == RUNNING) {
                if (!text[CONNECT].startsWith("CONNECTING")) set(CONNECT, WORKING, "CONNECTING NOW");
                return;
            }
            if (cs == OK) {
                set(CONNECT, DONE, clipText(env.connectText(), "CONNECTED"));
                phase = FINISHED;
                said.add("VISOR IS CONNECTED TO THE TV'S ADB. SETUP MYSELF IS READY.");
                return;
            }
            if (cs == FAILED) {
                stop(CONNECT, clipText(env.connectText(), "THE CLIENT SAID NO"));
                return;
            }
            if (now - since >= CONNECT_WAIT_MS) {
                set(CONNECT, MANUAL, "NO CONNECT PORT SEEN. OPEN THE MAIN WIRELESS DEBUGGING SCREEN, THEN USE CONNECT IN THE LAB");
                phase = TIMED_OUT;
                said.add("PAIRED, BUT NO CONNECT PORT WAS SEEN. OPEN THE MAIN WIRELESS DEBUGGING SCREEN, THEN PRESS CONNECT IN THE LAB.");
            }
        }
    }

    private static String clipText(String t, String fallback) {
        String s = t == null ? "" : t.trim();
        if (s.isEmpty()) return fallback;
        if (s.startsWith("OK: ")) s = s.substring(4);
        else if (s.startsWith("FAILED: ")) s = s.substring(8);
        return s.length() > 110 ? s.substring(0, 110) + "..." : s;
    }
}
