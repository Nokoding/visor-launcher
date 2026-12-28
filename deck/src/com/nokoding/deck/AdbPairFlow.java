package com.nokoding.deck;

import java.util.ArrayList;
import java.util.List;

/**
 * 2.28 ADB LAB, START PAIRING: the whole chain behind one button, as a state machine. Pure Java. The Android half
 * (AdbPairRunner) gives it an Env and calls tick() about every half second with the clock. The clock is a plain
 * number of milliseconds, so the tests run it with a fake one.
 *
 * The four steps, in order:
 * 1. OVERLAY SERVICE: if PsService runs, fine. If not and Deck holds WRITE_SECURE_SETTINGS, write the service entry
 *    (the GRANT MYSELF write) and wait a few seconds for it to come up. If Deck does not hold the permission, stop
 *    and show the one adb line. If the service is listed but never starts, stop and show the restricted settings line.
 * 2. AUTO READ: turn it on (with the keypad ready), so the dialog is read and the keypad shows itself.
 * 3. OPEN WIRELESS DEBUGGING: the AdbIntents chain. If nothing opens, the chain goes on and says where to go by hand.
 * 4. PAIR BY HAND: the one thing nobody can do for the user is to press "Pair device with pairing code". This step
 *    waits until the dialog is recognised, then says the keypad is up.
 *
 * Every step has a plain line. Nothing is faked: a step is DONE only when the Env said so.
 */
final class AdbPairFlow {
    interface Env {
        boolean serviceRunning();

        boolean holdsPermission();

        /** Writes Deck's overlay service entry. Returns null when it is listed now, else a short plain reason. */
        String grantService();

        /** Turns AUTO READ and the keypad on. False when the overlay service is not running. */
        boolean armAutoRead();

        /** Opens Wireless debugging or the nearest Settings page. Returns what opened, or null when nothing did. */
        String openWireless();

        /** AUTO READ recognised the pairing dialog. */
        boolean dialogSeen();

        boolean keypadShowing();
    }

    static final int SERVICE = 0, AUTO = 1, OPEN = 2, PAIR = 3, STEPS = 4;
    static final String[] STEP_NAMES = {"OVERLAY SERVICE", "AUTO READ", "OPEN WIRELESS DEBUGGING", "PRESS PAIR DEVICE WITH PAIRING CODE"};

    /** A step's state. MANUAL: it did not work by itself and the user does it by hand. */
    static final int PENDING = 0, WORKING = 1, DONE = 2, FAILED = 3, MANUAL = 4, SKIPPED = 5;
    static final String[] STATE_NAMES = {"WAITING", "WORKING", "DONE", "FAILED", "BY HAND", "SKIPPED"};

    /** The whole chain. */
    static final int IDLE = 0, WAIT_SERVICE = 1, WAIT_DIALOG = 2, FINISHED = 3, STOPPED = 4, TIMED_OUT = 5;
    static final String[] PHASE_NAMES = {"NOT STARTED", "STARTING THE OVERLAY SERVICE", "WAITING FOR YOU", "DONE", "STOPPED", "NO DIALOG SEEN"};

    static final long SERVICE_WAIT_MS = 6000, DIALOG_WAIT_MS = 3 * 60 * 1000L, REMIND_MS = 20000, POLL_MS = 500;

    static final String PAIR_INSTRUCTION = "NOW PRESS PAIR DEVICE WITH PAIRING CODE ON THE TV.";

    private final Env env;
    private final int[] state = new int[STEPS];
    private final String[] text = new String[STEPS];
    private final ArrayList<String> said = new ArrayList<>();
    private int phase = IDLE;
    private long deadline, dialogStart, lastRemind;
    private int changes;

    AdbPairFlow(Env env) {
        this.env = env;
        clear();
    }

    private void clear() {
        for (int i = 0; i < STEPS; i++) { state[i] = PENDING; text[i] = ""; }
        said.clear();
    }

    // ------------------------------------------------------------------ reading it

    int phase() { return phase; }

    int stepState(int i) { return state[i]; }

    String stepText(int i) { return text[i]; }

    /** The chain is still going: the user can be asked to wait, and tick has work. */
    boolean active() { return phase == WAIT_SERVICE || phase == WAIT_DIALOG; }

    /** Counts every change to a step or the phase, so a screen knows when to redraw. */
    int changes() { return changes; }

    String phaseText() { return PHASE_NAMES[phase]; }

    /** One line per step for the screen: "1 OVERLAY SERVICE: DONE. ALREADY ON". */
    List<String> lines() {
        ArrayList<String> out = new ArrayList<>();
        for (int i = 0; i < STEPS; i++) {
            String t = (i + 1) + " " + STEP_NAMES[i] + ": " + STATE_NAMES[state[i]];
            if (!text[i].isEmpty()) t += ". " + text[i];
            out.add(t);
        }
        return out;
    }

