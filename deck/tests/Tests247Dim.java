package com.nokoding.deck;

import java.util.ArrayList;
import java.util.List;

/** 2.47 section 1: a fake window manager. At every step of every path the screen keeps at least one drawn dim layer. */
final class Tests247Dim {
    private Tests247Dim() {}

    private static void check(boolean ok, String name) { LogicTests.check(ok, name); }

    static final int DIM = 0x99000000, DIMMER = 0xCC000000;

    /** One window of the fake screen. */
    private static final class Win {
        final String owner;
        int argb;
        boolean drawn;
        final List<Runnable> onDraw = new ArrayList<>();
        Win(String owner, int argb) { this.owner = owner; this.argb = argb; }
    }

    /** The screen: the windows in the order they were added, and the lowest number of drawn layers seen. */
    private static final class Screen {
        final List<Win> wins = new ArrayList<>();
        int lowest = 99;
        boolean watching;

        void seen() {
            if (!watching) return;
            int n = 0;
            for (Win w : wins) if (w.drawn && (w.argb >>> 24) != 0) n++;
            lowest = Math.min(lowest, n);
        }

        /** One frame: every window that has not drawn draws, then the callbacks run. */
        void frame() {
            List<Runnable> run = new ArrayList<>();
            for (Win w : new ArrayList<>(wins)) {
                if (!w.drawn) { w.drawn = true; seen(); }
                run.addAll(w.onDraw);
                w.onDraw.clear();
            }
            for (Runnable r : run) r.run();
        }

        void settle() { for (int i = 0; i < 6; i++) frame(); }
    }

    private static DimSwap.Layers<Win> layers(final Screen s, final String owner, final int[] adds) {
        return new DimSwap.Layers<Win>() {
            @Override public Win add(int argb) {
                Win w = new Win(owner, argb);
                s.wins.add(w);
                adds[0]++;
                s.seen();
                return w;
            }
            @Override public void set(Win w, int argb) { w.argb = argb; s.seen(); }
            @Override public void remove(Win w) { s.wins.remove(w); s.seen(); }
            @Override public void whenDrawn(Win w, Runnable r) { w.onDraw.add(r); }
        };
    }

    private static final class Sink implements DimRoute.Sink {
        final DimSwap<Win> swap;
        final int[] adds = new int[1];
        Sink(Screen s, String owner) { swap = new DimSwap<>(layers(s, owner, adds)); }
        @Override public void color(int argb) { swap.color(argb); }
        @Override public void whenDrawn(Runnable r) { swap.whenDrawn(r); }
        @Override public void release() { swap.release(); }
    }

    static void run() {
        theOldWay();
        raises();
        handOvers();
    }

    /** The 2.46 raise took the window off and added a new one: the fake screen sees the gap. */
    private static void theOldWay() {
        LogicTests.section("2.47 the flash, reproduced");
        Screen s = new Screen();
        int[] adds = new int[1];
        DimSwap.Layers<Win> l = layers(s, "svc", adds);
        Win first = l.add(DIM);
        s.frame();
        s.watching = true;
        s.seen();
        l.remove(first);
        l.add(DIM);
        s.settle();
        check(s.lowest == 0, "2.46's remove then add leaves a moment with no drawn layer: the bright flash");
    }

    private static void raises() {
        LogicTests.section("2.47 a raise never leaves the screen undimmed");
        Screen s = new Screen();
        Sink k = new Sink(s, "svc");
        k.color(DIM);
        s.settle();
        s.watching = true;
        s.seen();
        s.wins.add(new Win("card", 0));
        k.swap.raise();
        check(s.wins.size() == 3 && s.wins.get(2).owner.equals("svc") && !s.wins.get(2).drawn, "the new layer goes on top first, over the card");
        check(s.wins.get(0).owner.equals("svc") && s.wins.get(0).drawn, "the old one stays until the new one has drawn");
        s.settle();
        check(s.wins.size() == 2 && s.wins.get(1).owner.equals("svc") && s.lowest >= 1, "then the old one goes, never zero drawn");

        int before = k.adds[0];
        for (int i = 0; i < 20; i++) k.swap.raise();
        check(k.adds[0] == before + 1, "twenty raises in a row add one window while it has not drawn");
        s.settle();
        check(k.adds[0] == before + 2 && count(s, "svc") == 1 && s.lowest >= 1, "and join into one more swap afterwards");

        k.swap.raise();
        k.color(DIMMER);
        check(s.wins.get(s.wins.size() - 1).argb == DIMMER && s.wins.get(s.wins.size() - 2).argb == DIMMER, "a fade frame during a swap colours both layers");
        s.settle();
        k.swap.raise();
        k.color(0);
        check(count(s, "svc") == 0, "full brightness takes every layer away, a waiting one too");
        s.settle();
        k.swap.raise();
        check(count(s, "svc") == 0, "a raise at full brightness adds nothing");

        // a raise before the first layer has drawn, and a window that never draws
        Screen s2 = new Screen();
        Sink k2 = new Sink(s2, "svc");
        k2.color(DIM);
        k2.swap.raise();
        s2.settle();
        check(count(s2, "svc") == 1, "a raise right after the first layer ends with one layer");
        s2.watching = true;
        s2.seen();
        k2.swap.raise();
        k2.swap.raise();
        check(count(s2, "svc") == 2 && s2.lowest >= 1, "while the new layer cannot draw (screen off), the old one stays");

        final Screen s3 = new Screen();
        final boolean[] fail = {false};
        final DimSwap.Layers<Win> real = layers(s3, "svc", new int[1]);
        DimSwap<Win> f = new DimSwap<>(new DimSwap.Layers<Win>() {
            @Override public Win add(int argb) { return fail[0] ? null : real.add(argb); }
            @Override public void set(Win w, int argb) { real.set(w, argb); }
            @Override public void remove(Win w) { real.remove(w); }
            @Override public void whenDrawn(Win w, Runnable r) { real.whenDrawn(w, r); }
        });
        f.color(DIM);
        s3.settle();
        s3.watching = true;
        s3.seen();
        fail[0] = true;
        f.raise();
        s3.settle();
        check(count(s3, "svc") == 1 && s3.lowest == 1, "if Android refuses the new window, the old layer stays");
    }

