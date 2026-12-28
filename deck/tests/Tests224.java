package com.nokoding.deck;

import static com.nokoding.deck.LogicTests.check;
import static com.nokoding.deck.LogicTests.section;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

/** 2.24 remote mode UI pass: the pure decisions (RemoteUi, RemoteCcKey) and the guards that keep the gamepad UI as it was. */
final class Tests224 {
    private Tests224() {}

    static String src(String name) throws Exception {
        String dir = System.getProperty("deck.src");
        return new String(Files.readAllBytes(new File(dir, name).toPath()), StandardCharsets.UTF_8);
    }

    static void run() {
        try {
            keyHold();
            live();
            sections();
            padOnly();
            hints();
            psGate();
            guards();
        } catch (Exception e) {
            check(false, "2.24 tests threw " + e);
        }
    }

    static void keyHold() {
        section("2.24 RemoteCcKey: hold a remote key to open the control center");
        check(RemoteCcKey.matches(RemoteCcKey.MENU, 82) && !RemoteCcKey.matches(RemoteCcKey.MENU, 4) && !RemoteCcKey.matches(RemoteCcKey.OFF, 82), "Menu matches Menu only, OFF matches nothing");
        check(RemoteCcKey.matches(RemoteCcKey.ASSIST, 219) && RemoteCcKey.matches(RemoteCcKey.ASSIST, 231) && RemoteCcKey.matches(RemoteCcKey.SETTINGS, 176) && RemoteCcKey.matches(RemoteCcKey.INFO, 165), "assistant (both codes), settings and info");
        check(RemoteCcKey.clamp(-3) == RemoteCcKey.DEFAULT && RemoteCcKey.clamp(99) == RemoteCcKey.DEFAULT && RemoteCcKey.DEFAULT == RemoteCcKey.MENU, "a bad saved value falls back to HOLD MENU");
        check(RemoteCcKey.NAMES.length == RemoteCcKey.COUNT && RemoteCcKey.cap(RemoteCcKey.OFF).isEmpty() && RemoteCcKey.cap(RemoteCcKey.MENU).equals("HOLD MENU"), "names and key caps line up with the choices");

        RemoteCcKey k = new RemoteCcKey();
        check(k.onKey(RemoteCcKey.MENU, 82, true, true, true, 1000) == RemoteCcKey.ARM && k.holding(), "first down of the chosen key arms the timer");
        check(!k.due(1300), "300 ms is not a hold");
        check(k.due(1000 + RemoteCcKey.HOLD_MS) && !k.due(2500), "after the hold time it fires once and not again");
        check(k.onKey(RemoteCcKey.MENU, 82, false, false, true, 2600) == RemoteCcKey.DISARM && k.takeUpFired() && !k.takeUpFired(), "the release after an opening hold is reported once, so Setup does not open too");

        k = new RemoteCcKey();
        k.onKey(RemoteCcKey.MENU, 82, true, true, true, 0);
        check(k.onKey(RemoteCcKey.MENU, 82, false, false, true, 200) == RemoteCcKey.DISARM && !k.takeUpFired() && !k.due(5000), "a short press arms and disarms and never opens the control center");
        k = new RemoteCcKey();
        check(k.onKey(RemoteCcKey.MENU, 82, true, true, false, 0) == RemoteCcKey.NONE && !k.holding(), "a gamepad press of the same code does not arm it");
        check(k.onKey(RemoteCcKey.OFF, 82, true, true, true, 0) == RemoteCcKey.NONE, "OFF never arms");
        check(k.onKey(RemoteCcKey.MENU, 4, true, true, true, 0) == RemoteCcKey.NONE, "another key never arms");
        check(k.onKey(RemoteCcKey.MENU, 82, true, true, true, 0) == RemoteCcKey.ARM && k.onKey(RemoteCcKey.MENU, 82, true, false, true, 100) == RemoteCcKey.NONE, "key repeats do not arm again");
        k.reset();
        check(!k.holding() && !k.due(99999), "reset forgets a held key");
        check(k.onKey(RemoteCcKey.MENU, 4, false, false, true, 0) == RemoteCcKey.NONE, "the release of an unrelated key is ignored");
    }

