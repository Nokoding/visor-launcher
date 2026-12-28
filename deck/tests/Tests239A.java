package com.nokoding.deck;

import java.io.File;

import static com.nokoding.deck.LogicTests.check;
import static com.nokoding.deck.LogicTests.section;

/** 2.39: the volume and brightness boxes take the arrows only after OK grabbed them. Nothing here ran on a TV. */
final class Tests239A {
    private Tests239A() {}

    static void run() throws Exception {
        grab();
        wiring();
    }

    private static void grab() {
        section("2.39 grab and let go");
        KnobMath.Grab g = new KnobMath.Grab();
        boolean moves = !g.holding();
        for (int style : new int[]{KnobMath.BAR, KnobMath.VERTICAL, KnobMath.KNOB})
            for (int[] a : new int[][]{{1, 0}, {-1, 0}, {0, 1}, {0, -1}})
                moves &= g.arrow(style, a[0], a[1], false) == KnobMath.MOVE && g.arrow(style, a[0], a[1], true) == KnobMath.MOVE;
        check(moves, "focus alone takes no arrows, in every style, pressed or held");
        check(!g.release(), "BACK on a box that is not grabbed is not swallowed");
        check(g.ok() && g.holding(), "OK grabs");
        check(g.arrow(KnobMath.KNOB, 1, 0, false) == KnobMath.TURN && g.arrow(KnobMath.KNOB, 0, 1, false) == KnobMath.TURN
                && g.arrow(KnobMath.KNOB, -1, 0, true) == KnobMath.TURN && g.arrow(KnobMath.KNOB, 0, -1, true) == KnobMath.TURN, "a grabbed knob takes all four");
        check(g.arrow(KnobMath.BAR, 1, 0, false) == KnobMath.TURN && g.arrow(KnobMath.BAR, 0, 1, false) == KnobMath.STAY, "a grabbed bar takes Left and Right, the focus stays on Up and Down");
        check(g.arrow(KnobMath.VERTICAL, 0, -1, false) == KnobMath.TURN && g.arrow(KnobMath.VERTICAL, -1, 0, false) == KnobMath.STAY, "a grabbed upright bar takes Up and Down");
        check(!g.ok() && !g.holding() && g.arrow(KnobMath.KNOB, 1, 0, false) == KnobMath.MOVE, "OK lets go and the arrows move again");
        g.ok();
        check(g.release() && !g.holding() && !g.release(), "BACK lets go once, the next BACK goes to the menu");
        g.ok();
        check(g.arrow(KnobMath.KNOB, 1, 0, true) == KnobMath.STAY, "a key held since before the grab does not turn the box");
        check(g.arrow(KnobMath.KNOB, 1, 0, false) == KnobMath.TURN && g.arrow(KnobMath.KNOB, 1, 0, true) == KnobMath.TURN, "a fresh press turns, and holding goes on");
        g.reset();
        check(!g.holding() && g.arrow(KnobMath.KNOB, 1, 0, false) == KnobMath.MOVE, "moving the focus lets go");
    }

    private static void wiring() throws Exception {
        section("2.39 wiring");
        String dir = System.getProperty("deck.src");
        if (dir == null) return;
        String qm = Tests232A.rd(new File(dir, "QuickMenu.java"));
        check(qm.contains("case K_SLIDER: return grabBox();"), "OK on a box grabs or lets go");
        check(qm.contains("cur.enabled && grab.release()"), "BACK lets go before it closes the menu");
        check(qm.contains("OK OR BACK TO LET GO") && !qm.contains("BACK TO MOVE"), "the grabbed hint replaced BACK TO MOVE");
        check(qm.contains("it.enabled && grab.holding() ? RemoteSideNav.VALUE"), "remote Left and Right never go back from a grabbed box");
        int at = qm.indexOf("private void buildPage()");
        check(at > 0 && qm.indexOf("grab.reset();", at) > at && qm.indexOf("grab.reset();", at) < qm.indexOf("finishPage();", at), "a rebuilt page is not grabbed");
        check(qm.contains("volGrabE.running(nowA) || brightGrabE.running(nowA)") && qm.contains("ge.set(") && qm.contains("!effects);\n        float g = ge.value(now);"), "grab and release animate, and Reduce effects jumps");
        for (String id : new String[]{CcPrefs.VOLUME_ID, CcPrefs.BRIGHT_ID}) {
            String h = CcModel.byId(id).help;
            check(h.startsWith("Press OK to grab it") && h.length() <= 150 && h.indexOf('.') == h.length() - 1, "tile help: " + id);
        }
    }
}
