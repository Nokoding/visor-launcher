package com.nokoding.deck;

/**
 * 2.50: the order of the Windows beacon's steps, pure Java. MiceBeacon does what it says and reports each answer.
 *
 * Android 14 only sends the vendor element while a peer search runs, and takes it off when that search stops. The TV must
 * never answer a computer without it: Windows then takes the TV for a plain Wi-Fi Direct screen, and connecting hangs.
 * 2.50 listened between searches, which did just that (the user's TV was listed, and no computer reached port 7250). So
 * since 2.50.2 it only searches. Android ends a search after two minutes. Deck looks every few seconds and starts the
 * next one, with everything set again. Nothing runs while a computer is streaming (PAUSE).
 *
 * 2.51: a computer may join the TV over Wi-Fi Direct instead. The search ends by itself then, and it must not start again
 * while the two are joining or joined: it would take the radio away from them. So one look at a stopped search is not
 * enough, and a group that is up holds everything.
 */
final class MiceBeaconPlan {
    static final long LOOK_MS = 2_000, AGAIN_MS = 2_000, RETRY_MS = 15_000, ARM_MS = 60_000;

    static final int SEARCHING = 0, STOPPED = 1, JOINED = 2;

    /** What to do. ARM sets the name, the sink info and the element. LOOK asks if the search still runs. QUIET stops it. */
    static final int NONE = 0, ARM = 1, SEARCH = 2, LOOK = 3, QUIET = 4;

    static final class Do {
        final int what;
        final long afterMs;
        /** Answers carry this back: one from before a PAUSE is dropped. */
        final int turn;
        Do(int what, long afterMs, int turn) { this.what = what; this.afterMs = afterMs; this.turn = turn; }
    }

    static final String REFUSED = "NO THE TV REFUSED THE WINDOWS BEACON (CODE ";

    private int turn;
    private boolean paused = true, stoppedOnce;
    private String said = "", status;
    private final java.util.HashSet<String> failed = new java.util.HashSet<>();
    private final java.util.ArrayList<String> lines = new java.util.ArrayList<>();

    private Do go(int what, long afterMs) { return new Do(what, afterMs, turn); }

    private static Do nothing() { return new Do(NONE, 0, -1); }

    private boolean stale(int t) { return paused || t != turn; }

    Do start() {
        paused = false;
        return go(ARM, 0);
    }

    Do pause() {
        paused = true;
        turn++;
        return go(QUIET, 0);
    }

    Do resume() {
        if (!paused) return nothing();
        paused = false;
        turn++;
        // what was ON before the pause is said again
        said = "";
        // a Wi-Fi Direct group that was just left needs a moment to come down
        return go(ARM, AGAIN_MS);
    }

    /** One failed step, told once. */
    private void step(String name, int code) {
        if (failed.add(name)) lines.add("failed " + name + " (code " + code + ")");
    }

    private void say(String s) {
        if (!s.equals(said)) {
            said = s;
            status = s;
        }
    }

    /** The name and the sink info do not stop anything: a failure is only written down. */
    void nameRefused(int code) { step("name", code); }

    void sinkRefused(int code) { step("sink info", code); }

    Do elementSet(int t) { return stale(t) ? nothing() : go(SEARCH, 0); }

    Do elementRefused(int t, int code) {
        if (stale(t)) return nothing();
        step("vendor element", code);
        say(REFUSED + code + ")");
        return go(ARM, ARM_MS);
    }

    Do searchStarted(int t) {
        if (stale(t)) return nothing();
        stoppedOnce = false;
        say("ON searching");
        return go(LOOK, LOOK_MS);
    }

    /**
     * The answer to LOOK: SEARCHING, STOPPED or JOINED. A search that stays stopped is started again, everything first:
     * Wi-Fi Direct may have restarted.
     */
    Do looked(int t, int found) {
        if (stale(t)) return nothing();
        if (found == STOPPED && stoppedOnce) {
            stoppedOnce = false;
            return go(ARM, 0);
        }
        stoppedOnce = found == STOPPED;
        return go(LOOK, LOOK_MS);
    }

    Do searchRefused(int t, int code) {
        if (stale(t)) return nothing();
        step("search", code);
        say("NO WI-FI DIRECT IS BUSY OR OFF (CODE " + code + ")");
        return go(ARM, RETRY_MS);
    }

    /** New lines for the receiver since the last call: failed steps, then the state when it changed. */
    java.util.List<String> take() {
        java.util.ArrayList<String> out = new java.util.ArrayList<>(lines);
        lines.clear();
        if (status != null) out.add(status);
        status = null;
        return out;
    }
}
