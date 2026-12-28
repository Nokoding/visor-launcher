package com.nokoding.deck;

import static com.nokoding.deck.LogicTests.check;
import static com.nokoding.deck.LogicTests.section;

/** 2.23.1 stage 2: Back leaves the wake scene (NoteGate), and the black layer timing (SceneFade). */
final class Tests231B {
    private Tests231B() {}

    static int d(int code, boolean pad, boolean expanded, boolean takes, boolean scene) {
        return NoteGate.decide(code, pad, true, expanded, takes, true, NoteGate.CENTER, scene, false);
    }

    static void run() {
        section("2.23.1 Back leaves the NOTE SCENE");
        // the 2.23 behaviour, which is the bug: a collapsed toast in the scene did not take Back
        check(NoteGate.decide(NoteGate.BACK, false, true, false, true, true, NoteGate.CENTER) == NoteGate.PASS, "the old call (no scene flag) still passes Back, so nothing else changed");
        check(d(NoteGate.BACK, false, false, true, true) == NoteGate.LEAVE, "remote, scene, collapsed toast: Back leaves the scene");
        check(d(NoteGate.ESCAPE, false, false, true, true) == NoteGate.LEAVE, "remote or keyboard, scene: Escape leaves the scene");
        check(d(NoteGate.BACK, true, false, true, true) == NoteGate.LEAVE, "pad, scene, collapsed: Back leaves the scene");
        check(d(NoteGate.BACK, false, true, true, true) == NoteGate.COLLAPSE, "an expanded card collapses first, the second Back then leaves");
        check(d(NoteGate.BACK, true, true, true, true) == NoteGate.COLLAPSE, "pad, expanded: Back collapses first too");
        check(d(NoteGate.BACK, false, false, false, false) == NoteGate.PASS && d(NoteGate.BACK, false, false, true, false) == NoteGate.PASS, "outside the scene a collapsed toast still never traps Back");
        check(NoteGate.decide(NoteGate.BACK, false, false, false, true, true, NoteGate.CENTER, true, false) == NoteGate.PASS, "no card on screen: Back passes even in a scene");
        check(d(NoteGate.CENTER, false, false, true, true) == NoteGate.FLY_OPEN && d(24, false, false, true, true) == NoteGate.PASS, "in the scene OK opens the flyout and volume still passes");
        check(d(NoteGate.B, true, false, true, true) == NoteGate.LEAVE, "2.40: pad Circle (cancel) in the scene leaves it, like Back");
        NoteGate g = new NoteGate();
        g.scene = true;
        int a = g.onKey(NoteGate.BACK, true, 0, false, true, false, true, true);
        check(a == NoteGate.LEAVE && g.eaten(NoteGate.BACK), "the gate takes the Back down");
        check(g.onKey(NoteGate.BACK, true, 1, false, true, false, true, true) == NoteGate.SWALLOW, "its repeat is swallowed");
        check(g.onKey(NoteGate.BACK, false, 0, false, true, false, true, true) == NoteGate.SWALLOW && !g.eaten(NoteGate.BACK), "its up is swallowed, so the app never sees a lone up");
        g.scene = false;
        check(g.onKey(NoteGate.BACK, true, 0, false, true, false, true, true) == NoteGate.PASS, "with the scene flag off the gate is the 2.23 gate");
        check(NoteGate.NAMES.length > NoteGate.LEAVE && NoteGate.NAMES[NoteGate.LEAVE].equals("LEAVE"), "the new action has a name for the key log");
        boolean rest = true;
        for (int c = 1; c < 300; c++) {
            if (c != NoteGate.BACK && c != NoteGate.ESCAPE && c != NoteGate.CENTER && c != NoteGate.ENTER && c != NoteGate.NUMPAD_ENTER) rest &= d(c, false, false, true, true) == NoteGate.PASS;
        }
        check(rest, "in the scene, collapsed, every other remote key still passes to the app");

        section("2.23.1 scene fade (SceneFade)");
        SceneFade f = new SceneFade();
        check(f.alpha(0, true) == 0f && !f.running(), "idle: no black layer");
        f.startIn(1000, false);
        check(f.state == SceneFade.HOLD && f.alpha(1000, false) == 1f && f.running(), "wake: starts black");
        check(f.alpha(2000, false) == 1f && f.state == SceneFade.HOLD, "it holds black while the screen is not on");
        check(f.alpha(3499, false) == 1f && f.state == SceneFade.HOLD, "...up to the hold limit");
        check(f.alpha(3500, false) == 1f && f.state == SceneFade.IN, "...then fades in anyway");
        float mid = f.alpha(3500 + 350, false);
        check(mid > 0.3f && mid < 0.7f, "halfway through the fade in the layer is about half: " + mid);
        float prev = 1f;
        boolean mono = true;
        for (long t = 3500; t <= 3500 + SceneFade.IN_MS; t += 50) {
            float v = f.alpha(t, true);
            mono &= v <= prev + 1e-6f;
            prev = v;
        }
        check(mono, "the fade in only ever gets lighter");
        check(f.alpha(3500 + SceneFade.IN_MS, true) == 0f && f.state == SceneFade.IDLE && !f.running(), "it ends clear");
        SceneFade g2 = new SceneFade();
        g2.startIn(0, false);
        g2.alpha(100, true);
        check(g2.state == SceneFade.IN, "a screen that is on starts the fade at once");
        SceneFade r = new SceneFade();
        r.startIn(0, true);
        check(r.state == SceneFade.IDLE && r.alpha(0, false) == 0f && !r.running(), "Reduce effects: no black layer on wake");
        SceneFade o = new SceneFade();
        o.startOut(5000, false);
        check(o.alpha(5000, true) == 0f && o.running() && !o.outDone(5000), "sleep: starts clear");
        float om = o.alpha(5450, true);
        check(om > 0.3f && om < 0.7f && !o.outDone(5450), "halfway the layer is about half: " + om);
        check(!o.outDone(5000 + SceneFade.OUT_MS - 1) && o.outDone(5000 + SceneFade.OUT_MS), "the fade out is done after 900 ms");
        check(o.alpha(5000 + SceneFade.OUT_MS, true) == 1f && o.state == SceneFade.BLACK && o.alpha(99999, true) == 1f, "and stays black");
        SceneFade ro = new SceneFade();
        ro.startOut(0, true);
        check(ro.state == SceneFade.BLACK && ro.outDone(0) && ro.alpha(0, true) == 1f && SceneFade.outWaitMs(true) == 0 && SceneFade.outWaitMs(false) == SceneFade.OUT_MS, "Reduce effects: black and done at once, no wait");
        o.cancel();
        check(o.alpha(6000, true) == 0f && !o.running(), "cancel drops the layer at once");
        check(SceneFade.IN_MS == 700 && SceneFade.OUT_MS == 900, "700 ms in, 900 ms out");
        check(SceneFade.ease(0f) == 0f && SceneFade.ease(1f) == 1f && SceneFade.ease(0.5f) == 0.5f && SceneFade.ease(-1f) == 0f && SceneFade.ease(2f) == 1f, "the ease is smooth and clamped");
        check(SceneFade.endPlan(true, false) == SceneFade.SLEEP_AFTER_FADE, "Visor woke the TV and nobody pressed a key: sleep after the fade");
        check(SceneFade.endPlan(true, true) == SceneFade.END_NOW && SceneFade.endPlan(false, false) == SceneFade.END_NOW, "a key was pressed, or Visor did not wake the TV: no sleep");
    }
}
