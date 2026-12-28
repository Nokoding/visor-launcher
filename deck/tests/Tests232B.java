package com.nokoding.deck;

import static com.nokoding.deck.LogicTests.check;
import static com.nokoding.deck.LogicTests.section;

import java.io.File;

/**
 * 2.32 stage 2: the decision for a note that arrives (NoteDecision) over every state, the scene source, the handoff plan, the new
 * transition kind, and source guards for the wiring in NoteHub, NoteView and DreamRoot. Nothing here ran on a TV.
 */
final class Tests232B {
    private Tests232B() {}

    static void run() {
        decisions();
        source();
        plan();
        engine();
        guards();
    }

    private static NoteDecision.In base() {
        NoteDecision.In in = new NoteDecision.In();
        in.overlay = true;
        in.interactive = true;
        in.front = NoteDecision.FRONT_DECK;
        in.ruleName = "NEVER WAKE";
        return in;
    }

    private static void decisions() {
        section("2.32 note decision: every state");
        NoteDecision.In in = base();
        in.enabled = false;
        NoteDecision.Out o = NoteDecision.decide(in);
        check(!o.pop && o.surface == NoteDecision.S_LIST && o.result.equals("NOTIFICATIONS ARE OFF IN SETUP"), "notifications off: list only");

        in = base(); in.dnd = true; in.dream = NoteDecision.DREAM_REAL;
        o = NoteDecision.decide(in);
        check(!o.pop && o.result.equals("LIST ONLY (DO NOT DISTURB)") && o.surface == NoteDecision.S_LIST && o.transition == NoteDecision.T_NONE, "Do Not Disturb beats a running screensaver");
        in = base(); in.muted = true; in.interactive = false; in.mayWake = true;
        o = NoteDecision.decide(in);
        check(!o.pop && !o.wake && o.result.equals("LIST ONLY (APP MUTED)"), "a muted app never wakes the TV");
        in = base(); in.dnd = true; in.muted = true;
        check(NoteDecision.decide(in).result.equals("LIST ONLY (DO NOT DISTURB)"), "Do Not Disturb is named first when both apply");

        in = base(); in.dream = NoteDecision.DREAM_REAL;
        o = NoteDecision.decide(in);
        check(o.pop && !o.wake && o.surface == NoteDecision.S_DREAM_SCENE && o.source == SceneSource.DREAM, "real screensaver: the scene inside it");
        check(o.transition == NoteDecision.T_DREAM_IN && o.ret == NoteDecision.R_DREAM, "it comes in with a transition and goes back to the screensaver");
        check(o.result.equals("SHOWN IN THE SCREENSAVER") && o.state.equals("SCREENSAVER RUNNING"), "the 2.23 words and a state");
        in.cardsUp = true;
        check(NoteDecision.decide(in).transition == NoteDecision.T_NONE, "cards already up: the scene is there, no new transition");
        in = base(); in.dream = NoteDecision.DREAM_REAL; in.reduce = true;
        check(NoteDecision.decide(in).transition == NoteDecision.T_NONE, "Reduce effects: no transition");
        in = base(); in.dream = NoteDecision.DREAM_PREVIEW;
        o = NoteDecision.decide(in);
        check(o.surface == NoteDecision.S_DREAM_SCENE && o.state.equals("SCREENSAVER PREVIEW RUNNING"), "the preview gets the scene too (before 2.32 it got a toast), and says it is a preview");
        in = base(); in.dream = NoteDecision.DREAM_REAL; in.overlay = false;
        check(NoteDecision.decide(in).surface == NoteDecision.S_DREAM_SCENE, "the screensaver scene needs no overlay service");
        in = base(); in.dream = NoteDecision.DREAM_REAL; in.dreamSurface = false;
        o = NoteDecision.decide(in);
        check(!o.pop && o.result.equals("LIST ONLY (SCREENSAVER HAS NO CARDS)"), "a screensaver without a card surface: list only, and it says so");
        in = base(); in.dream = NoteDecision.DREAM_REAL; in.interactive = false;
        check(NoteDecision.decide(in).surface == NoteDecision.S_DREAM_SCENE && !NoteDecision.decide(in).wake, "a running screensaver wins over a screen state that reads as off, no wake");

        in = base(); in.interactive = false; in.mayWake = true; in.ruleName = "ALWAYS WAKE";
        o = NoteDecision.decide(in);
        check(o.pop && o.wake && o.surface == NoteDecision.S_WAKE_SCENE && o.source == SceneSource.OFF_SCREEN, "screen off, the rule allows, the overlay runs: the wake scene");
        check(o.transition == NoteDecision.T_WAKE_IN && o.ret == NoteDecision.R_SLEEP_OR_SYSTEM && o.result.equals("WAKES THE TV (ALWAYS WAKE)") && o.state.equals("SCREEN OFF"), "wake in, then sleep or the app under it");
        in = base(); in.interactive = false; in.mayWake = false;
        o = NoteDecision.decide(in);
        check(!o.pop && !o.wake && o.result.equals("LIST ONLY (TV ASLEEP, RULE NEVER WAKE)"), "screen off, the rule says no: list only");
        in = base(); in.interactive = false; in.mayWake = true; in.overlay = false;
        o = NoteDecision.decide(in);
        check(!o.pop && !o.wake && o.result.equals("LIST ONLY (TV ASLEEP, OVERLAY SERVICE IS OFF)"), "screen off, no overlay service: list only even if the rule allows");

        in = base();
        o = NoteDecision.decide(in);
        check(o.pop && o.surface == NoteDecision.S_TOAST && o.source == SceneSource.NONE && o.result.equals("SHOWN AS A TOAST") && o.ret == NoteDecision.R_NONE, "home in front: a toast");
        check(o.state.equals("SCREEN ON, VISOR IN FRONT"), "the state names Visor");
        in = base(); in.front = NoteDecision.FRONT_OTHER;
        o = NoteDecision.decide(in);
        check(o.surface == NoteDecision.S_TOAST && o.state.equals("SCREEN ON, ANOTHER APP IN FRONT"), "another app in front: a toast over it");
        in = base(); in.front = NoteDecision.FRONT_UNKNOWN;
        check(NoteDecision.decide(in).state.equals("SCREEN ON, FRONT APP UNKNOWN"), "no overlay service data: front app unknown");
        in = base(); in.overlay = false;
        o = NoteDecision.decide(in);
        check(!o.pop && o.result.equals("LIST ONLY (OVERLAY SERVICE IS OFF, SEE SETUP)"), "screen on, no overlay service: list only");
        in = base(); in.sceneUp = true;
        o = NoteDecision.decide(in);
        check(o.surface == NoteDecision.S_WAKE_SCENE && o.transition == NoteDecision.T_NONE && o.state.endsWith("WAKE SCENE UP"), "a wake scene already up takes the note, no new transition");

        // a sweep: whatever the inputs, the answers agree with each other
        boolean ok = true;
        for (int m = 0; m < 512; m++) {
            NoteDecision.In x = new NoteDecision.In();
            x.enabled = (m & 1) == 0; x.dnd = (m & 2) != 0; x.muted = (m & 4) != 0; x.interactive = (m & 8) != 0; x.mayWake = (m & 16) != 0;
            x.overlay = (m & 32) != 0; x.sceneUp = (m & 64) != 0; x.dream = (m >> 7) % 3; x.dreamSurface = (m & 256) == 0;
            x.ruleName = "R";
            NoteDecision.Out y = NoteDecision.decide(x);
            if (y.wake && !y.pop) ok = false;
            if (y.wake && (x.interactive || x.dream != 0 || !x.overlay || !x.mayWake)) ok = false;
            if (!y.pop && (y.surface != NoteDecision.S_LIST || y.transition != NoteDecision.T_NONE || y.source != SceneSource.NONE)) ok = false;
            if (y.surface == NoteDecision.S_DREAM_SCENE && (y.source != SceneSource.DREAM || x.dream == 0)) ok = false;
            if (y.surface == NoteDecision.S_WAKE_SCENE && y.source != SceneSource.OFF_SCREEN) ok = false;
            if (y.result.isEmpty() || y.state.isEmpty()) ok = false;
            if ((x.dnd || x.muted || !x.enabled) && y.pop) ok = false;
        }
        check(ok, "512 combinations: a wake needs a dark screen, no screensaver, the overlay and the rule, and a list only note has no surface");
    }

