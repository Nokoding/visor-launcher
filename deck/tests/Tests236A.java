package com.nokoding.deck;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** 2.36: the Setup tree, the new version note, the adb auto reconnect, and the wiring of all of them. */
final class Tests236A {
    private Tests236A() {}

    private static void section(String s) { LogicTests.section(s); }
    private static void check(boolean ok, String name) { LogicTests.check(ok, name); }

    static void run() throws IOException {
        tree();
        ping();
        reconnect();
        wiring();
    }

    private static List<String> rows(String screen) { return Arrays.asList(SetupMap.rows(screen)); }

    private static void tree() {
        section("2.36 Setup tree");
        check(Arrays.equals(SetupMap.TAB_NAMES, new String[]{"CONTROLS", "APPS AND GAMES", "SYSTEM"}) && SetupMap.TOPS.length == 3, "three tabs, in order");
        check(rows("system").equals(Arrays.asList("LOOK", "SOUND AND FEEL", "PHONE LINK", "NOTIFICATIONS", "CASTING", "UPDATES", "ADB LAB", "TESTS", "ADVANCED", "VERSION", "TUTORIAL")),
                "SYSTEM in order, VERSION then TUTORIAL last");
        boolean advLast = true, known = true, once = true, back = true;
        String bad = "";
        Map<String, String> seen = new HashMap<>();
        for (String s : SetupMap.SCREENS) {
            List<String> r = rows(s);
            if (r.isEmpty()) known = false;
            int a = r.indexOf("ADVANCED");
            if (a >= 0 && !"system".equals(s) && a != r.size() - 1) advLast = false;
            for (String id : r) {
                if (id.equals("ADVANCED")) continue;
                if (seen.containsKey(id) && !id.equals("PHONE LINK") && !id.equals("AIRPLAY") && !id.equals("TESTS")) { once = false; bad += " " + id; }
                seen.put(id, s);
            }
            String parent = SetupMap.parent(s), opener = SetupMap.opener(s);
            if (SetupMap.tab(s) >= 0) back &= parent == null && opener == null;
            else back &= parent != null && opener != null && rows(parent).contains(opener) && !SetupMap.title(s).isEmpty();
        }
        check(known, "every screen has rows");
        check(advLast, "ADVANCED is the last row of its screen, except in SYSTEM");
        check(once, "no row is on two screens:" + bad);
        check(back, "every screen under a tab has a title and Back lands on a real row");
        check("system".equals(SetupMap.screenOf("PHONE LINK")) && "ctladv".equals(SetupMap.screenOf("EXPAND KEY")) && "testmenu".equals(SetupMap.screenOf("GYRO TEST"))
                && SetupMap.screenOf("ADVANCED") == null && SetupMap.screenOf("NO SUCH ROW") == null, "screenOf finds a row's screen");
        for (String gone : new String[]{"REDUCE EFFECTS IS ON", "PACKS", "PS MENU", "REMOTE KEY CHECK", "HOME KEY CHECK", "GRANT MYSELF", "SETUP MYSELF", "DEFAULT HOME APP",
                "OPEN GOOGLE TV HOME", "HOME ADB COMMANDS"}) check(!seen.containsKey(gone), gone + " is not a loose Setup row");
        check(seen.containsKey("OVERLAY SERVICE") && seen.containsKey("RESTORE DISPLAY"), "one overlay service row and one RESTORE DISPLAY");
        check(rows("controls").size() <= 11 && rows("apps").size() <= 8 && rows("look").size() <= 14 && rows("notes").size() <= 11, "the normal screens stay short");
    }

    private static void ping() {
        section("2.36 new version note");
        check(UpdatePing.due(true, "2.37", "", true, false), "a newer version is announced");
        check(UpdatePing.due(true, "2.38", "2.37", true, false), "and the one after it");
        check(!UpdatePing.due(true, "2.37", "2.37", true, false), "once per version");
        check(!UpdatePing.due(false, "2.37", "", true, false) && !UpdatePing.due(true, "", "", true, false) && !UpdatePing.due(true, null, "", true, false), "nothing newer, nothing said");
        check(!UpdatePing.due(true, "2.37", "", true, true) && !UpdatePing.due(true, "2.37", "", false, false), "not during do not disturb or with notes off");
        check("VISOR 2.37 IS OUT. YOU HAVE 2.36. OK OPENS UPDATES".equals(UpdatePing.text("2.37", "2.36")), "the wording");
        NoteModel.Note n = UpdatePing.note("com.nokoding.deck", "2.37", "2.36", 1000L);
        check(UpdatePing.isPing(n) && !UpdatePing.isPing(null), "the note is recognised");
    }

