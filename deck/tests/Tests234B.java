package com.nokoding.deck;

import static com.nokoding.deck.LogicTests.check;
import static com.nokoding.deck.LogicTests.section;

import java.io.File;

/** 2.34 stage 2: the arrow timing (FlyoutArrowTiming) on a fake clock, and source guards for the wiring. */
final class Tests234B {
    private Tests234B() {}

    static void run() throws Exception {
        fadeIn();
        leave();
        reduce();
        guards();
    }

    private static boolean near(float a, float b) { return Math.abs(a - b) < 0.001f; }

    private static void fadeIn() {
        section("2.37 timing: the arrows start the moment the flyout opens");
        FlyoutArrowTiming t = new FlyoutArrowTiming();
        check(t.bar(0, false) == 0f && !t.live(0, false) && !t.isOn(), "nothing before begin");
        t.begin(0);
        check(FlyoutArrowTiming.FADE_MS == 450 && FlyoutArrowTiming.CHEV_LAG_MS == 40, "450 and 40");
        check(t.live(0, false) && t.animating(0, false), "it animates at once");
        check(t.bar(16, false) > 0f, "visible on the first frame after the key");
        check(near(t.bar(225, false), 0.875f), "ease out cubic: half time gives 0.875");
        check(t.bar(450, false) == 1f && t.bar(9000, false) == 1f, "the bar is done at 450 ms");
        check(t.chev(40, false) == 0f && t.chev(41, false) > 0f, "the chevron starts after 40 ms");
        check(t.chev(450, false) < 1f && t.chev(490, false) == 1f, "the chevron ends 40 ms after the bar");
        check(t.animating(489, false) && !t.animating(490, false), "it animates until the chevron is done");
        check(near(FlyoutArrowTiming.alpha(1f, false), 0.75f) && FlyoutArrowTiming.alpha(1f, true) == 1f, "75 percent, full when previewed");
    }

    private static void leave() {
        section("2.34 timing: leaving");
        FlyoutArrowTiming t = new FlyoutArrowTiming();
        t.begin(0);
        t.end(0, false);
        check(t.bar(0, false) == 0f && t.bar(50, false) == 0f, "ended on the opening frame: there is nothing to fade out");
        FlyoutArrowTiming f = new FlyoutArrowTiming();
        f.begin(0);
        f.end(3000, false);
        check(f.bar(3000, false) == 1f && f.chev(3000, false) == 1f, "it fades out from where it was");
        check(f.bar(3100, false) < 1f && f.bar(3100, false) > 0f, "halfway out it is part way");
        check(f.bar(3200, false) == 0f && !f.live(3200, false) && !f.animating(3200, false), "after 200 ms it is gone");
        check(f.live(3199, false) && f.animating(3199, false), "it is drawn until the last moment");
        FlyoutArrowTiming m = new FlyoutArrowTiming();
        m.begin(0);
        m.end(200, false);
        float v = m.bar(200, false);
        check(v > 0f && v < 1f && m.bar(300, false) < v, "ended in the middle of the fade in: it fades out from that value");
        check(m.bar(400, false) == 0f, "and is gone after 200 ms");
        f.clear();
        check(!f.isOn() && f.bar(3050, false) == 0f, "clear removes it");
        f.begin(4000);
        check(f.isOn() && !f.isEnding() && f.bar(4000, false) == 0f, "a new flyout starts clean");
        f.end(4000, false);
        f.end(4050, false);
        check(f.bar(4050, false) == 0f, "ending twice changes nothing");
    }

    private static void reduce() {
        section("2.34 timing: reduce effects");
        FlyoutArrowTiming t = new FlyoutArrowTiming();
        t.begin(0);
        check(t.bar(0, true) == 1f && t.chev(0, true) == 1f, "reduce: there at once");
        check(t.live(0, true) && !t.animating(0, true), "reduce: shown, nothing animates");
        check(near(FlyoutArrowTiming.alpha(t.bar(0, true), false), 0.75f), "reduce: 75 percent");
        check(near(FlyoutArrowPlan.offset(t.bar(0, true), true), 3f), "reduce: no drift, final place");
        t.end(500, true);
        check(t.bar(500, true) == 0f && !t.live(500, true), "reduce: gone at once");
    }

    private static void guards() throws Exception {
        section("2.34 wiring guards");
        File d = new File(System.getProperty("deck.src", "deck/src/com/nokoding/deck"));
        String view = Tests232A.rd(new File(d, "NoteView.java"));
        String hub = Tests232A.rd(new File(d, "NoteHub.java"));
        String home = Tests232A.rd(new File(d, "HomeActivity.java"));
        String body = Tests232A.body(view, "private boolean drawArrows(");
        check(body.length() > 200 && !body.contains(" new ") && !body.contains("createBitmap"), "drawArrows allocates nothing per frame");
        check(body.contains("FlyoutArrowPlan.commonFit(") && body.contains("arrowT.bar(") && body.contains("arrowT.chev("), "drawArrows uses one size for all four, and the timing");
        check(body.contains("FlyoutArrowPlan.CHEVRON") && !body.contains("drawText("), "drawArrows draws the chevron polygon and no labels");
        check(body.contains("FlyoutMap.NOTHING"), "a direction set to NOTHING has no arrow");
        check(view.contains("arrowT.begin(f.openedAt)") && view.contains("arrowT.end(") && !view.contains("arrowT.press(") && !view.contains("flyDelay"), "the arrows start when the flyout opens, with no wait");
        check(view.contains("tiltCam.rotateX(") && view.contains("tiltCam.rotateY(") && !view.contains("NoteFlyout.quad("), "the card tilts, the key glyph is gone");
        check(view.contains("f.centerText(armed), now, reduce)"), "one centred line names the previewed action");
        check(!view.contains("clipChildren"), "no clip flags are needed (the overlay window is the whole screen)");
        check(hub.contains("boolean arrowsOn() { return prefs.getBoolean(P_ARROWS, true); }"), "FLYOUT ARROWS is on by default");
        check(home.contains("new Panel.Row(\"FLYOUT ARROWS\")") && home.contains("NoteHub.P_ARROWS"), "the Setup row writes the preference");
        String help = RowHelp.of("settings", "FLYOUT ARROWS");
        check(help != null && help.length() >= 12 && help.length() <= 150, "the row has a help sentence");
        String fly = Tests232A.rd(new File(d, "NoteFlyout.java"));
        check(fly.contains("int press(int dir, long now)") && fly.contains("int cancel(long now)"), "the state machine (press, cancel) is unchanged");
        String plan = Tests232A.rd(new File(d, "FlyoutArrowPlan.java")) + Tests232A.rd(new File(d, "FlyoutArrowTiming.java"));
        check(plan.indexOf('\u2014') < 0 && plan.indexOf('\u2013') < 0, "no long dashes in the new classes");
    }
}