    static void live() {
        section("2.24 RemoteUi.live: the remote UI follows the last input and the setting");
        boolean was = RemoteUi.enabled;
        InputTrack.reset();
        RemoteUi.enabled = true;
        check(RemoteUi.live(), "before any input the remote UI is the default");
        InputTrack.note(InputMode.GAMEPAD, 7, "Pad", 0x501, 0x501, false, 0x054c, 96, false, 10);
        check(!RemoteUi.live(), "a gamepad press turns it off at once");
        InputTrack.note(InputMode.REMOTE, 3, "Remote", 0x101, 0x101, false, 0, 23, false, 20);
        check(RemoteUi.live(), "the next remote press turns it on again, with the pad still paired");
        InputTrack.note(InputMode.POINTER, 4, "Mouse", 0x2002, 0x2002, false, 0, 0, true, 30);
        check(!RemoteUi.live(), "pointer mode is not remote mode");
        InputTrack.note(InputMode.REMOTE, 3, "Remote", 0x101, 0x101, false, 0, 20, false, 40);
        RemoteUi.enabled = false;
        check(!RemoteUi.live(), "REMOTE MODE UI set to OFF keeps the old look even for a remote");
        RemoteUi.enabled = was;
        InputTrack.reset();
    }

    static void sections() {
        section("2.24 section keys");
        check(RemoteUi.tabStep(166) == -1 && RemoteUi.tabStep(92) == -1 && RemoteUi.tabStep(167) == 1 && RemoteUi.tabStep(93) == 1, "Channel up and Page up go back, Channel down and Page down go forward");
        boolean rest = true;
        for (int c = 0; c < 400; c++) if (c != 166 && c != 167 && c != 92 && c != 93) rest &= RemoteUi.tabStep(c) == 0;
        check(rest, "no other key code is a section key (rewind, fast forward and every media key stay with the player)");
        check(RemoteUi.tabStep(89) == 0 && RemoteUi.tabStep(90) == 0, "rewind and fast forward are not taken");
        check(RemoteUi.panelCtx(true, true, false, false, false) == RemoteUi.C_TABS, "focus on the section strip");
        check(RemoteUi.panelCtx(true, false, true, true, true) == RemoteUi.C_LOCKED, "a gamepad only row beats everything else");
        check(RemoteUi.panelCtx(true, false, false, true, false) == RemoteUi.C_VALUE && RemoteUi.panelCtx(true, false, false, false, true) == RemoteUi.C_ACTION, "value row and action row");
        check(RemoteUi.panelCtx(false, false, false, false, false) == RemoteUi.C_LIST && RemoteUi.panelCtx(false, false, false, false, true) == RemoteUi.C_ACTION, "a plain list without sections");
    }

    static void padOnly() {
        section("2.24 gamepad only rows and tiles");
        check(RemoteUi.padOnlyRow("soundfeel", "", "HAPTICS") && RemoteUi.padOnlyRow("settings", "CONTROLS", "TOUCHPAD VOLUME") && RemoteUi.padOnlyRow("testmenu", "", "GYRO TEST") && RemoteUi.padOnlyRow("settings", "CONTROLS", "STICK VOLUME"), "the controller rows are greyed wherever 2.36 put them");
        check(RemoteUi.padOnlyRow("settings", "CONTROLS", "WHEEL STICK") && RemoteUi.padOnlyRow("settings", "CONTROLS", "GYRO SWAY") && RemoteUi.padOnlyRow("ctladv", "", "GYRO STRENGTH"), "stick and gyro rows");
        check(!RemoteUi.padOnlyRow("look", "", "REDUCE EFFECTS") && !RemoteUi.padOnlyRow("lookadv", "", "PAN DIRECTION") && !RemoteUi.padOnlyRow("settings", "CONTROLS", "REMOTE MODE UI") && !RemoteUi.padOnlyRow("settings", "CONTROLS", "REMOTE MENU KEY"), "Reduce effects, pan and the two remote rows are not greyed");
        check(!RemoteUi.padOnlyRow("look", "", "THEME") && !RemoteUi.padOnlyRow("settings", "CONTROLS", "INPUT LAB") && !RemoteUi.padOnlyRow("ctladv", "", "BRIGHTNESS KEY") && !RemoteUi.padOnlyRow("soundfeel", "", "VOLUME") && !RemoteUi.padOnlyRow("settings", "APPS AND GAMES", "ADD APP"), "the other rows work with a remote");
        check(RemoteUi.padOnlyRow("soundfeel", "", "RUMBLE ON NEW NOTE") && !RemoteUi.padOnlyRow("notes", "", "TOAST TIME"), "the rumble row for new notes");
        check(!RemoteUi.padOnlyRow("tile", "", "HAPTICS") && !RemoteUi.padOnlyRow(null, "", "X") && !RemoteUi.padOnlyRow("settings", null, null), "other screens and null are safe");
        check(!RemoteUi.padOnlyTile("q.battery") && RemoteUi.padTileIds().length == 0, "2.35: the control center has no gamepad only tile");
        check(!RemoteUi.padOnlyTile("q.volume") && !RemoteUi.padOnlyTile("q.media") && !RemoteUi.padOnlyTile(null), "remap, volume and input mode work with a remote");
    }

