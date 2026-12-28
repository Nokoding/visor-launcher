package com.nokoding.deck;

/**
 * 2.28: the transition styles of the note scene, as pure Java. A style is how the scene appears on a wake, how it
 * leaves before the TV sleeps, and how it leaves when Back sends you to the system. Setup has one row (TRANSITION)
 * and one row for the leaving ones (TRANSITION OUT). RANDOM picks one of the five real styles for every single
 * transition and never the same one twice in a row. Reduce effects makes every style instant.
 */
final class TransitionStyle {
    private TransitionStyle() {}

    static final int FADE = 0, CRT = 1, TILES = 2, GLITCH = 3, MATRIX = 4, RANDOM = 5;
    static final int COUNT = 6, CONCRETE = 5;
    static final String[] NAMES = {"FADE", "CRT", "TILES", "GLITCH", "MATRIX", "RANDOM"};
    /** TRANSITION OUT: the first value follows the wake style, the others are the six styles. */
    static final String[] OUT_NAMES = {"SAME AS WAKE", "FADE", "CRT", "TILES", "GLITCH", "MATRIX", "RANDOM"};
    static final String PREF_IN = "transIn", PREF_OUT = "transOut";

    /** What a transition is for. WAKE: the scene appears from black. SLEEP: it leaves to black. LEAVE: it leaves to the system. */
    static final int WAKE = 0, SLEEP = 1, LEAVE = 2;
    /** 2.32: the scene comes in over the running screensaver. It reveals like a wake, and the surround stays clear (the screensaver is already there). Only TransitionRun uses it, the saved choices and the time table do not. */
    static final int HANDOFF = 3;

    static int clampIn(int v) { return v < 0 || v >= COUNT ? FADE : v; }

    static int clampOut(int v) { return v < 0 || v > COUNT ? 0 : v; }

    /** The style choice (FADE to RANDOM) for a kind from the two saved settings. */
    static int choiceFor(int kind, int inPref, int outPref) {
        int in = clampIn(inPref);
        if (kind == WAKE) return in;
        int out = clampOut(outPref);
        return out == 0 ? in : out - 1;
    }

    /** A random real style that is never {@code last}. last outside 0 to 4 means no history. r is any non negative number. */
    static int pick(int last, int r) {
        int n = last >= 0 && last < CONCRETE ? CONCRETE - 1 : CONCRETE;
        int k = Math.floorMod(r, n);
        if (n == CONCRETE) return k;
        return k >= last ? k + 1 : k;
    }

    /** The real style for one transition. Reduce effects always gives FADE (and durationMs gives 0). */
    static int resolve(int choice, boolean reduce, int last, int r) {
        if (reduce) return FADE;
        int c = clampIn(choice);
        return c == RANDOM ? pick(last, r) : c;
    }

    // [style][kind]
    private static final long[][] MS = {
            {700, 900, 450},     // FADE (the 2.23.1 times for wake and sleep)
            {700, 800, 700},     // CRT
            {850, 850, 800},     // TILES
            {650, 650, 600},     // GLITCH
            {1200, 1200, 1100},  // MATRIX
    };

    /** How long a transition runs. 0 with Reduce effects. */
    static long durationMs(int style, int kind, boolean reduce) {
        if (reduce || style < 0 || style >= CONCRETE || kind < WAKE || kind > LEAVE) return 0;
        return MS[style][kind];
    }

    /** True when the kind ends with the scene gone to black (the surround is black), false when the system shows through. */
    static boolean toBlack(int kind) { return kind == WAKE || kind == SLEEP; }

    /** Remembers the last pick so RANDOM never repeats. One per process. */
    static final class Picker {
        int last = -1;
        private final java.util.Random rnd = new java.util.Random();

        /** The real style for the next transition of a choice. */
        int next(int choice, boolean reduce) {
            int s = resolve(choice, reduce, last, rnd.nextInt(1 << 20));
            if (!reduce) last = s;
            return s;
        }

        long seed() { return rnd.nextLong(); }
    }

    static final Picker PICKER = new Picker();
}
