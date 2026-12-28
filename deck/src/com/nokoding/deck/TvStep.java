package com.nokoding.deck;

import java.util.ArrayList;
import java.util.List;

/**
 * 2.65 TV STEPS: the fixed list and the rules for whether a step can run. Pure Java. A phone only ever sends an id of
 * this list, never a command. Contract: docs/specs/tv-steps.md.
 */
final class TvStep {
    static final String TESTS = "tests", SETUP = "setup", FIX = "fix";
    static final String TEXT = "text", IMAGE = "image", ZIP = "zip";

    /** Deck's own adb connection, as GET /steps says it. */
    static final String READY = "ready", SLEEPING = "sleeping", WIFI_OFF = "wifioff", UNPAIRED = "unpaired";

    final String id, group, title, about, gives;
    /** allow: needs the phone on ALLOWED PHONES. */
    final boolean allow;

    private TvStep(String id, String group, String title, String about, boolean allow, String gives) {
        this.id = id;
        this.group = group;
        this.title = title;
        this.about = about;
        this.allow = allow;
        this.gives = gives;
    }

    /** What the TV has right now. */
    static final class Env {
        /** Deck holds WRITE_SECURE_SETTINGS. */
        boolean writes;
        /** Deck's overlay service can take a picture by itself. */
        boolean shoots;
        boolean allowed;
        int sdk = 34;
        String adb = UNPAIRED;
    }

    static List<TvStep> all() {
        ArrayList<TvStep> l = new ArrayList<>();
        l.add(new TvStep("test.mouse", TESTS, "MOUSE AND KEYBOARD CHECK", "Tries the virtual mouse and keyboard on the TV once.", true, TEXT));
        l.add(new TvStep("test.play", TESTS, "PLAY TEST", "Plays a short clip from the TV in a player you pick.", false, TEXT));
        l.add(new TvStep("test.iphone", TESTS, "IPHONE ALERTS TEST", "Opens the test on the TV. It reads iPhone or iPad alerts over Bluetooth.", false, TEXT));
        l.add(new TvStep("test.iphone.broadcast", TESTS, "SET UP IPHONE ALERTS", "Opens the setup on the TV and leaves alerts switched on.", false, TEXT));
        l.add(new TvStep("setup.all", SETUP, "RUN ALL SETUP", "Runs every setup line below, then switches on notes and the overlay.", true, TEXT));
        for (AdbSetupList.Item it : AdbSetupList.ITEMS) l.add(new TvStep("setup." + it.id, SETUP, it.title, it.help, true, TEXT));
        l.add(new TvStep("setup.overlay", SETUP, "OVERLAY SERVICE", "Switches on Visor's overlay, which the PS button and pictures need.", true, TEXT));
        l.add(new TvStep("adb.pair", FIX, "START PAIRING", "Pairs Visor with its own TV. Watch the TV and follow it.", false, TEXT));
        l.add(new TvStep("adb.connect", FIX, "CONNECT VISOR'S ADB", "Reconnects Visor's own adb, and turns Wireless debugging on if it can.", true, TEXT));
        l.add(new TvStep("open.adblab", FIX, "OPEN ADB LAB", "Shows ADB LAB on the TV.", false, TEXT));
        l.add(new TvStep("open.remotes", FIX, "OPEN REMOTES AND ACCESSORIES", "Shows Google TV's Bluetooth page on the TV.", false, TEXT));
        l.add(new TvStep("open.wireless", FIX, "OPEN DEVELOPER OPTIONS", "Shows Developer options, where Wireless debugging is.", false, TEXT));
        l.add(new TvStep("deck.restart", FIX, "RESTART VISOR", "Starts Visor's screen again.", false, TEXT));
        l.add(new TvStep("tv.picture", FIX, "TAKE A TV PICTURE", "Takes one picture of what the TV shows now.", true, IMAGE));
        l.add(new TvStep("tv.report", FIX, "MAKE A TV REPORT", "Packs a picture, versions, test results and logs into one zip.", true, ZIP));
        return l;
    }

    static TvStep find(String id) {
        for (TvStep s : all()) if (s.id.equals(id)) return s;
        return null;
    }

    /** The setup line behind a setup id, or null. */
    AdbSetupList.Item item() {
        for (AdbSetupList.Item it : AdbSetupList.ITEMS) if (("setup." + it.id).equals(id)) return it;
        return null;
    }

    /** True when this step needs Deck's adb connection now. The report works without it. */
    boolean shell(Env e) {
        switch (id) {
            case "test.mouse":
            case "adb.connect":
                return true;
            case "setup.listener":
            case "setup.overlay":
                return !e.writes;
            case "tv.picture":
                return !e.shoots;
            default:
                return SETUP.equals(group);
        }
    }

    /** "" when it can start, else the code: notallowed, adbunpaired, wifioff, android. */
    String why(Env e) {
        if (id.startsWith("test.iphone") && e.sdk < 31) return "android";
        if (allow && !e.allowed) return "notallowed";
        if (shell(e)) {
            if (UNPAIRED.equals(e.adb)) return "adbunpaired";
            if (WIFI_OFF.equals(e.adb)) return "wifioff";
        }
        return "";
    }

    static String words(String why) {
        switch (why) {
            case "": return "";
            case "notallowed": return "Allow this phone on the TV first";
            case "adbunpaired": return "Visor has no adb yet. Tap START PAIRING";
            case "wifioff": return "Turn Wireless debugging on at the TV";
            case "android": return "This TV's Android is too old for it";
            case "busy": return "Another step is running";
            default: return "Not available";
        }
    }
}
