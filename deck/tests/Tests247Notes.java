package com.nokoding.deck;

/** 2.47 section 3: the flyout on a note of the control center's NOTIFICATIONS list. */
final class Tests247Notes {
    private Tests247Notes() {}

    private static void check(boolean ok, String name) { LogicTests.check(ok, name); }

    static void run() {
        LogicTests.section("2.47 the flyout on a note in the list");
        long keep = NoteListPlan.KEEP;
        check(NoteListPlan.endIn(true, true, false, false, 1000, 0, 0) == keep, "open flyout stays");
        check(NoteListPlan.endIn(true, false, true, false, 1000, 0, 0) == keep, "a voice reply keeps it");
        check(NoteListPlan.endIn(true, false, false, true, 1000, 0, 0) == keep, "the APP MENU keeps it");
        check(NoteListPlan.endIn(false, true, true, true, 1000, 0, 0) == 0, "a note that is gone ends it at once");
        check(NoteListPlan.endIn(true, false, false, false, 1000, 1000, 0) == NoteFlyout.CLOSE_MS, "Back waits for the spring back");
        check(NoteListPlan.endIn(true, false, false, false, 1000, 1000, 3500) == 2500, "a message is read before it leaves");
        check(NoteListPlan.endIn(true, false, false, false, 9000, 1000, 3500) == 0, "then it ends");

        boolean[] notes = {false, false, true, true, true};
        check(NoteListPlan.step(notes, 2, 1) == 3 && NoteListPlan.step(notes, 4, -1) == 3, "up and down step through the notes");
        check(NoteListPlan.step(notes, 2, -1) == -1 && NoteListPlan.step(notes, 4, 1) == -1, "and stop at the ends, never on a tile above");

        check(NoteListPlan.toFlyout(true, true, false), "a press goes to a busy flyout");
        check(!NoteListPlan.toFlyout(true, false, false), "with no flyout open the menu gets it");
        check(NoteListPlan.toFlyout(true, false, true) && NoteListPlan.toFlyout(false, false, true), "repeats and the release follow the press");
        check(!NoteListPlan.toFlyout(false, true, false), "the release of the OK that opened it stays with the menu");

        float[] at = new float[2];
        NoteListPlan.place(1920, 1080, 560, 160, 1500, 500, 30, at);
        check(at[0] == 1220 && at[1] == 420, "the card sits over its row");
        NoteListPlan.place(1920, 1080, 900, 520, 1700, 1050, 30, at);
        check(at[0] == 990 && at[1] == 530, "and never leaves the screen");

        // the same state machine as the pop up: two presses of a direction
        NoteFlyout f = new NoteFlyout();
        f.begin(0);
        check(f.press(NoteFlyout.LEFT, 10) != NoteFlyout.R_CONFIRM && f.press(NoteFlyout.LEFT, 20) == NoteFlyout.R_CONFIRM, "preview, then confirm");

        String hub = Tests247Notes.source("NoteHub.java"), menu = Tests247Notes.source("QuickMenu.java"), svc = Tests247Notes.source("PsService.java");
        if (hub != null && menu != null && svc != null) {
            check(menu.contains("case K_NOTE: openNoteFly(it.note)") && menu.contains("nh.listOpen(n, noteList)"), "OK on a note opens the flyout");
            check(hub.contains("act(NoteGate.FLY_OPEN);") && !menu.contains("new NoteFlyout"), "the pop up's own flyout is reused, not copied");
            check(svc.contains("lh.listKey(e, InputWatch.padKey(e))"), "the service gives the flyout its keys while the menu is open");
            check(menu.contains("endNoteFly();"), "closing the menu ends the flyout");
        }
    }

    static String source(String file) {
        String dir = System.getProperty("deck.src");
        if (dir == null) return null;
        try {
            return new String(java.nio.file.Files.readAllBytes(java.nio.file.Paths.get(dir, file)), java.nio.charset.StandardCharsets.UTF_8);
        } catch (java.io.IOException e) {
            LogicTests.check(false, "cannot read " + file);
            return null;
        }
    }
}