    private static void source() {
        section("2.32 scene source");
        check(SceneSource.solid(SceneSource.OFF_SCREEN) && !SceneSource.solid(SceneSource.DREAM) && !SceneSource.solid(SceneSource.NONE), "only the wake scene paints its own background");
        check(SceneSource.waitsForPanel(SceneSource.OFF_SCREEN) && !SceneSource.waitsForPanel(SceneSource.DREAM), "only the wake scene waits for the screen and the panel");
        check(SceneSource.name(SceneSource.DREAM).equals("SCREENSAVER") && SceneSource.name(9).equals("NONE") && SceneSource.name(-1).equals("NONE"), "names, and a bad value is NONE");
    }

    private static void plan() {
        section("2.32 handoff plan");
        boolean ok = true;
        for (int s = 0; s < TransitionStyle.CONCRETE; s++) {
            long in = SceneHandoffPlan.inMs(s, false), out = SceneHandoffPlan.outMs(s, false);
            if (in < 400 || in > 1000 || out < 300 || out > 900) ok = false;
            if (SceneHandoffPlan.inMs(s, true) != 0 || SceneHandoffPlan.outMs(s, true) != 0) ok = false;
        }
        check(ok, "every style runs 300 to 1000 ms, and 0 with Reduce effects");
        check(SceneHandoffPlan.inMs(5, false) == 0 && SceneHandoffPlan.outMs(-1, false) == 0, "an unresolved or bad style gives 0");
        check(SceneHandoffPlan.choiceIn(TransitionStyle.TILES) == TransitionStyle.TILES, "the way in uses TRANSITION");
        check(SceneHandoffPlan.choiceOut(TransitionStyle.TILES, 0) == TransitionStyle.TILES, "the way out follows TRANSITION when TRANSITION OUT says SAME AS WAKE");
        check(SceneHandoffPlan.choiceOut(TransitionStyle.TILES, 2) == TransitionStyle.CRT, "the way out uses TRANSITION OUT when it is set");
        check(SceneHandoffPlan.guardMs(500) == 1100, "the guard is 600 ms after the transition");
        check(SceneHandoffPlan.clockAlpha(1f, 0f, true) == 1f && SceneHandoffPlan.clockAlpha(1f, 1f, true) == 0f, "the clock fades out as the scene comes in");
        check(SceneHandoffPlan.clockAlpha(0f, 0f, false) == 0f && SceneHandoffPlan.clockAlpha(0f, 1f, false) == 1f, "and back as it leaves");
        float a = SceneHandoffPlan.clockAlpha(0.5f, 0.5f, true);
        check(a > 0f && a < 0.5f, "a clock that was half back fades away from where it was, no jump");
        float prev = 2f;
        boolean mono = true;
        for (int i = 0; i <= 20; i++) { float v = SceneHandoffPlan.clockAlpha(1f, i / 20f, true); if (v > prev) mono = false; prev = v; }
        check(mono, "it only gets fainter on the way in");
        check(SceneHandoffPlan.clockAlpha(-3f, 0f, false) == 0f && SceneHandoffPlan.clockAlpha(9f, 1f, true) == 0f, "bad start values are clamped");
    }