    private static void reconnect() {
        section("2.36 adb auto reconnect");
        check(AdbReconnect.paired(true, true, "192.168.1.5:5555") && !AdbReconnect.paired(false, true, "192.168.1.5:5555")
                && !AdbReconnect.paired(true, false, "192.168.1.5:5555") && !AdbReconnect.paired(true, true, ""), "paired needs a client, a key and a saved connection");
        check("192.168.1.5".equals(AdbReconnect.host("192.168.1.5:5555")) && AdbReconnect.port("192.168.1.5:5555") == 5555
                && AdbReconnect.port("junk") <= 0, "host and port of the saved connection");
        check(AdbReconnect.cooledDown(0, 1000) && !AdbReconnect.cooledDown(1000, 2000) && AdbReconnect.cooledDown(1000, 1000 + AdbReconnect.COOLDOWN_MS), "a failed try waits before the next");
        final List<String> log = new ArrayList<>();
        final int[] calls = {0};
        boolean r = AdbReconnect.run("192.168.1.5:5555", "192.168.1.5", (h, p) -> { calls[0]++; return AdbResult.failed("NO"); }, ms -> {}, log::add);
        check(!r && calls[0] == AdbReconnect.MAX_TRIES && log.size() == 1 && log.get(0).contains("GAVE UP"), "gives up after the cap and logs it once: " + calls[0] + " " + log);
        log.clear();
        calls[0] = 0;
        r = AdbReconnect.run("192.168.1.5:5555", "192.168.1.5", (h, p) -> ++calls[0] == 2 ? AdbResult.ok("YES") : AdbResult.failed("NO"), ms -> {}, log::add);
        check(r && calls[0] == 2 && log.get(0).contains("TRY 2"), "stops at the first success");
    }

    private static String src(String dir, String f) throws IOException {
        return new String(Files.readAllBytes(new File(dir, f).toPath()), StandardCharsets.UTF_8);
    }

    private static void wiring() throws IOException {
        section("2.36 wiring");
        String dir = System.getProperty("deck.src");
        if (dir == null) return;
        String home = src(dir, "HomeActivity.java"), up = src(dir, "UpdateService.java");
        boolean cases = true;
        String miss = "";
        for (String s : SetupMap.SCREENS) {
            for (String id : SetupMap.rows(s)) {
                if (id.equals("*BUTTONS") || id.equals("ADVANCED")) continue;
                if (!home.contains("case \"" + id + "\":") || !home.contains("new Panel.Row(\"" + id + "\")")) { cases = false; miss += " " + id; }
            }
            if (SetupMap.tab(s) < 0 && !home.contains("new Panel(this, \"" + s + "\"")) { cases = false; miss += " panel:" + s; }
        }
        check(cases, "HomeActivity builds every row and screen of the tree:" + miss);
        check(up.contains("UpdatePing.due(") && up.contains("UpdatePing.PREF_SAID") && up.contains("postCard()"), "the updater posts the note and keeps its card");
        check(src(dir, "NoteHub.java").contains("UpdatePing.isPing(n)") && home.contains("case DeckCmd.OPEN_UPDATES:") && DeckCmd.parse("open_updates") == DeckCmd.OPEN_UPDATES, "OK on the note opens UPDATES");
        check(home.contains("AdbAutoConnect.onStart(this)") && src(dir, "Closer.java").contains("AdbAutoConnect.ensure(app)") && src(dir, "CcHost.java").contains("AdbAutoConnect.ensure(app)"),
                "reconnect on start, before a full close and before a radio switch");
        check(src(dir, "PerfRunner.java").contains("Closer.all(") && src(dir, "CcHost.java").contains("Closer.all(") && home.contains("PerfRunner.closeOthers("), "performance mode, Setup and the control center share one close");
    }
}
