package com.nokoding.deck;

import static com.nokoding.deck.LogicTests.check;
import static com.nokoding.deck.LogicTests.section;

/** 2.23 NOTE SCENE: the clock fit math with its clamp, and the card layout. */
final class Tests223D {
    private Tests223D() {}

    static void run() {
        section("2.23 NoteScene: clock fit with clamp, lines, cards");
        float[] o = new float[4];
        NoteScene.fit(100, 100, 200, 200, o);
        check(o[0] == 2 && o[1] == 2 && o[2] == 0 && o[3] == 0, "a square into a bigger square scales evenly");
        NoteScene.fit(100, 100, 200, 100, o);
        check(o[0] == 2 && o[1] == 1 && Math.abs(NoteScene.squash(o) - 2) < 1e-6 && o[2] == 0 && o[3] == 0, "a 1 to 2 stretch is allowed");
        NoteScene.fit(100, 100, 1000, 100, o);
        check(Math.abs(o[0] - 2.2f) < 1e-5 && Math.abs(o[1] - 1) < 1e-5 && Math.abs(NoteScene.squash(o) - 2.2f) < 1e-4, "the squash stops at 2.2: width scale " + o[0]);
        check(Math.abs(o[2] - (1000 - 100 * o[0]) / 2) < 1e-3 && o[3] == 0, "what is left over is centred");
        NoteScene.fit(100, 100, 100, 1000, o);
        check(Math.abs(o[1] - 2.2f) < 1e-5 && Math.abs(o[0] - 1) < 1e-5, "tall boxes clamp the same way");
        boolean inside = true, clamped = true;
        for (float bw = 50; bw < 2000; bw *= 1.3f) for (float bh = 50; bh < 2000; bh *= 1.3f) for (float nw = 30; nw < 400; nw *= 1.7f) {
            NoteScene.fit(nw, 90, bw, bh, o);
            inside &= nw * o[0] <= bw + 1e-2 && 90 * o[1] <= bh + 1e-2 && o[2] >= -1e-3 && o[3] >= -1e-3 && o[2] + nw * o[0] <= bw + 1e-2 && o[3] + 90 * o[1] <= bh + 1e-2;
            clamped &= NoteScene.squash(o) <= NoteScene.MAX_SQUASH + 1e-3;
        }
        check(inside && clamped, "over a grid of sizes the line always stays in its box and never squashes past 2.2");
        NoteScene.fit(0, 10, 10, 10, o);
        check(o[0] == 0 && o[1] == 0, "a zero size gives scale 0");
        NoteScene.fit(10, 10, -1, 10, o);
        check(o[0] == 0, "a negative box gives scale 0");
        NoteScene.fit(Float.NaN, 10, 10, 10, o);
        check(o[0] == 0, "NaN gives scale 0");
        check(NoteScene.squash(new float[]{0, 0, 0, 0}) == 1, "squash of nothing is 1");
        float[] box = new float[4];
        NoteScene.clockBox(1920, 1080, 1f, box);
        check(box[0] == 72 && box[1] == 72 && box[3] == 936 && box[2] > 800 && box[0] + box[2] < 960, "the clock box is the left half with margins: " + box[2]);
        float[] ln = new float[8];
        NoteScene.lines(box, 1f, ln);
        check(ln[3] == ln[7] && ln[5] == ln[1] + ln[3] + 28 && ln[1] + ln[3] <= ln[5] && ln[5] + ln[7] <= box[1] + box[3] + 1e-3, "hours over minutes, same height, a gap between, inside the box");
        check(NoteScene.hourText(0, true).equals("00") && NoteScene.hourText(9, true).equals("09") && NoteScene.hourText(0, false).equals("12") && NoteScene.hourText(13, false).equals("1") && NoteScene.hourText(12, false).equals("12") && NoteScene.hourText(23, true).equals("23"), "hour text in both formats");
        check(NoteScene.minuteText(5).equals("05") && NoteScene.minuteText(41).equals("41"), "minute text");
        float[] cards = new float[40];
        int n = NoteScene.sceneCards(1920, 1080, 1f, 5, cards);
        check(n == 5 && cards[0] >= 960 && cards[2] > 700 && cards[0] + cards[2] <= 1920 - 72 + 1e-3, "five scene cards sit in the right half");
        boolean order = true;
        for (int i = 1; i < n; i++) order &= cards[i * 4 + 1] > cards[(i - 1) * 4 + 1] + cards[(i - 1) * 4 + 3] - 1e-3;
        check(order && cards[1] >= 72 - 1e-3 && cards[(n - 1) * 4 + 1] + cards[(n - 1) * 4 + 3] <= 1080 - 72 + 1e-2, "stacked top to bottom without overlap, inside the margins");
        check(NoteScene.sceneCards(1920, 1080, 1f, 2, cards) == 2 && NoteScene.sceneCards(1920, 300, 1f, 5, cards) < 5 && NoteScene.sceneCards(1920, 100, 1f, 5, cards) == 0, "fewer cards when the screen is short");
        check(NoteScene.sceneCards(1920, 1080, 1f, 0, cards) == 0, "no cards");
        int t = NoteScene.toastCards(1920, 1080, 1f, false, 5, cards);
        check(t == 5 && cards[1] == 40 && cards[0] + cards[2] == 1920 - 40 && cards[5] > cards[1], "toasts: top right, newest at the corner, next ones below");
        t = NoteScene.toastCards(1920, 1080, 1f, true, 3, cards);
        check(t == 3 && cards[1] + cards[3] == 1080 - 40 && cards[5] < cards[1], "toasts at the bottom right: newest at the corner, next ones above");
        float[] ex = new float[4];
        NoteScene.expandedCard(1920, 1080, 1f, false, false, ex);
        check(ex[0] + ex[2] == 1920 - 40 && ex[1] == 40, "the expanded card opens at the toast corner");
        NoteScene.expandedCard(1920, 1080, 1f, false, true, ex);
        check(ex[0] >= 960 && ex[1] > 0 && ex[1] + ex[3] < 1080, "in the scene it opens in the right half, centred");
        NoteScene.fit(100, 100, 200, 200, o);
        float[] big = new float[4];
        NoteScene.clockBox(3840, 2160, 2f, big);
        check(big[0] == 144 && big[3] == 2160 - 288, "the layout scales with the screen");
        section("2.23 control center: the NOTIFICATIONS section");
        check(CcModel.NOTES == 3 && CcModel.COUNT == 4 && CcModel.SECTION_NAMES[CcModel.NOTES].equals("NOTIFICATIONS"), "the last section is NOTIFICATIONS");
        check(CcModel.byId("n.dnd").kind == CcModel.TOGGLE && CcModel.byId("n.clear").kind == CcModel.BUTTON && CcModel.byId("n.header").kind == CcModel.HEADER, "tiles: do not disturb, clear all, header");
        CcPrefs old = CcPrefs.parse("v1|q.mute,q.volume|q.mute");
        check(old.visible(CcModel.NOTES).size() == 3, "a saved layout from before 2.23 still shows the new section");
        CcPrefs hid = CcPrefs.parse(CcPrefs.defaults().save());
        check(!CcPrefs.canHide("n.header") && CcPrefs.canHide("n.dnd") && hid.visible(CcModel.NOTES).size() == 3, "the header cannot be hidden");
        check(PsGate.NOTE_DELETE != PsGate.SWALLOW && PsGate.consumes(PsGate.NOTE_DELETE), "Square has its own action and is taken");
        section("2.23 guards: the notify commands are the same in the scripts, the adb doc and the README, and the new screens are wired");
        String dir = System.getProperty("deck.src");
        if (dir != null) {
            try {
                java.io.File deck = new java.io.File(dir, "../../../..");
                String sa = rd(new java.io.File(deck, "tools/setup-all.sh")), ia = rd(new java.io.File(deck, "tools/install-all.sh"));
                String adb = rd(new java.io.File(deck, "../docs/adb-commands.md")), readme = rd(new java.io.File(deck, "../README.md"));
                String nd = rd(new java.io.File(deck, "../docs/notifications.md"));
                String l = "com.nokoding.deck/com.nokoding.deck.DeckNoteService";
                String c1 = "cmd notification allow_listener " + l, c2 = "appops set com.nokoding.deck TURN_SCREEN_ON allow";
                check(sa.contains("LISTENER=" + l) && sa.contains("allow_listener \"$LISTENER\"") && sa.contains("TURN_SCREEN_ON allow"), "setup-all.sh has a notify group with both commands");
                check(adb.contains(c1) && adb.contains(c2) && readme.contains(c1) && readme.contains(c2) && nd.contains(c1) && nd.contains(c2), "the two commands are the same in the adb doc, the README and notifications.md");
                check(ia.contains("TURN_SCREEN_ON") && sa.contains("disallow_listener") && sa.contains("TURN_SCREEN_ON default"), "install-all.sh says it, and undo takes both back");
                check(readme.contains("](docs/notifications.md)") && nd.indexOf((char) 8212) < 0 && nd.indexOf((char) 8211) < 0 && readme.indexOf((char) 8212) < 0, "README links notifications.md and neither has a dash character");
                check(nd.contains("POST /pair") && nd.contains("X-Visor-Token") && nd.contains("not encrypted") && nd.contains("visorlink://pair"), "notifications.md has the protocol and says it is not encrypted");
                String home = rd(new java.io.File(dir, "HomeActivity.java"));
                check(home.contains("new PairView(") && home.contains("new KeyPickView(") && home.contains("NoteHub.P_ON") && home.contains("hub.wakeTest()") && home.contains("hub.sleepTest()"), "Setup opens the pairing screen and the key picker and runs the two tests");
                String ps = rd(new java.io.File(dir, "PsService.java"));
                check(ps.contains("PsGate.NOTE_DELETE") && ps.contains("q.optionsKey()") && ps.contains("gotoSection(CcModel.NOTES)"), "the overlay wires Square, Options and the list shortcut");
                check(rd(new java.io.File(dir, "CcHost.java")).contains("\"n.dnd\"") && rd(new java.io.File(dir, "CcHost.java")).contains("\"n.clear\""), "the control center host handles its two notification tiles");
            } catch (java.io.IOException e) {
                check(false, "reading the sources failed: " + e);
            }
        }
    }

    private static String rd(java.io.File f) throws java.io.IOException {
        return new String(java.nio.file.Files.readAllBytes(f.toPath()), java.nio.charset.StandardCharsets.UTF_8);
    }
}