    static void hints() {
        section("2.24 hint bar");
        String[] forbidden = {"STICK", " L1", "R1", "LB", "RB", "GYRO", "RUMBLE", "TOUCHPAD", "CROSS", "CIRCLE", "SQUARE", "TRIGGER", " PS ", "GAMEPAD"};
        int[] ctxs = {RemoteUi.C_HOME, RemoteUi.C_TOP, RemoteUi.C_DOCK, RemoteUi.C_TABS, RemoteUi.C_VALUE, RemoteUi.C_ACTION, RemoteUi.C_LIST, RemoteUi.C_LOCKED, RemoteUi.C_CC};
        boolean clean = true, size = true, dashes = true, even = true, back = true;
        String bad = "";
        for (int ctx : ctxs) for (int key = 0; key < RemoteCcKey.COUNT; key++) for (int t = 0; t < 2; t++) {
            String[] h = RemoteUi.hints(ctx, t == 1, key);
            String line = RemoteUi.line(h);
            even &= h.length % 2 == 0 && h.length > 0;
            size &= h.length <= RemoteUi.MAX_HINTS * 2;
            for (String f : forbidden) if (line.contains(f)) { clean = false; bad += " [" + ctx + ":" + f + "]"; }
            dashes &= line.indexOf('—') < 0 && line.indexOf('–') < 0 && line.indexOf('-') < 0;
            if (ctx != RemoteUi.C_HOME && ctx != RemoteUi.C_TOP && ctx != RemoteUi.C_DOCK) back &= line.contains("BACK");
        }
        check(even && size, "every hint set is whole pairs and at most " + RemoteUi.MAX_HINTS);
        check(clean, "no gamepad word in any remote hint:" + bad);
        check(dashes, "no dash characters in the hints");
        check(back, "every panel and the control center show BACK, so the way out is always on screen");
        String home = RemoteUi.line(RemoteUi.hints(RemoteUi.C_HOME, false, RemoteCcKey.MENU));
        check(home.startsWith("OK OPEN   HOLD OK OPTIONS") && home.contains("< > BROWSE") && home.contains("HOLD MENU CONTROL CENTER"), "home: " + home);
        check(!RemoteUi.line(RemoteUi.hints(RemoteUi.C_HOME, false, RemoteCcKey.OFF)).contains("CONTROL CENTER"), "no control center hint when its key is OFF");
        check(RemoteUi.line(RemoteUi.hints(RemoteUi.C_HOME, false, RemoteCcKey.ASSIST)).contains("HOLD ASSIST CONTROL CENTER"), "the hint names the chosen key");
        check(RemoteUi.line(RemoteUi.hints(RemoteUi.C_TABS, true, 1)).contains("< > SECTIONS"), "the section strip says LEFT RIGHT SECTIONS");
        check(RemoteUi.line(RemoteUi.hints(RemoteUi.C_VALUE, true, 1)).contains("CH UP DOWN SECTIONS") && !RemoteUi.line(RemoteUi.hints(RemoteUi.C_VALUE, false, 1)).contains("SECTIONS"), "Channel keys are offered only where there are sections");
        check(RemoteUi.line(RemoteUi.hints(RemoteUi.C_LOCKED, true, 1)).contains("UP DOWN MOVE") && !RemoteUi.line(RemoteUi.hints(RemoteUi.C_LOCKED, true, 1)).contains("OK"), "a greyed row offers no OK");
        check(RemoteUi.line(RemoteUi.hints(RemoteUi.C_DOCK, false, 1)).contains("HOLD OK OPTIONS") && RemoteUi.line(RemoteUi.hints(RemoteUi.C_CC, true, 1)).contains("CH UP DOWN SECTIONS"), "dock shows the options hold, the control center shows the channel keys");
    }