    /** What to tell the user on screen now (a toast), then forget it. Empty when there is nothing new. */
    List<String> drain() {
        ArrayList<String> out = new ArrayList<>(said);
        said.clear();
        return out;
    }

    // ------------------------------------------------------------------ running it

    /** Starts the chain from the top. Starting again while it runs starts over. */
    void start(long now) {
        clear();
        phase = WAIT_SERVICE;
        changes++;
        step1(now);
    }

    /** Stops the chain where it is. Steps already done keep their lines. */
    void cancel() {
        if (!active()) return;
        phase = STOPPED;
        for (int i = 0; i < STEPS; i++) {
            if (state[i] == WORKING) { state[i] = FAILED; text[i] = "CANCELLED"; }
            else if (state[i] == PENDING) { state[i] = SKIPPED; text[i] = "CANCELLED"; }
        }
        changes++;
    }

    private void set(int i, int st, String t) {
        state[i] = st;
        text[i] = t;
        changes++;
    }

    private void stop(int i, String reason) {
        set(i, FAILED, reason);
        phase = STOPPED;
        said.add("PAIRING STOPPED AT STEP " + (i + 1) + ". " + reason);
        for (int k = i + 1; k < STEPS; k++) { state[k] = SKIPPED; text[k] = "NOT RUN"; }
    }

    private void step1(long now) {
        if (env.serviceRunning()) { set(SERVICE, DONE, "ALREADY ON"); step2(now); return; }
        if (!env.holdsPermission()) {
            stop(SERVICE, "THE OVERLAY SERVICE IS OFF AND VISOR CANNOT SWITCH IT ON YET. RUN THIS ONCE FROM A PHONE OR COMPUTER: " + SelfGrant.GRANT_LINE);
            return;
        }
        String why = env.grantService();
        if (why != null) { stop(SERVICE, "VISOR COULD NOT SWITCH IT ON: " + why); return; }
        set(SERVICE, WORKING, "SWITCHED ON IN SETTINGS. WAITING FOR IT TO START");
        phase = WAIT_SERVICE;
        deadline = now + SERVICE_WAIT_MS;
    }

    private void step2(long now) {
        if (!env.armAutoRead()) { stop(AUTO, "THE OVERLAY SERVICE IS NOT RUNNING, SO IT CANNOT READ THE SCREEN"); return; }
        set(AUTO, DONE, "ON FOR 3 MINUTES, WITH THE KEYPAD READY");
        String opened = env.openWireless();
        if (opened != null) set(OPEN, DONE, "OPENED " + opened);
        else set(OPEN, MANUAL, "NOTHING OPENED BY ITSELF. GO TO " + AdbIntents.PATH);
        set(PAIR, WORKING, PAIR_INSTRUCTION + " THE KEYPAD SHOWS WHEN VISOR SEES THE DIALOG");
        phase = WAIT_DIALOG;
        lastRemind = now;
        dialogStart = now;
        said.add(opened != null ? "VISOR IS READY. " + PAIR_INSTRUCTION
                : "AUTO READ IS ON BUT NOTHING OPENED. GO TO " + AdbIntents.PATH);
    }

    /** Call about every POLL_MS. */
    void tick(long now) {
        if (phase == WAIT_SERVICE) {
            if (env.serviceRunning()) { set(SERVICE, DONE, "SWITCHED ON AND RUNNING"); step2(now); return; }
            if (now >= deadline) {
                stop(SERVICE, "IT IS LISTED BUT DID NOT START. ANDROID MAY BLOCK SIDELOADED APPS. RUN THIS ONCE FROM A PHONE OR COMPUTER: " + SelfGrant.RESTRICTED_LINE);
            }
            return;
        }
        if (phase == WAIT_DIALOG) {
            if (env.dialogSeen()) {
                boolean pad = env.keypadShowing();
                set(PAIR, DONE, pad ? "DIALOG SEEN. THE KEYPAD IS UP" : "DIALOG SEEN. PRESS MENU TO SHOW THE KEYPAD");
                phase = FINISHED;
                said.add(pad ? "VISOR SEES THE PAIRING DIALOG. TYPE THE CODE ON THE KEYPAD." : "VISOR SEES THE PAIRING DIALOG. PRESS MENU FOR THE KEYPAD.");
                return;
            }
            if (now - dialogStart >= DIALOG_WAIT_MS) {
                set(PAIR, FAILED, "NO PAIRING DIALOG SEEN IN 3 MINUTES. PRESS MENU FOR THE KEYPAD, OR PRESS START PAIRING AGAIN");
                phase = TIMED_OUT;
                said.add("NO PAIRING DIALOG SEEN. PRESS MENU FOR THE KEYPAD, OR START PAIRING AGAIN.");
                return;
            }
            if (now - lastRemind >= REMIND_MS) {
                lastRemind = now;
                said.add("STILL WAITING. " + PAIR_INSTRUCTION);
            }
        }
    }
}
