package com.nokoding.deck;

/**
 * 2.32: where a NOTE SCENE (the clock on the left, the cards on the right) comes from. The same drawing (NoteView) serves both:
 * OFF_SCREEN is the wake scene (the TV was asleep, the scene has its own background and sits in the overlay window), DREAM is the
 * scene inside the running screensaver (no background of its own, the screensaver shows through a scrim, and the window is the
 * dream's). Pure Java.
 */
final class SceneSource {
    private SceneSource() {}

    static final int NONE = 0, OFF_SCREEN = 1, DREAM = 2;
    static final String[] NAMES = {"NONE", "SCREEN OFF", "SCREENSAVER"};

    static String name(int src) { return src < 0 || src >= NAMES.length ? NAMES[0] : NAMES[src]; }

    /** True when the scene paints its own background (the wake scene). The screensaver scene lets the dream show through. */
    static boolean solid(int src) { return src == OFF_SCREEN; }

    /** True when the scene comes in with the wake rules (the screen wait and WAKE PANEL DELAY). The dream is already on screen. */
    static boolean waitsForPanel(int src) { return src == OFF_SCREEN; }
}
