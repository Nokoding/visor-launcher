package com.nokoding.deck;

import java.io.File;
import java.util.Arrays;

import static com.nokoding.deck.LogicTests.check;
import static com.nokoding.deck.LogicTests.section;

/** 2.37: the dials, the meters, the flyout mapping and line, the saved layout move and the wiring. Nothing here ran on a TV. */
final class Tests237A {
    private Tests237A() {}

    static void run() throws Exception {
        knob();
        meters();
        flyout();
        centreAndLayout();
        wiring();
    }

    private static boolean near(float a, float b) { return Math.abs(a - b) < 0.001f; }

    private static void knob() {
        section("2.37 knob and boxes");
        check(KnobMath.style(-1) == KnobMath.KNOB && KnobMath.style(9) == KnobMath.KNOB && KnobMath.style(KnobMath.BAR) == KnobMath.BAR, "KNOB is the default");
        check(KnobMath.arcStart(false) == 135f && KnobMath.arcStart(true) == 45f, "the gap is at the bottom");
        check(near(KnobMath.arcSweep(1f, false), 270f) && near(KnobMath.arcSweep(1f, true), -270f), "clockwise up, or the other way");
        check(near(KnobMath.angle(0.5f, false), 270f) && near(KnobMath.angle(0.5f, true), -90f), "half points straight up");
        check(near(KnobMath.angle(7f, false), KnobMath.angle(1f, false)) && KnobMath.clamp(Float.NaN) == 0f, "values clamp");
        check(KnobMath.delta(1, 0) == 1 && KnobMath.delta(0, -1) == 1 && KnobMath.delta(-1, 0) == -1 && KnobMath.delta(0, 1) == -1, "Up and Right raise, Down and Left lower");
        check(KnobMath.takes(KnobMath.KNOB, 1, 0) && KnobMath.takes(KnobMath.KNOB, 0, 1) && !KnobMath.takes(KnobMath.KNOB, 0, 0), "a knob takes all four");
        check(KnobMath.takes(KnobMath.BAR, 1, 0) && !KnobMath.takes(KnobMath.BAR, 0, 1) && KnobMath.takes(KnobMath.VERTICAL, 0, 1) && !KnobMath.takes(KnobMath.VERTICAL, 1, 0), "a bar takes its own two");
        KnobMath.Ease e = new KnobMath.Ease();
        e.set(0.5f, 0, 180, false);
        check(e.value(0) == 0.5f && !e.running(0), "the first value jumps");
        e.set(1f, 100, 180, false);
        check(e.value(100) == 0.5f && e.running(150) && e.value(190) > 0.5f && e.value(190) < 1f && e.value(280) == 1f, "later values glide");
        e.set(0f, 300, 180, true);
        check(e.value(300) == 0f && !e.running(300), "Reduce effects jumps");
    }

    private static void meters() {
        section("2.37 meters");
        byte[] stat = "cpu  10 0 10 70 10 0 0 0\ncpu0 1 1 1 1\n".getBytes();
        long[] t = new long[2];
        check(MeterMath.cpuTimes(stat, stat.length, t) && t[0] == 100 && t[1] == 80, "total and idle from /proc/stat");
        check(!MeterMath.cpuTimes("nope 1 2 3 4".getBytes(), 12, t) && !MeterMath.cpuTimes(null, 0, t), "junk is refused");
        check(MeterMath.cpuBusy(-1, 0, 100, 80) == -1f && near(MeterMath.cpuBusy(100, 80, 200, 130), 0.5f), "busy share between two readings");
        check(near(MeterMath.ownCpu(0, 1000, 1000, 4), 0.25f) && MeterMath.ownCpu(-1, 10, 1000, 4) == -1f, "Visor's own share");
        check(MeterMath.temperature(47000) == 47 && MeterMath.temperature(47) == 47 && MeterMath.temperature(0) == MeterMath.NO_TEMP && MeterMath.temperature(400000) == MeterMath.NO_TEMP, "temperatures that make sense");
        check(MeterMath.number("42000\n".getBytes(), 6) == 42000 && MeterMath.number("x".getBytes(), 1) == -1, "the zone file");
        check(MeterMath.share(1, 0) == 0f && near(MeterMath.share(1, 4), 0.25f), "shares");
    }

