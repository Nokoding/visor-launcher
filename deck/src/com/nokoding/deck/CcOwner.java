package com.nokoding.deck;

/**
 * 2.47: the one owner of the control center. Deck has two places it can be drawn, its own window (service off) and the
 * PS menu service's overlay window (service on), and both ask here before they open or close one, so there is never
 * more than one in the process. A press of a key is known by its down time: repeats of a hold, and the same press
 * seen by both the key filter and Deck's window, count once. Pure Java. Main thread.
 */
final class CcOwner {
    static final CcOwner NOW = new CcOwner();

    /** OPEN asks for it (a list shortcut). TOGGLE is the PS button or a held menu key: a fresh one closes an open one. */
    static final int OPEN = 0, TOGGLE = 1;
    static final int NOTHING = 0, OPEN_OVERLAY = 1, OPEN_WINDOW = 2, CLOSE_OVERLAY = 3, CLOSE_WINDOW = 4;

    private long lastPress;

    /**
     * @param press     the key's down time, 0 when it was no key (a touch button, a remap action)
     * @param service   the PS menu service is on, so a new one is its overlay
     * @param window    the one in Deck's window is open
     * @param windowOut it is still closing
     * @param overlay   the service's is open
     * @param overlayOut it is still closing
     */
    int request(int kind, long press, boolean service, boolean window, boolean windowOut, boolean overlay, boolean overlayOut) {
        if (press != 0) {
            if (press == lastPress) return NOTHING;
            lastPress = press;
        }
        if (overlay) return overlayOut || kind != TOGGLE ? NOTHING : CLOSE_OVERLAY;
        if (window) return kind == TOGGLE ? CLOSE_WINDOW : NOTHING;
        if (windowOut || overlayOut) return NOTHING;
        return service ? OPEN_OVERLAY : OPEN_WINDOW;
    }
}
