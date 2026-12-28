package com.nokoding.visorlink;

/**
 * 1.12 APP ICON: the choices and which launcher entry belongs to each. Pure Java. The first entry keeps the name .MainActivity,
 * the component a home screen shortcut from 1.11.1 points at.
 */
final class IconSet {
    private IconSet() {}

    static final String[] ALIASES = {"MainActivity", "IconRetro", "IconVisor", "IconSunset", "IconTvPhone"};
    static final String[] NAMES = {"CUT BOX", "RETRO SET", "VISOR", "SUNSET CUT", "TV AND PHONE"};
    static final int DEFAULT = 0;

    static int clamp(int i) { return i < 0 || i >= ALIASES.length ? DEFAULT : i; }

    /** The order of switching: the wanted one on first, then every other one off, so there is never no icon. {index, on} */
    static int[][] plan(int wanted) {
        int w = clamp(wanted);
        int[][] out = new int[ALIASES.length][];
        out[0] = new int[] {w, 1};
        int n = 1;
        for (int i = 0; i < ALIASES.length; i++) if (i != w) out[n++] = new int[] {i, 0};
        return out;
    }
}
