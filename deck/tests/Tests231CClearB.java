package com.nokoding.deck;

import static com.nokoding.deck.LogicTests.check;
import static com.nokoding.deck.LogicTests.section;

/** 2.31 clear animation: source guards for the wiring, the row and the docs. */
final class Tests231CClearB {
    private Tests231CClearB() {}

    private static String rd(java.io.File f) throws Exception {
        return new String(java.nio.file.Files.readAllBytes(f.toPath()), java.nio.charset.StandardCharsets.UTF_8);
    }

    static void run() {
        String dir = System.getProperty("deck.src");
        if (dir == null) return;
        try {
            section("2.31 guard: every dismiss path runs the clear animation");
            java.io.File src = new java.io.File(dir);
            String hub = rd(new java.io.File(src, "NoteHub.java")), view = rd(new java.io.File(src, "NoteView.java")), qm = rd(new java.io.File(src, "QuickMenu.java")), home = rd(new java.io.File(src, "HomeActivity.java"));
            check(hub.contains("beginClear(") && hub.contains("clear.finish()"), "the hub starts the run and any key finishes it");
            int n = 0, at = 0;
            while ((at = hub.indexOf("beginClear(", at)) >= 0) { n++; at++; }
            check(n >= 5, "the single dismiss, delete, mute, CLEAR and do not disturb all start it (" + (n - 1) + " calls)");
            check(view.contains("NoteClear") && view.contains("ghost"), "the card view draws the leaving cards and closes the stack up");
            check(qm.contains("NoteClear") && qm.contains("drawNoteGhost"), "the control center list draws the leaving notes and closes the list up");
            check(home.contains("Row(\"CLEAR ANIMATION\")") && RowHelp.of("notes", "CLEAR ANIMATION") != null && home.contains("Row(\"PREVIEW CLEAR\")") && RowHelp.of("notes", "PREVIEW CLEAR") != null, "Setup has CLEAR ANIMATION and PREVIEW CLEAR with help sentences");
            String t = rd(new java.io.File(src, "NoteClear.java"));
            check(t.indexOf('—') < 0 && t.indexOf('–') < 0, "no dash characters in NoteClear");
        } catch (Exception e) {
            check(false, "reading the sources failed: " + e);
        }
    }
}
