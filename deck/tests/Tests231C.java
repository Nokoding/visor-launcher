package com.nokoding.deck;

import static com.nokoding.deck.LogicTests.check;
import static com.nokoding.deck.LogicTests.section;

/** 2.23.1 stage 3: the ACTION STYLE FLYOUT state machine, its key gate and its geometry. */
final class Tests231C {
    private Tests231C() {}

    static void run() {
        section("2.23.1 flyout: state machine");
        NoteFlyout f = new NoteFlyout();
        check(!f.active && f.armed == NoteFlyout.NONE, "starts closed");
        check(f.press(NoteFlyout.UP, 10) == NoteFlyout.R_IGNORED && f.cancel(10) == NoteFlyout.R_IGNORED, "keys do nothing while it is closed");
        check(f.begin(100) == NoteFlyout.R_OPENED && f.active && f.armed == NoteFlyout.NONE && f.openedAt == 100, "the expand key opens it with nothing armed");
        check(f.press(NoteFlyout.UP, 200) == NoteFlyout.R_PREVIEW && f.armed == NoteFlyout.UP && f.active, "the first press of a direction previews it");
        check(f.press(NoteFlyout.UP, 300) == NoteFlyout.R_CONFIRM && f.confirmed == NoteFlyout.UP && !f.active && f.armed == NoteFlyout.NONE, "the same direction again confirms and closes");
        check(NoteFlyout.actionOf(f.confirmed) == NoteGate.OPEN, "Up confirms OPEN APP");
        f.begin(1000);
        check(f.press(NoteFlyout.LEFT, 1100) == NoteFlyout.R_PREVIEW && f.press(NoteFlyout.RIGHT, 1200) == NoteFlyout.R_PREVIEW && f.armed == NoteFlyout.RIGHT && f.active,
                "a different direction moves the preview, it does not confirm");
        check(f.press(NoteFlyout.LEFT, 1300) == NoteFlyout.R_PREVIEW && f.armed == NoteFlyout.LEFT, "and moving back previews again");
        check(f.press(NoteFlyout.LEFT, 1400) == NoteFlyout.R_CONFIRM && NoteFlyout.actionOf(f.confirmed) == NoteGate.MUTE, "Left twice is MUTE 1 H");
        f.begin(2000);
        f.press(NoteFlyout.DOWN, 2100);
        check(f.press(NoteFlyout.DOWN, 2200) == NoteFlyout.R_CONFIRM && NoteFlyout.actionOf(f.confirmed) == NoteGate.DISMISS, "Down twice is DISMISS");
        f.begin(3000);
        f.press(NoteFlyout.RIGHT, 3100);
        check(f.press(NoteFlyout.RIGHT, 3200) == NoteFlyout.R_CONFIRM && NoteFlyout.actionOf(f.confirmed) == NoteGate.MENU, "Right twice is APP MENU");
        f.begin(4000);
        f.press(NoteFlyout.UP, 4100);
        check(f.cancel(4200) == NoteFlyout.R_CANCEL && !f.active && f.armed == NoteFlyout.NONE, "Back cancels, with or without a preview");
        f.begin(5000);
        check(f.cancel(5100) == NoteFlyout.R_CANCEL && !f.active, "Back cancels an open flyout with nothing armed");
        f.begin(6000);
        f.press(NoteFlyout.UP, 6100);
        f.cancel(6200);
        f.begin(6300);
        check(f.press(NoteFlyout.UP, 6400) == NoteFlyout.R_PREVIEW, "after a cancel the preview starts again: one press never confirms");
        check(NoteFlyout.actionOf(NoteFlyout.NONE) == NoteGate.PASS && NoteFlyout.actionOf(9) == NoteGate.PASS, "no direction, no action");
        check(f.press(0, 6500) == NoteFlyout.R_IGNORED && f.press(5, 6500) == NoteFlyout.R_IGNORED, "a bad direction is ignored");
        f.begin(7000);
        check(!f.idle(7000 + 11999, 12000) && f.idle(7000 + 12000, 12000), "an idle flyout times out after 12 s");
        f.press(NoteFlyout.UP, 8000);
        check(!f.idle(8000 + 11999, 12000), "a key restarts the idle time");
        f.reset(9000);
        check(!f.active && f.closing(9000 + NoteFlyout.CLOSE_MS - 1) && !f.closing(9000 + NoteFlyout.CLOSE_MS), "reset closes it, the spring back runs for 160 ms");
        check(f.closedArmed == NoteFlyout.UP, "the closing frames know what was previewed");
        check(NoteFlyout.dirOfKey(NoteGate.UP) == NoteFlyout.UP && NoteFlyout.dirOfKey(NoteGate.RIGHT) == NoteFlyout.RIGHT && NoteFlyout.dirOfKey(NoteGate.CENTER) == NoteFlyout.NONE, "key to direction");
        check(NoteFlyout.status(NoteFlyout.NONE).contains("BACK CANCELS") && NoteFlyout.status(NoteFlyout.LEFT).contains("LEFT AGAIN: MUTE 1 H"), "the status text names the action and the repeat");
        check(NoteFlyout.ACTION_NAMES[1].equals("OPEN APP") && NoteFlyout.ACTION_NAMES[2].equals("DISMISS") && NoteFlyout.ACTION_NAMES[3].equals("MUTE 1 H") && NoteFlyout.ACTION_NAMES[4].equals("APP MENU"), "the four action names");

        section("2.23.1 flyout: the key gate");
        int cen = NoteGate.CENTER;
        check(NoteGate.decide(cen, false, true, false, true, true, cen, false, false) == NoteGate.FLY_OPEN, "the expand key opens the flyout");
        check(NoteGate.decide(NoteGate.UP, false, true, false, true, true, cen, false, false) == NoteGate.PASS, "flyout closed: D-pad keys still go to the app");
        check(NoteGate.decide(NoteGate.MODE, true, true, false, false, true, cen, false, false) == NoteGate.FLY_OPEN, "2.40: the PS button opens the flyout for a pad");
        boolean ok = true;
        int[][] want = {{NoteGate.UP, NoteGate.FLY_UP}, {NoteGate.DOWN, NoteGate.FLY_DOWN}, {NoteGate.LEFT, NoteGate.FLY_LEFT}, {NoteGate.RIGHT, NoteGate.FLY_RIGHT},
                {cen, NoteGate.OPEN}, {NoteGate.ENTER, NoteGate.OPEN}, {NoteGate.NUMPAD_ENTER, NoteGate.OPEN}, {NoteGate.BACK, NoteGate.FLY_CANCEL}, {NoteGate.ESCAPE, NoteGate.FLY_CANCEL}};
        for (int[] w : want) ok &= NoteGate.decide(w[0], false, true, false, false, true, cen, false, true) == w[1];
        check(ok, "FLYOUT open: the four directions, OK and Back are taken");
        boolean rest = true;
        for (int c = 1; c < 400; c++) {
            boolean mine = c == NoteGate.UP || c == NoteGate.DOWN || c == NoteGate.LEFT || c == NoteGate.RIGHT || c == cen || c == NoteGate.ENTER || c == NoteGate.NUMPAD_ENTER || c == NoteGate.BACK || c == NoteGate.ESCAPE;
            if (!mine) rest &= NoteGate.decide(c, false, true, false, false, true, cen, false, true) == NoteGate.PASS;
        }
        check(rest, "FLYOUT open: volume, home, menu, media and every other key still go to the app");
        check(NoteGate.decide(NoteGate.BACK, false, true, false, true, true, cen, true, true) == NoteGate.FLY_CANCEL, "in the scene the first Back cancels the flyout");
        check(NoteGate.decide(NoteGate.BACK, false, true, false, true, true, cen, true, false) == NoteGate.LEAVE, "and the second Back leaves the scene");
        check(NoteGate.decide(NoteGate.UP, false, false, false, true, true, cen, false, true) == NoteGate.PASS, "nothing on screen, nothing taken");
        check(NoteGate.decide(82, false, true, false, false, true, 82, false, true) == NoteGate.OPEN, "a learned expand key opens the app from the flyout too");
        check(NoteGate.decide(NoteGate.A, true, true, false, true, true, cen, false, true) == NoteGate.FLY_A, "pad A in an open flyout confirms (FLY_A)");
        NoteGate g = new NoteGate();
        check(g.onKey(cen, true, 0, false, true, false, true, true) == NoteGate.FLY_OPEN && g.eaten(cen), "the gate takes the expand key down");
        check(g.onKey(cen, false, 0, false, true, false, true, true) == NoteGate.SWALLOW, "and its up");
        g.flyActive = true;
        check(g.onKey(NoteGate.RIGHT, true, 0, false, true, false, true, true) == NoteGate.FLY_RIGHT && g.onKey(NoteGate.RIGHT, true, 1, false, true, false, true, true) == NoteGate.SWALLOW
                && g.onKey(NoteGate.RIGHT, false, 0, false, true, false, true, true) == NoteGate.SWALLOW, "a taken direction takes its repeats and its up too");
        check(NoteGate.NAMES.length == NoteGate.FLY_A + 1 && NoteGate.NAMES[NoteGate.FLY_CANCEL].equals("FLY_CANCEL") && NoteGate.NAMES[NoteGate.FLY_OPEN].equals("FLY_OPEN"), "the new actions have names for the key log");
        check(NoteGate.decide(NoteGate.BACK, false, true, true, true, true, cen, false, true) == NoteGate.COLLAPSE, "an expanded card (opened from APP MENU) still collapses with Back");

        section("2.23.1 flyout: slide, tilt and layout");
        float[] s = new float[2];
        NoteFlyout.side(NoteFlyout.UP, s);
        check(s[0] == 0 && s[1] == -1, "Up hints come from above");
        NoteFlyout.side(NoteFlyout.DOWN, s);
        check(s[0] == 0 && s[1] == 1, "Down hints come from below");
        NoteFlyout.side(NoteFlyout.LEFT, s);
        check(s[0] == -1 && s[1] == 0, "Left hints come from the left");
        NoteFlyout.side(NoteFlyout.RIGHT, s);
        check(s[0] == 1 && s[1] == 0, "Right hints come from the right");
        check(NoteFlyout.slide(NoteFlyout.UP, 100, 100, false) == 0f && NoteFlyout.slide(NoteFlyout.UP, 100 + NoteFlyout.SLIDE_MS, 100, false) == 1f, "a hint starts outside and ends in place");
        check(NoteFlyout.slide(NoteFlyout.LEFT, 100 + NoteFlyout.STAGGER_MS * 3, 100, false) == 0f, "the last hint starts after the others");
        check(NoteFlyout.slide(NoteFlyout.LEFT, 100 + NoteFlyout.STAGGER_MS * 3 + NoteFlyout.SLIDE_MS, 100, false) == 1f, "and finishes after them");
        float prev = 0f;
        boolean mono = true;
        for (long t = 100; t <= 100 + NoteFlyout.SLIDE_MS; t += 10) {
            float v = NoteFlyout.slide(NoteFlyout.UP, t, 100, false);
            mono &= v >= prev;
            prev = v;
        }
        check(mono, "a hint only moves forward");
        check(NoteFlyout.slide(NoteFlyout.DOWN, 100, 100, true) == 1f && NoteFlyout.slideDone(100, 100, true), "Reduce effects: the hints are there at once");
        check(!NoteFlyout.slideDone(100, 100, false) && NoteFlyout.slideDone(100 + NoteFlyout.SLIDE_MS + 3 * NoteFlyout.STAGGER_MS, 100, false), "the slide is done after the last hint");
        float[] tt = new float[2];
        NoteFlyout.tiltTarget(NoteFlyout.UP, false, tt);
        check(tt[0] == 0 && tt[1] == 1, "Up tilts the top edge away (2.43.1)");
        NoteFlyout.tiltTarget(NoteFlyout.DOWN, false, tt);
        check(tt[0] == 0 && tt[1] == -1, "Down tilts the bottom edge away (2.43.1)");
        NoteFlyout.tiltTarget(NoteFlyout.RIGHT, false, tt);
        check(tt[0] == 1 && tt[1] == 0, "Right tilts the right edge");
        NoteFlyout.tiltTarget(NoteFlyout.LEFT, false, tt);
        check(tt[0] == -1 && tt[1] == 0, "Left tilts the left edge");
        NoteFlyout.tiltTarget(NoteFlyout.LEFT, true, tt);
        check(tt[0] == 0 && tt[1] == 0, "Reduce effects: no tilt");
        NoteFlyout.tiltTarget(NoteFlyout.NONE, false, tt);
        check(tt[0] == 0 && tt[1] == 0, "nothing armed, no tilt");
    }
}
