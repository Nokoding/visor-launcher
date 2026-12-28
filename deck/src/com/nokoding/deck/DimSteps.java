package com.nokoding.deck;

/**
 * 2.31 brightness steps. Pure Java. Eyes see dark levels more finely than bright ones, so the step is 5 percent
 * from 30 up, 3 percent between 15 and 29 and 2 percent under that. A step never leaves the floor to 100 range, and
 * going up then down comes back to where it started within one step.
 */
final class DimSteps {
    private DimSteps() {}

    /** The size of one step when moving away from level l. */
    static int stepAt(int l) { return l >= 30 ? 5 : (l >= 15 ? 3 : 2); }

    /** The level one step up or down, held between the floor and 100. dir 0 gives the same level. */
    static int next(int level, int dir, int floor) {
        int f = DimMath.floor(floor);
        int l = DimMath.clampLevel(level, f);
        if (dir > 0) {
            if (l >= DimMath.LEVEL_MAX) return DimMath.LEVEL_MAX;
            int n = l + stepAt(l);
            if (l < 30 && n > 30) n = 30;   // land on 30 so the 5 percent grid starts clean
            return n > DimMath.LEVEL_MAX ? DimMath.LEVEL_MAX : n;
        }
        if (dir < 0) {
            if (l <= f) return f;
            int n = l > 30 ? l - 5 : l - stepAt(l - 1);
            if (l > 30 && n < 30) n = 30;
            return n < f ? f : n;
        }
        return l;
    }

    /** The level after several steps (a spin can report more than one). Stops at the ends. */
    static int move(int level, int steps, int floor) {
        int l = level;
        int dir = steps > 0 ? 1 : -1;
        for (int i = 0, n = Math.min(Math.abs(steps), 20); i < n; i++) l = next(l, dir, floor);
        return steps == 0 ? DimMath.clampLevel(level, floor) : l;
    }

    /** The slider in Setup and the control center moves in plain 5 percent steps. */
    static int slider(int level, int dir, int floor) {
        int f = DimMath.floor(floor);
        int l = DimMath.clampLevel(level + 5 * (dir > 0 ? 1 : (dir < 0 ? -1 : 0)), f);
        return l;
    }
}