    private static void handOvers() {
        LogicTests.section("2.47 hand overs between Visor's layer and the service's");
        Screen s = new Screen();
        Sink deck = new Sink(s, "deck"), svc = new Sink(s, "svc");
        DimRoute<Sink> r = new DimRoute<>();
        r.attachDeck(deck, DIM);
        s.settle();
        s.watching = true;
        s.seen();
        r.attachService(svc, DIM);
        check(count(s, "deck") == 1 && count(s, "svc") == 1, "the service connects: its layer is added, Visor's stays until it drew");
        s.settle();
        check(count(s, "deck") == 0 && count(s, "svc") == 1 && s.lowest >= 1, "then Visor's goes");

        r.detachDeck(deck);
        check(count(s, "svc") == 1, "Visor leaves the front for Android Settings: the service's layer is not touched");
        r.attachDeck(deck, DIM);
        s.settle();
        check(count(s, "svc") == 1 && count(s, "deck") == 0 && s.lowest >= 1, "Visor comes back: still one layer");

        r.detachService(svc, DIM);
        check(count(s, "svc") == 1 && count(s, "deck") == 1, "the service goes while Visor shows: Visor's layer is added first");
        s.settle();
        check(count(s, "svc") == 0 && count(s, "deck") == 1 && s.lowest >= 1, "then the service's goes");

        r.detachDeck(deck);
        check(count(s, "deck") == 1 && s.lowest >= 1, "service off, Visor leaves: the layer stays on Visor's window while it can still be seen");
        r.color(DIMMER);
        check(count(s, "deck") == 1, "a change with no surface leaves it as it is");

        // the service connects while Deck is in the back
        r.attachService(svc, DIM);
        s.settle();
        check(count(s, "svc") == 1 && count(s, "deck") == 0 && s.lowest >= 1, "a service that connects later takes over from the kept layer");

        // Deck leaves in the middle of a hand over
        r.attachDeck(deck, DIM);
        Sink second = new Sink(s, "svc2");
        r.attachService(second, DIM);
        r.detachDeck(deck);
        check(count(s, "svc") == 1 && count(s, "svc2") == 1, "a rebound service: the old window stays until the new one drew");
        s.settle();
        check(count(s, "svc") == 0 && count(s, "svc2") == 1 && s.lowest >= 1, "a rebind ends with one layer and no gap");

        // full brightness during a hand over lets both go
        r.attachDeck(deck, DIM);
        r.detachService(second, DIM);
        r.color(0);
        check(count(s, "svc2") == 0 && count(s, "deck") == 0, "full brightness during a hand over leaves nothing behind");

        Screen s2 = new Screen();
        Sink only = new Sink(s2, "svc");
        DimRoute<Sink> r2 = new DimRoute<>();
        r2.attachService(only, DIM);
        s2.settle();
        r2.detachService(only, DIM);
        check(count(s2, "svc") == 0, "no Visor window: the service's layer goes with the service, there is nowhere to hand it");

        // Deck's window is destroyed and made again (restart, theme)
        Screen s3 = new Screen();
        Sink d1 = new Sink(s3, "old"), d2 = new Sink(s3, "new");
        DimRoute<Sink> r3 = new DimRoute<>();
        r3.attachDeck(d1, DIM);
        s3.settle();
        r3.detachDeck(d1);
        r3.forgetDeck(d1);
        r3.attachDeck(d2, DIM);
        check(count(s3, "new") == 1, "a new window of Visor gets its layer before its first frame");
    }

    private static int count(Screen s, String owner) {
        int n = 0;
        for (Win w : s.wins) if (w.owner.equals(owner)) n++;
        return n;
    }
}
