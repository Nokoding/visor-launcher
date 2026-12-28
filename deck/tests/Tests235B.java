package com.nokoding.deck;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static com.nokoding.deck.LogicTests.check;
import static com.nokoding.deck.LogicTests.section;

/** 2.35: the four sections, the move of a saved 2.34 layout and the wiring. */
final class Tests235B {
    private Tests235B() {}

    private static List<String> ids(List<CcModel.Tile> l) {
        ArrayList<String> o = new ArrayList<>();
        for (CcModel.Tile t : l) o.add(t.id);
        return o;
    }

    static void run() throws IOException {
        layout();
        migration();
        wiring();
    }

    static void layout() {
        section("2.35 four sections");
        check(CcModel.COUNT == 4 && Arrays.asList(CcModel.SECTION_NAMES).equals(Arrays.asList("QUICK", "APPS", "SYSTEM", "NOTIFICATIONS")), "four sections");
        check(ids(CcModel.defaults(CcModel.QUICK)).equals(Arrays.asList("q.battery", "q.volume", "q.bright", "q.nightlight", "d.saver",
                "d.profile", "q.sleep", "q.exitgame", "q.deck", "d.airplay")), "QUICK (2.37, AIRPLAY from 2.44)");
        check(ids(CcModel.defaults(CcModel.APPS)).equals(Arrays.asList("a.meters", "a.closeall", "d.perf", "a.header")), "APPS: meters, then close all");
        for (String gone : new String[]{"q.media", "q.mute", "d.ram", "q.playpause", "q.next", "q.prev", "q.home", "q.back", "q.recents", "q.night", "d.night", "d.bright",
                "d.reduce", "c.gyro", "c.mode", "c.rumble", "c.leds", "c.battery", "c.remap", "s.volume", "s.pack", "s.ui"}) {
            check(!CcModel.valid(gone), "removed: " + gone);
        }
        for (int s = 0; s < CcModel.COUNT; s++) for (CcModel.Tile t : CcModel.defaults(s)) {
            if (t.id.equals("n.header")) continue;   // two sentences since 2.23
            String h = t.help;
            check(h.length() >= 12 && h.length() <= 150 && h.indexOf('.') == h.length() - 1 && h.indexOf(';') < 0 && h.indexOf('-') < 0, "help line: " + t.id);
        }
    }

    static void migration() {
        section("2.35 a saved 2.34 layout");
        CcPrefs p = CcPrefs.parse("v1|q.next,q.volume,q.mute,q.playpause,q.prev,q.home|q.next,q.night,s.ui,d.saver");
        List<String> q = ids(p.order(CcModel.QUICK));
        check(q.subList(0, 3).equals(Arrays.asList("q.battery", "q.volume", "q.bright")), "the readout and the two boxes lead an old layout: " + q);
        check(!q.contains("q.media") && !q.contains("q.mute") && p.hidden("d.saver"), "removed tiles are gone, a moved tile stays hidden");
        CcPrefs a = CcPrefs.parse("v1|a.closeall,a.header,d.ram,d.perf,d.profile,c.gyro,s.ui|");
        check(ids(a.order(CcModel.APPS)).equals(ids(CcModel.defaults(CcModel.APPS))) && a.isDefault(), "the old order of APPS and DISPLAY is not carried over");
        check(p.save().startsWith("v3|") && CcPrefs.parse(p.save()).save().equals(p.save()), "saved again as v3 and stable");
        CcPrefs m = CcPrefs.defaults();
        check(m.moveDown("a.closeall") && ids(CcPrefs.parse(m.save()).order(CcModel.APPS)).get(2).equals("a.closeall"), "a saved APPS order is kept");
    }

    static void wiring() throws IOException {
        section("2.35 wiring");
        String dir = System.getProperty("deck.src");
        if (dir == null) return;
        String ch = src(dir, "CcHost.java"), qm = src(dir, "QuickMenu.java"), home = src(dir, "HomeActivity.java");
        String cl = src(dir, "Closer.java");
        check(ch.contains("Closer.all(") && cl.contains("worker(\"deck-close-all\"") && cl.contains("CloseAll.stop(") && cl.contains("CloseAll.LIGHT") && !cl.contains("CLOSED \" + n +"), "close all runs off the UI thread and only claims a checked count");
        check(ch.contains("worker(\"deck-radio\"") && ch.contains("ACTION_WIFI_SETTINGS") && ch.contains("ACTION_BLUETOOTH_SETTINGS"), "radios over adb off the UI thread, else the settings pages");
        check(!qm.contains("q.media") && !ch.contains("q.media") && !qm.contains("q.mute"), "the media and mute tiles are gone from the menu");
        check(home.contains("Row(\"REMAPS ON\")") && RowHelp.of("settings", "REMAPS ON") != null, "the remap master switch moved to Setup");
        check(home.contains("Row(\"LOW BATTERY NOTE\")") && RowHelp.of("settings", "LOW BATTERY NOTE") != null, "the low battery row and its help");
        check(src(dir, "NoteHub.java").contains("PadBattery.watch(") && src(dir, "PadBattery.java").contains("hub.submit("), "the battery watch posts a Visor note");
    }

    private static String src(String dir, String f) throws IOException {
        return new String(Files.readAllBytes(new File(dir, f).toPath()), StandardCharsets.UTF_8);
    }
}