    private static void engine() {
        section("2.32 handoff in the transition engine");
        TransitionRun r = new TransitionRun();
        r.startInOver(1000, TransitionStyle.CRT, 600, 5);
        check(r.running() && !r.hold() && r.in() && !r.surroundBlack(), "the way in has no hold, reveals, and keeps the surround clear");
        check(r.progress(1000, false) == 0f && r.progress(1600, false) == 1f && !r.active(), "it ends in IDLE, the scene is fully there, and it needs no screen state");
        r.startInOver(0, TransitionStyle.FADE, 500, 1);
        check(r.fadeView() && !r.fadeLeave(), "FADE over a clear surround is a view alpha");
        r.startOut(0, TransitionStyle.FADE, TransitionStyle.LEAVE, 400, 1);
        check(r.fadeView() && r.fadeLeave() && !r.in(), "leaving fades by view alpha as before");
        r.startOut(0, TransitionStyle.FADE, TransitionStyle.SLEEP, 400, 1);
        check(!r.fadeView() && r.surroundBlack(), "sleep still fades through a black layer");
        check(TransitionStyle.toBlack(TransitionStyle.WAKE) && TransitionStyle.toBlack(TransitionStyle.SLEEP) && !TransitionStyle.toBlack(TransitionStyle.LEAVE) && !TransitionStyle.toBlack(TransitionStyle.HANDOFF), "black surround for wake and sleep only");
        check(TransitionStyle.durationMs(TransitionStyle.FADE, TransitionStyle.HANDOFF, false) == 0, "the saved time table has no handoff column, the plan owns those times");
        boolean all = true;
        for (int s = 0; s < TransitionStyle.CONCRETE; s++) {
            TransitionRun t = new TransitionRun();
            t.startInOver(0, s, SceneHandoffPlan.inMs(s, false), s);
            float last = -1;
            for (long ms = 0; ms <= 1000; ms += 16) { float p = t.progress(ms, false); if (p < last) all = false; last = p; }
            if (last != 1f || t.active()) all = false;
        }
        check(all, "every style goes from 0 to 1 and ends");
    }

