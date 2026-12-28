package com.nokoding.deck;

/**
 * 2.47: which surface carries the dim: the overlay service's window, or a layer inside Deck's own window while that
 * service is off. A hand over draws the new layer before the old one is taken away. Deck's layer stays on its window
 * after Deck leaves the front, because the window is still on the screen while the next app comes in. Pure Java.
 */
final class DimRoute<S extends DimRoute.Sink> {
    interface Sink {
        /** Sets the layer colour. No alpha means nothing to draw: the layer can be taken away. */
        void color(int argb);
        /** Runs r once the colour set last is on the screen. */
        void whenDrawn(Runnable r);
        /** Takes the layer and the bar away. */
        void release();
    }

    private S svc, deck, shown;

    S service() { return svc; }

    /** The surface a change goes to, or null. */
    S surface() { return svc != null ? svc : deck; }

    void attachService(S s, int argb) {
        svc = s;
        show(argb);
    }

    void detachService(S s, int argb) {
        if (svc != s) return;
        svc = null;
        if (deck != null) {
            show(argb);
        } else {
            s.release();   // nothing to hand it to: Android removes the service's windows anyway
            if (shown == s) shown = null;
        }
    }

    void attachDeck(S s, int argb) {
        deck = s;
        show(argb);
    }

    /**
     * Deck left the front. Nothing is taken away: with the service on, Deck's window carries no layer (a hand over
     * that still waits takes it away itself), and with the service off the layer has to stay while the window shows.
     */
    void detachDeck(S s) {
        if (deck == s) deck = null;
    }

    /** Deck's window is destroyed: forget it. */
    void forgetDeck(S s) {
        if (deck == s) deck = null;
        if (shown == s) shown = null;
    }

    /** A new colour, from a fade frame or a push. */
    void color(int argb) {
        S s = surface();
        if (s == null) return;
        if (shown != s) show(argb); else s.color(argb);
    }

    /** The layer this surface should show now, handed over from the one that showed before. */
    void show(int argb) {
        final S to = surface();
        if (to == null) return;   // a layer that is still on a window stays where it is
        final S old = shown;
        shown = to;
        to.color(argb);
        if (old != null && old != to) to.whenDrawn(() -> {
            if (shown != old) old.release();
        });
    }
}
