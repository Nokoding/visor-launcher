package com.nokoding.deck;

import java.util.Collections;

/** 2.47 sections 2 and 7: one control center. */
final class Tests247Cc {
    private Tests247Cc() {}

    private static void check(boolean ok, String name) { LogicTests.check(ok, name); }

    private static final String DECK = "com.nokoding.deck", APP = "com.some.app";
    private static final long KEY = RemapKey.pack(178, 0, 0, 0);   // TV INPUT, a learned key

    static void run() {
        reproduced();
        owner();
    }

    /** The 2.46 gates, with the real key classes: the two menus did not know about each other. */
    private static void reproduced() {
        LogicTests.section("2.47 two control centers, reproduced with 2.46's rules");
        // 1: Deck is in front but the service still has the app from before (no window event came)
        PsGate g = new PsGate(DECK);
        g.setForeground(APP);
        RemoteCcKey window = new RemoteCcKey(), service = new RemoteCcKey();
        boolean outside = g.fg != null && !g.fg.equals(DECK);
        int w = window.onKeyEv(RemoteCcKey.LEARNED, KEY, KEY, true, true, true, 1000);
        int s = service.onKeyEv(RemoteCcKey.LEARNED, KEY, KEY, true, true, outside, 1000);
        check(w == RemoteCcKey.ARM && s == RemoteCcKey.ARM && window.due(1800) && service.due(1800),
                "a stale app in front: one hold fired in Visor's window and in the service, so two menus");
        // 2: the service's menu is up over home; it passed the learned key on, so a second hold opened Deck's too
        check(!PsGate.consumes(PsGate.decide(178, true, false, DECK, DECK, Collections.<String>emptySet(), true, null, true)),
                "with the service's menu open, the learned key went on to Visor's window, which opened its own under it");
        g.setForeground(DECK);
        check(DECK.equals(g.fg), "2.47: a resumed home tells the gate that Visor is in front");
    }

    private static void owner() {
        LogicTests.section("2.47 one owner of the control center");
        CcOwner o = new CcOwner();
        check(o.request(CcOwner.TOGGLE, 10, true, false, false, false, false) == CcOwner.OPEN_OVERLAY, "service on: home gets the service's menu too");
        check(o.request(CcOwner.TOGGLE, 10, true, false, false, true, false) == CcOwner.NOTHING, "the same press seen twice does not close it");
        check(o.request(CcOwner.OPEN, 10, true, false, false, true, false) == CcOwner.NOTHING, "nor does the note hub's copy of it");
        check(o.request(CcOwner.OPEN, 0, true, false, false, true, false) == CcOwner.NOTHING, "asking for an open one does nothing");
        check(o.request(CcOwner.TOGGLE, 20, true, false, false, true, false) == CcOwner.CLOSE_OVERLAY, "a fresh hold closes it");
        check(o.request(CcOwner.TOGGLE, 30, true, false, false, true, true) == CcOwner.NOTHING, "while it closes, nothing");
        check(o.request(CcOwner.TOGGLE, 40, false, false, false, false, false) == CcOwner.OPEN_WINDOW, "service off: Visor's window");
        check(o.request(CcOwner.TOGGLE, 50, false, true, false, false, false) == CcOwner.CLOSE_WINDOW, "and a fresh press closes it");
        check(o.request(CcOwner.TOGGLE, 60, false, false, true, false, false) == CcOwner.NOTHING, "not while it closes");
        check(o.request(CcOwner.TOGGLE, 70, true, true, false, false, false) == CcOwner.CLOSE_WINDOW, "a window one left from before the service came on closes first");
        check(o.request(CcOwner.TOGGLE, 0, true, false, false, false, false) == CcOwner.OPEN_OVERLAY
                && o.request(CcOwner.TOGGLE, 0, true, false, false, true, false) == CcOwner.CLOSE_OVERLAY, "remap actions have no press and always count");
        boolean never = true;
        for (int i = 0; i < 64; i++) {
            boolean window = (i & 1) != 0, windowOut = (i & 2) != 0, overlay = (i & 4) != 0, overlayOut = (i & 8) != 0;
            int a = new CcOwner().request((i & 16) != 0 ? CcOwner.TOGGLE : CcOwner.OPEN, 5, (i & 32) != 0, window, windowOut, overlay, overlayOut);
            if ((a == CcOwner.OPEN_OVERLAY || a == CcOwner.OPEN_WINDOW) && (window || windowOut || overlay || overlayOut)) never = false;
        }
        check(never, "in all 64 states nothing is opened while one is open or closing");
    }
}
