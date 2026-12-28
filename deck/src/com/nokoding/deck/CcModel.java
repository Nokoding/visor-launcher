package com.nokoding.deck;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 2.8 control center: the sections and the tiles in them, as data. Pure Java.
 *
 * 2.35: four sections. A tile that moved keeps its old id (d.saver in QUICK, q.wifi in SYSTEM), so the prefix no longer
 * always names the section.
 *
 * Adding a tile later is one line in the table below. App rows under APPS are built at run time
 * and are not part of this model. Tile ids are stable lowercase strings "section.name" and are
 * what CcPrefs saves, so never rename one.
 */
final class CcModel {
    private CcModel() {}

    static final int QUICK = 0, APPS = 1, SYSTEM = 2, NOTES = 3, COUNT = 4;
    static final String[] SECTION_NAMES = {"QUICK", "APPS", "SYSTEM", "NOTIFICATIONS"};
    /**
     * 2.46: the fifth section, AIRPLAY or MIRACAST, there only while a sender is connected. It is not one of the
     * COUNT sections: CcPrefs neither orders nor hides it, so what is saved does not change when it comes and goes.
     */
    static final int CAST = 4;


    static final int BUTTON = 0, TOGGLE = 1, SLIDER = 2, TILE = 3, HEADER = 4;

    /** One control center tile. span 1 is half width, span 2 is full width. */
    static final class Tile {
        final String id;
        final int section, kind, span;
        final String label, help;
        /** Needs the accessibility service when used outside Deck (global actions); greyed out when it is off. */
        final boolean needsService;

        Tile(String id, int section, int kind, int span, String label, String help, boolean needsService) {
            this.id = id; this.section = section; this.kind = kind; this.span = span;
            this.label = label; this.help = help; this.needsService = needsService;
        }
    }

    static final String CAST_WHO = "c.who", CAST_FIT = "c.fit", CAST_SIZE = "c.size", CAST_WIDTH = "c.width",
            CAST_HEIGHT = "c.height", CAST_RESET = "c.reset", CAST_END = "c.end";
    private static final List<Tile> CAST_TILES = Collections.unmodifiableList(java.util.Arrays.asList(
            new Tile(CAST_WHO, CAST, HEADER, 2, "SENDER", "Who is connected, and the size of its picture.", false),
            new Tile(CAST_FIT, CAST, BUTTON, 2, "PICTURE FIT", "OK steps through FIT, STRETCH and ZOOM. A portrait picture always uses FIT.", false),
            new Tile(CAST_SIZE, CAST, SLIDER, 2, "OVERSCAN SIZE", "The whole picture, 100 is normal. Lower pulls it in from the edges of the TV.", false),
            new Tile(CAST_WIDTH, CAST, SLIDER, 2, "OVERSCAN WIDTH", "Only the width, for a TV that cuts the sides.", false),
            new Tile(CAST_HEIGHT, CAST, SLIDER, 2, "OVERSCAN HEIGHT", "Only the height, for a TV that cuts the top or bottom.", false),
            new Tile(CAST_RESET, CAST, BUTTON, 2, "RESET OVERSCAN", "Size, width and height go back to 100.", false),
            new Tile(CAST_END, CAST, BUTTON, 2, "DISCONNECT", "Drops the sender. Press twice.", false)));

    private static final List<List<Tile>> BY_SECTION = new ArrayList<>();
    private static final Map<String, Tile> BY_ID = new HashMap<>();
    private static int total = 0;

