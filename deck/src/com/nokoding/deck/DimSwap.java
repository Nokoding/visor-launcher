package com.nokoding.deck;

import java.util.ArrayList;

/**
 * 2.47: the windows of one dim layer, and the rule that keeps the screen from flashing: while the target is dimmer than
 * full there is never a moment without a drawn layer. To get back on top of a new menu or card window, the new layer is
 * added first and the old one is only taken away after the new one has drawn. Raises that arrive while a swap is still
 * waiting join into one more swap at its end. Pure Java, so the tests can run it against a fake window manager.
 */
final class DimSwap<H> {
    /** The window side of it. */
    interface Layers<H> {
        /** A new layer of this colour, on top of everything added before. Null when it could not be added. */
        H add(int argb);
        void set(H layer, int argb);
        void remove(H layer);
        /** Runs r once the layer's first frame is on the screen. Never runs it for a layer that cannot draw. */
        void whenDrawn(H layer, Runnable r);
    }

    private final Layers<H> w;
    /** The layer that has drawn (null before the first one), and the one that was added and has not drawn yet. */
    private H top, next;
    private boolean again;
    private int argb;
    private final ArrayList<Runnable> waiting = new ArrayList<>();

    DimSwap(Layers<H> w) { this.w = w; }

    static boolean clear(int argb) { return (argb >>> 24) == 0; }

    /** The colour of the layer. A colour with no alpha takes it away: the target is full brightness. */
    void color(int c) {
        argb = c;
        if (clear(c)) {
            drop();
            settled();
            return;
        }
        if (top == null && next == null) {
            add();
            return;
        }
        if (top != null) w.set(top, c);
        if (next != null) w.set(next, c);
    }

    /** A window was added above the layer: get above it without ever leaving the screen undimmed. */
    void raise() {
        if (top == null && next == null) return;
        if (next != null) {
            again = true;
            return;
        }
        add();
    }

    /** Runs r when the layer that is wanted now is on the screen, or at once when nothing is waited for. */
    void whenDrawn(Runnable r) {
        if (next == null) r.run(); else waiting.add(r);
    }

    /** Takes every layer away. Only for a surface that goes away. */
    void release() {
        argb = 0;
        drop();
        waiting.clear();
    }

    private void add() {
        final H layer = w.add(argb);
        if (layer == null) return;   // the old one, if any, stays
        next = layer;
        w.whenDrawn(layer, () -> drawn(layer));
    }

    private void drawn(H layer) {
        if (layer != next) return;   // taken away meanwhile
        H old = top;
        top = next;
        next = null;
        if (old != null) w.remove(old);
        if (again) {
            again = false;
            add();
        }
        if (next == null) settled();
    }

    private void drop() {
        again = false;
        H a = top, b = next;
        top = null;
        next = null;
        if (a != null) w.remove(a);
        if (b != null) w.remove(b);
    }

    private void settled() {
        if (waiting.isEmpty()) return;
        ArrayList<Runnable> run = new ArrayList<>(waiting);
        waiting.clear();
        for (Runnable r : run) r.run();
    }
}
