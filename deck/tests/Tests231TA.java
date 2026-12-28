package com.nokoding.deck;

import static com.nokoding.deck.LogicTests.check;
import static com.nokoding.deck.LogicTests.section;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

/**
 * 2.31 transitions timing, guards. These read the sources and the docs and fail when the order of a real wake or sleep, the wiring of the
 * delay, the style choice or the docs drift. The real events cannot run here, so the order is pinned in the text.
 */
final class Tests231TA {
    private Tests231TA() {}

    private static String rd(File f) throws Exception {
        return new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
    }

    private static String body(String all, String head) {
        int at = all.indexOf(head);
        if (at < 0) return "";
        int end = all.indexOf("\n    }\n", at);
        return end < 0 ? all.substring(at) : all.substring(at, end);
    }

    private static int count(String s, String what) {
        int n = 0, i = 0;
        while ((i = s.indexOf(what, i)) >= 0) { n++; i += what.length(); }
        return n;
    }

    static void run() {
        String dir = System.getProperty("deck.src");
        if (dir == null) return;
        try {
            File src = new File(dir);
            File repo = src.getParentFile().getParentFile().getParentFile().getParentFile().getParentFile();
            String hub = rd(new File(src, "NoteHub.java")), view = rd(new File(src, "NoteView.java")), home = rd(new File(src, "HomeActivity.java"));
            String overlay = rd(new File(src, "NoteOverlay.java")), prev = rd(new File(src, "TransitionPreviewView.java"));

            section("2.31 guard: the order of a real wake");
            String wake = body(hub, "private void wakeForScene()");
            int a = wake.indexOf("overlayScene(true)"), b = wake.indexOf("sceneFadeIn()"), c = wake.indexOf("acquireScreen(");
            check(a >= 0 && b > a && c > b, "wakeForScene: the scene window, then the black hold, then the screen wake request");
            check(hub.contains("if (wake) wakeForScene();") && hub.indexOf("if (wake) wakeStartedAt = now;") < hub.indexOf("long limit = NoteModel.toastMs("), "accept marks the wake start before it works out the card time");
            check(hub.contains("TransitionTiming.cardExtraMs(now, wakeStartedAt"), "a card of a wake gets the panel delay as extra scene time");
            String fi = body(view, "void fadeIn()");
            check(fi.contains("hub.transitionStyle(TransitionStyle.WAKE, r)") && fi.contains("gate.begin(now, delay)") && fi.contains("trans.startIn(now, st, ms, TransitionStyle.PICKER.seed(), ceil)") && fi.contains("fade.startIn(now, r, ceil)"), "fadeIn: style from the settings, the gate begins, both engines get the long guard");
            check(fi.contains("TransitionTiming.wakeDelayMs(hub.wakeDelayIdx(), r)"), "fadeIn reads WAKE PANEL DELAY and Reduce effects");
            check(fi.indexOf("if (r) gate.cancel(); else gate.begin") > fi.indexOf("hub.transitionStyle(") && fi.contains("gate.holding() && (fade.hold() || trans.hold())) return"), "Reduce effects drops the gate, a second wake request keeps the first delay");
            String draw = body(view, "protected void onDraw(Canvas c)");
            check(count(draw, "gate.ready(now, hub.screenOn())") == 2 && !draw.contains("trans.progress(now, hub.screenOn())") && !draw.contains("fade.alpha(now, hub.screenOn())"), "onDraw: both engines ask the gate, never the bare screen state");
            check(draw.contains("if (trans.hold()) { postInvalidateDelayed(") && draw.contains("if (fade.hold()) {") && draw.contains("c.drawColor(0xFF000000);"), "the hold is black and looks again by time, no animation frames");
            check(hub.contains("if (sceneUp) { Surface o = overlay; if (o != null) o.sceneSkipDelay(); }") && overlay.contains("public void sceneSkipDelay()") && view.contains("gate.skip(SystemClock.uptimeMillis())"), "a key reaches the gate: hub, overlay, view");

            section("2.31 guard: the order of a real sleep");
            String fo = body(view, "void fadeOut(Runnable done)");
            check(fo.contains("hub.transitionStyle(TransitionStyle.SLEEP, r)") && fo.contains("TransitionTiming.lockAfterMs(wait, TransitionTiming.settleMs(hub.sleepSettleIdx(), r))"), "fadeOut: TRANSITION OUT for sleep, then the lock waits the transition plus the settle");
            String ssf = body(hub, "private void startSleepFade()");
            check(ssf.indexOf("sceneFadeOut(") >= 0 && ssf.indexOf("sceneFadeOut(") < ssf.indexOf("lockNow();", ssf.indexOf("sceneFadeOut(")), "startSleepFade: the transition out starts first, the lock is its callback");
            check(count(view, "hub.transitionStyle(TransitionStyle.WAKE") == 1 && count(view, "hub.transitionStyle(TransitionStyle.SLEEP") == 1 && count(view, "hub.transitionStyle(TransitionStyle.LEAVE") == 1, "wake, sleep and leave each read their style from the hub (RANDOM and TRANSITION OUT apply)");
            check(hub.contains("TransitionStyle.PICKER.next(choice, reduce)") && hub.contains("TransitionStyle.choiceFor(kind,"), "the hub resolves RANDOM and SAME AS WAKE");
            check(view.contains("gate.cancel()") && count(view, "gate.cancel()") >= 4, "the gate is dropped when the scene ends, is cancelled, leaves or sleeps");

            section("2.31 guard: WAKE TEST and SLEEP TEST play the same path");
            String wt = body(hub, "void wakeTest()");
            check(wt.contains("overlay.scene(true)") && wt.contains("overlay.sceneFadeIn()") && wt.contains("wakeStartedAt = SystemClock.uptimeMillis()") && wt.indexOf("sceneFadeIn()") < wt.indexOf("acquireScreen("), "WAKE TEST: window, black, screen, with the wake start marked");
            String st = body(hub, "void sleepTest()");
            check(st.contains("o.scene(true)") && st.contains("o.sceneFadeOut(") && st.indexOf("o.sceneFadeOut(") < st.indexOf("sendTestLock(s, before, true)") && st.contains("fadingOut = true;"), "SLEEP TEST: the scene, the transition out, then the lock, and a key can cancel it");
            check(hub.contains("private void sendTestLock(") && hub.contains("s.global(GLOBAL_LOCK_SCREEN)"), "SLEEP TEST still sends the real lock action");

            section("2.31 guard: rows and help");
            check(home.contains("Row(\"WAKE PANEL DELAY\")") && home.contains("Row(\"SLEEP SETTLE\")") && home.contains("TransitionTiming.WAKE_NAMES") && home.contains("TransitionTiming.SETTLE_NAMES"), "Setup has WAKE PANEL DELAY and SLEEP SETTLE");
            check(home.indexOf("Row(\"TRANSITION OUT\")") < home.indexOf("Row(\"WAKE PANEL DELAY\")") && home.indexOf("Row(\"SLEEP SETTLE\")") < home.indexOf("Row(\"PREVIEW TRANSITION\")"), "the new rows sit between TRANSITION OUT and PREVIEW TRANSITION");
            check(RowHelp.known("WAKE PANEL DELAY") && RowHelp.known("SLEEP SETTLE"), "both rows have a help line");
            check(prev.contains("\"WAKE + DELAY\"") && prev.contains("TransitionTiming.wakeDelayMs("), "the preview has a wake with the delay");

            section("2.31 guard: docs");
            String tr = rd(new File(repo, "docs/transitions.md"));
            check(tr.contains("WAKE PANEL DELAY") && tr.contains("SLEEP SETTLE") && tr.contains("PREVIEW TRANSITION"), "docs/transitions.md names the rows");
            check(tr.contains("checked on your own TV"), "docs/transitions.md is honest about what was not seen");
            check(!tr.contains("—") && !tr.contains("–"), "docs/transitions.md has no dashes");
            String readme = rd(new File(repo, "README.md"));
            check(readme.contains("WAKE PANEL DELAY") && readme.contains("SLEEP SETTLE"), "the README lists both rows");
            check(rd(new File(repo, "docs/notifications.md")).contains("WAKE PANEL DELAY"), "notifications.md is updated");
        } catch (Exception ex) {
            LogicTests.fail++;
            System.out.println("  FAIL: Tests231TA threw " + ex);
            ex.printStackTrace();
        }
    }
}
