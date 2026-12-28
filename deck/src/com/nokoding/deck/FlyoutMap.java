package com.nokoding.deck;

/** 2.37: what each direction of the notification flyout does, chosen in Setup. Pure Java. */
final class FlyoutMap {
    private FlyoutMap() {}

    static final int OPEN = 0, DISMISS = 1, MUTE = 2, MENU = 3, NOTHING = 4;
    static final String[] NAMES = {"OPEN APP", "DISMISS", "MUTE 1 H", "APP MENU", "NOTHING"};
    private static final int[] GATE = {NoteGate.OPEN, NoteGate.DISMISS, NoteGate.MUTE, NoteGate.MENU, NoteGate.PASS};
    /** Pref keys and Setup row names, by direction (NoteFlyout.UP to RIGHT). */
    static final String[] KEYS = {"", "flyUp", "flyDown", "flyLeft", "flyRight"};
    static final String[] ROWS = {"", "FLYOUT UP", "FLYOUT DOWN", "FLYOUT LEFT", "FLYOUT RIGHT"};

    private static boolean dirOk(int dir) { return dir >= NoteFlyout.UP && dir <= NoteFlyout.RIGHT; }

    /** UP opens, DOWN dismisses, LEFT mutes, RIGHT shows the app menu, as before 2.37. */
    static int def(int dir) { return dirOk(dir) ? dir - NoteFlyout.UP : NOTHING; }

    /** The saved choice of a direction, or its default when it is not one of them. */
    static int choice(int dir, int saved) { return saved >= OPEN && saved <= NOTHING && dirOk(dir) ? saved : def(dir); }

    static String name(int choice) { return choice >= OPEN && choice <= NOTHING ? NAMES[choice] : ""; }

    /** The NoteGate action of a choice (PASS for NOTHING). */
    static int action(int choice) { return choice >= OPEN && choice <= NOTHING ? GATE[choice] : NoteGate.PASS; }
}