    static {
        List<List<Tile>> work = new ArrayList<>();
        for (int i = 0; i < COUNT; i++) work.add(new ArrayList<Tile>());
        // QUICK (2.37: volume and brightness are two boxes side by side, media and mute are gone)
        add(work, "q.battery", QUICK, HEADER, 2, "CONTROLLER BATTERY", "How much charge the controller has left.", false);
        add(work, "q.volume", QUICK, SLIDER, 1, "VOLUME", "Press OK to grab it, change the TV volume with the arrows, then OK or BACK lets go.", false);
        add(work, "q.bright", QUICK, SLIDER, 1, "BRIGHTNESS", "Press OK to grab it, dim the screen with the arrows, then OK or BACK lets go.", false);
        add(work, "q.nightlight", QUICK, TOGGLE, 1, "NIGHT LIGHT", "Warm colors for the evening, and Setup has the warmth and the schedule.", false);   // 2.59.1
        add(work, "d.saver", QUICK, BUTTON, 1, "SCREENSAVER NOW", "Start the Visor screensaver right away.", false);
        add(work, "d.profile", QUICK, BUTTON, 1, "GAME PROFILE", "Pick a display mode for the app that is in front.", false);
        add(work, "q.sleep", QUICK, BUTTON, 1, "SLEEP", "Open the power menu so you can put the box to sleep.", true);
        add(work, "q.exitgame", QUICK, BUTTON, 1, "EXIT GAME", "Close the game you are playing and go back to Visor.", false);
        add(work, "q.deck", QUICK, BUTTON, 1, "VISOR HOME", "Go back to the Visor home screen.", false);
        // APPS (the app rows are added at run time after the header)
        add(work, "d.airplay", QUICK, TOGGLE, 1, "CAST", "Start or stop the AirPlay and Miracast receivers.", false);
        add(work, "a.meters", APPS, HEADER, 2, "METERS", "Processor and memory use right now.", false);
        add(work, "a.closeall", APPS, BUTTON, 2, "CLOSE ALL BACKGROUND", "Stops background apps, fully with ADB connected and only lightly without it.", false);
        add(work, "d.perf", APPS, TOGGLE, 2, "PERFORMANCE MODE", "Close background apps when a game starts, to free memory.", false);
        add(work, "a.header", APPS, HEADER, 2, "RUNNING APPS", "The apps that are open in the background.", false);
        // SYSTEM
        add(work, "y.setup", SYSTEM, BUTTON, 2, "VISOR SETUP", "Open the Visor settings.", false);
        add(work, "q.wifi", SYSTEM, TOGGLE, 1, "WIFI", "OK switches Wi Fi with ADB or opens its settings, and holding OK lists the networks.", false);
        add(work, "q.bt", SYSTEM, TOGGLE, 1, "BLUETOOTH", "OK switches Bluetooth, off drops remotes, and holding OK shows names or settings.", false);
        add(work, "q.shot", SYSTEM, BUTTON, 1, "SCREENSHOT", "Take a picture of the screen.", true);
        add(work, "d.restore", SYSTEM, BUTTON, 1, "RESTORE DISPLAY", "Put the display back to how it was before a game profile.", false);
        add(work, "y.android", SYSTEM, BUTTON, 1, "ANDROID SETTINGS", "Open the settings of the Android system.", false);
        add(work, "y.power", SYSTEM, BUTTON, 1, "POWER MENU", "Open the power menu to restart or turn off the box.", true);
        add(work, "y.restart", SYSTEM, BUTTON, 1, "RESTART VISOR", "Close Visor and start it again fresh.", false);
        add(work, "y.launcher", SYSTEM, HEADER, 2, "GOOGLE TV LAUNCHER", "Shows whether the Google TV launcher is on the box.", false);
        // NOTIFICATIONS (2.23; the notes themselves are rows built at run time after the header)
        add(work, "n.dnd", NOTES, TOGGLE, 1, "DO NOT DISTURB", "Keeps pop ups and the wake up away until you turn it off.", false);
        add(work, "n.clear", NOTES, BUTTON, 1, "CLEAR ALL", "Deletes every note in the list.", false);
        add(work, "n.header", NOTES, HEADER, 2, "NOTES", "The newest notes. OK opens the app, left or right deletes one.", false);
        for (int i = 0; i < COUNT; i++) BY_SECTION.add(Collections.unmodifiableList(work.get(i)));
    }

    private static void add(List<List<Tile>> work, String id, int section, int kind, int span, String label, String help,
                            boolean needsService) {
        Tile t = new Tile(id, section, kind, span, label, help, needsService);
        work.get(section).add(t);
        BY_ID.put(id, t);
        total++;
    }

    /** 2.37: DECK HOME is only worth a tile when the box's home app is not Deck (or can't be told). */
    static boolean showDeckHome(String homePkg, String self) { return homePkg == null || !homePkg.equals(self); }

    /** The default tiles of a section in their default order (unmodifiable; empty for a bad section). */
    static List<Tile> defaults(int section) {
        if (section < 0 || section >= COUNT) return Collections.emptyList();
        return BY_SECTION.get(section);
    }

    /** The tile with this id, or null if there is none. */
    static Tile byId(String id) { return id == null ? null : BY_ID.get(id); }

    /** 2.46: the tiles of the cast section, in their one order. */
    static List<Tile> castTiles() { return CAST_TILES; }

    static Tile castById(String id) {
        for (Tile t : CAST_TILES) if (t.id.equals(id)) return t;
        return null;
    }

    static boolean valid(String id) { return byId(id) != null; }

    /** Number of tiles in all sections. */
    static int count() { return total; }
}