    static void psGate() {
        section("2.24 PsGate: a remote switches control center sections with Channel and Page");
        String fg = "com.game";
        check(PsGate.decide(PsGate.CHANNEL_UP, true, false, fg, "d", null, true, null, true) == PsGate.TAB_PREV
                && PsGate.decide(PsGate.PAGE_UP, true, false, fg, "d", null, true, null, true) == PsGate.TAB_PREV
                && PsGate.decide(PsGate.CHANNEL_DOWN, true, false, fg, "d", null, true, null, true) == PsGate.TAB_NEXT
                && PsGate.decide(PsGate.PAGE_DOWN, true, false, fg, "d", null, true, null, true) == PsGate.TAB_NEXT, "with the menu open, from a remote");
        check(PsGate.decide(PsGate.CHANNEL_UP, true, true, fg, "d", null, true, null, true) == PsGate.PASS, "from a gamepad device the key still passes, as before");
        check(PsGate.decide(PsGate.CHANNEL_UP, true, false, fg, "d", null, false, null, true) == PsGate.PASS && PsGate.decide(PsGate.PAGE_DOWN, true, false, fg, "d", null, false, null, true) == PsGate.PASS, "with the menu closed they always pass to the app");
        check(PsGate.decide(PsGate.MENU, true, false, fg, "d", null, true, null, true) == PsGate.SETUP && PsGate.decide(PsGate.BACK, true, false, fg, "d", null, true, null, true) == PsGate.CLOSE, "Menu still opens Setup and Back still closes the menu");
        PsGate g = new PsGate("d");
        g.fg = fg;
        g.opened();
        check(g.onKey(PsGate.CHANNEL_DOWN, true, 0, false, 0) == PsGate.TAB_NEXT && g.onKey(PsGate.CHANNEL_DOWN, false, 0, false, 10) == PsGate.SWALLOW, "the press is taken whole, down and up");
    }

    static void guards() throws Exception {
        section("2.24 guards: the gamepad UI stays, labels still exist, no dashes");
        String home = src("HomeActivity.java");
        boolean labels = true;
        String miss = "";
        for (String l : RemoteUi.padRowLabels()) if (!home.contains("new Panel.Row(\"" + l + "\")")) { labels = false; miss += " " + l; }
        for (String l : new String[]{"HAPTICS", "GYRO TEST", "TOUCHPAD VOLUME", "STICK VOLUME", "REMOTE MODE UI", "REMOTE MENU KEY"}) if (!home.contains("new Panel.Row(\"" + l + "\")")) { labels = false; miss += " " + l; }
        check(labels, "every gamepad only label and both new rows exist in Setup:" + miss);
        String cc = src("CcModel.java");
        boolean tiles = true;
        for (String id : RemoteUi.padTileIds()) tiles &= cc.contains("\"" + id + "\"");
        check(tiles, "every gamepad only tile id exists in the tile list");
        check(RowHelp.of("settings", "REMOTE MODE UI") != null && RowHelp.of("settings", "REMOTE MENU KEY") != null, "both new Setup rows have a RowHelp sentence");
        String panel = src("Panel.java"), quick = src("QuickMenu.java"), hud = src("HudView.java");
        check(panel.contains("RemoteUi.live()") && quick.contains("RemoteUi.live()") && !hud.contains("InputTrack"), "the remote branches ask RemoteUi.live, never a cached flag");
        check(hud.contains("mode == InputMode.GAMEPAD") && hud.contains("Glyphs.A, \"OPEN\"") && hud.contains("\"MENU / HOLD BACK\""), "the gamepad hint row and the old remote row are still in the HUD");
        check(panel.contains("hintPad(c, x, fy, Glyphs.A, \"SELECT\")") && quick.contains("CROSS SELECT   CIRCLE BACK   L1 R1 SECTIONS"), "the gamepad footers of Setup and the control center are untouched");
        String ts = src("TestScreen.java");
        check(ts.contains("code == KeyEvent.KEYCODE_BACK") && ts.contains("if (!down && !backUsed()) exit(null);") && ts.contains("boolean backUsed() { return false; }"), "every full screen test still exits on the remote's Back key");
        check(home.contains("RemoteUi.tabStep(code)") && home.contains("remoteHold(e, down, first)"), "Visor's window reads the section keys and the hold key");
        boolean dash = true;
        String where = "";
        for (String f : new String[]{"RemoteUi.java", "RemoteCcKey.java", "RemoteBar.java"}) {
            String s = src(f);
            if (s.indexOf('—') >= 0 || s.indexOf('–') >= 0) { dash = false; where += " " + f; }
        }
        check(dash, "no em or en dash in the new classes:" + where);
    }
}