    private static void flyout() {
        section("2.37 flyout directions");
        for (int d = NoteFlyout.UP; d <= NoteFlyout.RIGHT; d++) {
            NoteFlyout f = new NoteFlyout();
            check(f.choice[d] == FlyoutMap.def(d) && f.actionFor(d) == NoteFlyout.actionOf(d), "default of " + d + " is the 2.36 mapping");
            check(FlyoutMap.choice(d, 99) == FlyoutMap.def(d) && FlyoutMap.choice(d, FlyoutMap.NOTHING) == FlyoutMap.NOTHING, "a bad saved value falls back");
        }
        check(FlyoutMap.name(FlyoutMap.MUTE).equals("MUTE 1 H") && FlyoutMap.action(FlyoutMap.NOTHING) == NoteGate.PASS, "names and actions");
        NoteFlyout f = new NoteFlyout();
        f.choice[NoteFlyout.UP] = FlyoutMap.DISMISS;
        f.choice[NoteFlyout.LEFT] = FlyoutMap.NOTHING;
        f.begin(0);
        check(f.press(NoteFlyout.LEFT, 100) == NoteFlyout.R_IGNORED && f.armed == NoteFlyout.NONE, "NOTHING can not be previewed");
        check(f.press(NoteFlyout.UP, 200) == NoteFlyout.R_PREVIEW && f.press(NoteFlyout.UP, 700) == NoteFlyout.R_CONFIRM, "the other keys still confirm");
        check(f.actionFor(f.confirmed) == NoteGate.DISMISS, "and do what was chosen");
        check(f.centerText(NoteFlyout.NONE).equals("PICK A DIRECTION") && f.centerText(NoteFlyout.UP).equals("DISMISS"), "the middle line");
        Arrays.fill(f.choice, FlyoutMap.NOTHING);
        check(f.centerText(NoteFlyout.NONE).equals("OK OPENS"), "all off: the line says what still works");
    }

    private static void centreAndLayout() {
        section("2.37 cross fade, rows and the saved layout");
        CrossText c = new CrossText();
        c.set("A", 0, false);
        check(c.in(100) > 0.4f && c.in(100) < 0.6f && c.running(100) && c.in(200) == 1f && !c.running(200), "200 ms cross fade");
        c.set("B", 300, false);
        check(c.before.equals("A") && c.now.equals("B") && c.in(300) == 0f, "the old line stays for the fade");
        c.set("B", 350, false);
        check(c.before.equals("A"), "the same text does not restart it");
        c.set("C", 400, true);
        check(c.in(400) == 1f && !c.running(400), "Reduce effects swaps at once");
        int[] s = CcLayout.starts(new int[]{2, 3, 1, 1});
        check(Arrays.equals(s, new int[]{0, 2, 5, 6, 7}), "row starts");
        check(CcLayout.shows(s, 5, 0, 1) && !CcLayout.shows(s, 4, 0, 1), "whole rows only");
        check(CcLayout.scrollTop(s, 5, -1, 3) == 0 && CcLayout.scrollTop(s, 5, 1, 1) == 0, "the strip and early rows show the top");
        check(CcLayout.scrollTop(s, 3, 3, 0) == 2, "scrolls down as little as needed");
        check(!CcModel.showDeckHome("com.nokoding.deck", "com.nokoding.deck") && CcModel.showDeckHome("com.google.tv", "com.nokoding.deck") && CcModel.showDeckHome(null, "com.nokoding.deck"), "VISOR HOME only when Visor is not the home app");
        CcPrefs old = CcPrefs.parse("v2|q.battery,q.media,q.volume,q.bright,q.mute,q.wifi,q.shot,q.sleep,y.setup,y.android|q.wifi,q.mute");
        check(old.order(CcModel.QUICK).get(0).id.equals("q.battery") && old.order(CcModel.QUICK).get(1).id.equals("q.volume") && old.order(CcModel.QUICK).get(2).id.equals("q.bright"), "a 2.36 layout keeps the boxes on top");
        check(old.order(CcModel.APPS).get(0).id.equals("a.meters"), "meters lead APPS");
        check(old.hidden("q.wifi") && old.order(CcModel.SYSTEM).get(1).id.equals("q.wifi") && !old.hidden("q.mute"), "a hidden tile stays hidden in its new section");
        check(CcPrefs.parse(old.save()).save().equals(old.save()) && old.save().startsWith("v3|"), "saved as v3");
    }

    private static void wiring() throws Exception {
        section("2.37 wiring");
        String dir = System.getProperty("deck.src");
        if (dir == null) return;
        File d = new File(dir);
        String qm = Tests232A.rd(new File(d, "QuickMenu.java")), home = Tests232A.rd(new File(d, "HomeActivity.java"));
        String hub = Tests232A.rd(new File(d, "NoteHub.java")), view = Tests232A.rd(new File(d, "NoteView.java"));
        check(qm.contains("setFocus(CcLayout.STRIP)"), "the control center opens on the strip");
        check(home.contains("p.select(tab, -1);"), "the test panel opens on the strip");
        check(qm.contains("meters.start(") && qm.contains("meters.stop()"), "meters run only while the menu is up");
        check(hub.contains("act(fly.actionFor(fly.confirmed))") && hub.contains("fly.choice[d] = flyChoice(d)"), "the confirm follows the mapping");
        check(view.contains("FlyoutArrowPlan.nudge("), "the card moves inward for the arrows");
        for (String row : new String[]{"FLYOUT UP", "FLYOUT DOWN", "FLYOUT LEFT", "FLYOUT RIGHT", "CONTROL CENTER VOLUME STYLE", "CONTROL CENTER BRIGHTNESS STYLE", "KNOB DIRECTION"}) {
            String h = RowHelp.of("settings", row);
            check(h != null && h.length() >= 12 && h.length() <= 150 && home.contains("new Panel.Row(\"" + row + "\")"), "row and help: " + row);
        }
    }
}