    private static void guards() {
        String dir = System.getProperty("deck.src");
        if (dir == null) return;
        try {
            File src = new File(dir);
            String hub = Tests232A.rd(new File(src, "NoteHub.java")), view = Tests232A.rd(new File(src, "NoteView.java")), root = Tests232A.rd(new File(src, "DreamRoot.java"));
            String home = Tests232A.rd(new File(src, "HomeActivity.java"));
            section("2.32 guard: the note decision wiring");
            String acc = Tests232A.body(hub, "private void accept(NoteModel.Note n, String labText)");
            check(acc.contains("NoteDecision.decide(in)") && !acc.contains("\"SHOWN IN THE SCREENSAVER\"") && !acc.contains("LIST ONLY (TV ASLEEP"), "accept asks NoteDecision, the words live in one place");
            check(acc.indexOf("NoteDecision.decide(in)") < acc.indexOf("logDecision(n, in, dec)") && acc.indexOf("logDecision(n, in, dec)") < acc.indexOf("int res = store.post("), "the decision is logged before the note is stored");
            check(acc.contains("in.cardsUp = store.toastCount() > 0;") && acc.indexOf("in.cardsUp") < acc.indexOf("int res = store.post("), "cardsUp is read before the new note is stored");
            check(acc.contains("if (wake) wakeForScene();") && acc.contains("if (wake) wakeStartedAt = now;"), "the wake path is as before");
            String ld = Tests232A.body(hub, "private void logDecision(NoteModel.Note n, NoteDecision.In in, NoteDecision.Out o)");
            check(ld.contains("NoteDecision.logLine(") && !ld.contains("n.text") && !ld.contains("n.sender") && !ld.contains("token"), "the LINK LOG line has no note text, no sender and no token");
            check(hub.contains("void logTransition(String text)") && hub.contains("void dreamNoteTest()"), "the transition line and the DREAM NOTE TEST exist");
            check(hub.contains("int dreamKind = NoteDecision.DREAM_NONE;") && root.contains("noteHub.dreamKind = preview ?"), "the hub knows whether the screensaver is real or the preview");

            section("2.32 guard: the screensaver scene");
            String un = Tests232A.body(root, "private void updateNotes()");
            check(un.contains("nh.clear.active(SystemClock.uptimeMillis())") && un.contains("startSceneIn(v, nh)") && un.contains("startSceneOut(v, nh)") && un.contains("cancelSceneOut(v)"), "updateNotes: a clearing card keeps the scene up, in and out are transitions, a new note cancels the leave");
            check(!un.contains("setVisibility(GONE)") && !un.contains("hud.suppress = any"), "no cut of the scene and no instant clock hide in updateNotes");
            String si = Tests232A.body(root, "private void startSceneIn(NoteView v, NoteHub nh)");
            check(si.contains("v.setScene(true, SceneSource.solid(SceneSource.DREAM))") && si.contains("v.handoffIn()") && si.contains("startClockFade(true, ms)") && si.contains("nh.logTransition("), "the way in: scene source, transition, clock fade, log line");
            String so = Tests232A.body(root, "private void startSceneOut(final NoteView v, NoteHub nh)");
            check(so.contains("v.handoffOut(") && so.contains("startClockFade(false, ms)") && so.contains("sceneOutGuard") && so.contains("nh.logTransition("), "the way out: transition, clock back, a guard, log line");
            String fo = Tests232A.body(root, "private void finishSceneOut()");
            check(fo.contains("v.setVisibility(GONE)") && fo.contains("sceneLeaving = false"), "the view is only hidden when the leave is over");
            check(root.contains("logSaver(\"STARTED, CARDS ON\")") && root.contains("logSaver(\"STARTED, CARDS FAILED \"") , "a screensaver that could not get cards says so in the LINK LOG");
            String hi = Tests232A.body(view, "long handoffIn()");
            check(hi.contains("hub.handoffStyle(true, r)") && hi.contains("trans.startInOver(") && hi.contains("setAlpha(0f)") && hi.contains("gate.cancel()"), "NoteView.handoffIn: style from TRANSITION, no gate, FADE starts at alpha 0");
            String ho = Tests232A.body(view, "long handoffOut(Runnable done)");
            check(ho.contains("hub.handoffStyle(false, r)") && ho.contains("TransitionStyle.LEAVE") && ho.contains("postDelayed(fireDone, ms + 40)"), "NoteView.handoffOut: TRANSITION OUT, clear surround, a timed callback");
            check(home.contains("new Panel.Row(\"DREAM NOTE TEST\")") && home.contains("hub.dreamNoteTest()"), "the Setup row exists and starts the test");
            check(home.contains("dr.withNotes = true;"), "the preview carries notes");
        } catch (Exception e) {
            check(false, "2.32 stage 2 guards: " + e);
        }
    }
}
