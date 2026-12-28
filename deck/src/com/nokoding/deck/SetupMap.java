package com.nokoding.deck;

/**
 * 2.36: the whole Setup tree in one pure table. Three tabs (CONTROLS, APPS AND GAMES, SYSTEM), the menus under
 * SYSTEM and the ADVANCED screens. HomeActivity builds every screen by walking rows() in order, so this file is the
 * layout, and a row can be moved here without touching what it does. A row is named by its label. Rows built from data
 * (the remap button rows) have the placeholder BUTTONS. Some rows show only when they can (INSTALL NOW, for one).
 */
final class SetupMap {
    private SetupMap() {}

    static final String CONTROLS = "controls", APPS = "apps", SYSTEM = "system",
            CONTROLS_ADV = "ctladv", APPS_ADV = "appsadv", LOOK = "look", LOOK_ADV = "lookadv", SOUND = "soundfeel", SOUND_ADV = "soundadv",
            PHONE = "phone", NOTES = "notes", NOTES_ADV = "notesadv", UPDATES = "updates", UPDATES_ADV = "updadv", TESTS = "testmenu",
            SYSTEM_ADV = "sysadv", PHONE_TESTS = "phonetests", IOS = "iosalerts", CASTING = "casting", CASTING_ADV = "castadv", BRIGHT = "bright", BRIGHT_ADV = "brightadv",
            PHONE_ADV = "phoneadv", SPOTIFY = "spotify", PLAY = "playontv";

    static final String ADVANCED = "ADVANCED";
    /** Stands for the remap button rows: the five standard buttons and every learned one. */
    static final String BUTTONS = "*BUTTONS";

    /** The three tabs, in order. The index is the Panel tab. */
    static final String[] TOPS = {CONTROLS, APPS, SYSTEM};
    static final String[] TAB_NAMES = {"CONTROLS", "APPS AND GAMES", "SYSTEM"};

    static final String[] SCREENS = {CONTROLS, APPS, SYSTEM, CONTROLS_ADV, APPS_ADV, LOOK, LOOK_ADV, SOUND, SOUND_ADV, PHONE, NOTES, NOTES_ADV,
            UPDATES, UPDATES_ADV, TESTS, PHONE_TESTS, IOS, PHONE_ADV, SPOTIFY, PLAY, SYSTEM_ADV, BRIGHT, BRIGHT_ADV, CASTING, CASTING_ADV};

    static String[] rows(String screen) {
        switch (screen) {
            case CONTROLS: return new String[]{"REMOTE MODE UI", "REMOTE MENU KEY", "WHEEL STICK", "GYRO SWAY", "TOUCHPAD VOLUME", "STICK VOLUME",
                    "LEARN A BUTTON", "COMBOS", "REMAPS ON", "INPUT LAB", ADVANCED};
            case CONTROLS_ADV: return new String[]{"WHEEL STICK SPEED", "GYRO SENSOR", "GYRO DIRECTION", "GYRO STRENGTH",
                    "TOUCHPAD DIRECTION", "TOUCHPAD SENSITIVITY", "TOUCHPAD INVERT", "TOUCHPAD SEEN", "STICK VOLUME SPEED", "STICK VOLUME INVERT",
                    "BRIGHTNESS KEY", "BRIGHTNESS STICK", "BRIGHTNESS INVERT", "EXPAND KEY", BUTTONS, "REMAP OUTSIDE VISOR", "REMAP IN GAMES",
                    "RESET ALL REMAPS", "ADVANCED REMAP", "PS BUTTON STATUS", "OPENING APPS FROM THE OVERLAY", "SHOW ENABLE COMMANDS",
                    "TEST PS OVERLAY", "OVERLAY CAPTURE", "GAMES KEEP THE PS BUTTON", "POINTER SEEN"};
            case APPS: return new String[]{"ADD APP", "SHOW ALL APPS", "SHOW HIDDEN APPS", "RECENT APPS IN DOCK", "GAME PROFILES",
                    "PERFORMANCE MODE", "CONTROL CENTER TILES", ADVANCED};
            case APPS_ADV: return new String[]{"RECENT COUNT", "RECENTS SOURCE", "USAGE ACCESS", "PS BUTTON APPS", "PROTECTED APPS",
                    "CLEAR PROTECT LIST", "RESET LAYOUT"};
            case SYSTEM: return new String[]{"LOOK", "SOUND AND FEEL", "PHONE LINK", "NOTIFICATIONS", "CASTING", "UPDATES", "ADB LAB", "TESTS", ADVANCED,
                    "VERSION", "TUTORIAL"};
            case LOOK: return new String[]{"LAYOUT", "THEME", "CUSTOM COLORS", "CLOCK", "CLOCK SECONDS", "STATS PANEL", "WALLPAPER", "ICON MODE",
                    "ICON PACK", "SCREENSAVER", "BRIGHTNESS AND NIGHT LIGHT", "TRANSITION", "REDUCE EFFECTS", ADVANCED};
            case LOOK_ADV: return new String[]{"CONTROL CENTER VOLUME STYLE", "CONTROL CENTER BRIGHTNESS STYLE", "KNOB DIRECTION", "THEME EDITOR", "SECOND CLOCK ZONE", "WALLPAPER OPTIONS", "WALLPAPER STATUS", "WALLPAPER FOLDER",
                    "RELOAD WALLPAPERS", "ICON PACK STATUS", "RELOAD ICONS", "CUSTOM ICON FOLDER", "TRANSITION OUT", "CLEAR ANIMATION",
                    "FLYOUT ARROWS", "OPTIONS FLYOUT", "PAN DIRECTION", "POINTER EFFECTS", "EFFECT STRENGTH", "GLOW SIZE",
                    "THEMED CURSOR", "HIDE SYSTEM CURSOR"};
            case SOUND: return new String[]{"SOUND PACK", "VOLUME", "MUTE", "NOTE SOUND", "HAPTICS", "RUMBLE STRENGTH", "RUMBLE ON NEW NOTE",
                    "LIGHT BAR", "LIGHT COLOR", "PLAYER LEDS", "LOW BATTERY NOTE", ADVANCED};
            case SOUND_ADV: return new String[]{"FEEL", "WHEEL HUM", "LIGHT BRIGHTNESS", "PULSE ON LOCK-ON", "NOTE SOUND FILE", "INSTALL PACK",
                    "RELOAD PACKS", "PACK STATUS", "ZIP STATUS", "FOLDER", "RUMBLE STATUS", "LIGHT STATUS", "PLAYER LEDS STATUS"};
            // 2.66: a short list, the rows used often on top, everything else a level down
            case PHONE: return new String[]{"PHONE LINK", "PAIRED DEVICES", "LINK ADDRESS", "PLAY ON TV", "IPHONE AND IPAD ALERTS", "SPOTIFY", "DIAGNOSTICS", ADVANCED};
            case PHONE_ADV: return new String[]{"LINK STATUS", "LINK PORT", "LINK KEEP ALIVE", "LINK LOG"};
            case SPOTIFY: return new String[]{"SPOTIFY TILE", "SPOTIFY SIGN OUT"};
            case PLAY: return new String[]{"PLAY ON TV PLAYER", "YOUTUBE APP", "TWITCH APP"};
            case PHONE_TESTS: return new String[]{"MOUSE AND KEYBOARD CHECK", "PLAY TEST", "IPHONE ALERTS TEST"};
            case IOS: return new String[]{"ALERTS ON THIS TV", "ALERTS STATUS", "PAIR AN IPHONE OR IPAD"};
            case NOTES: return new String[]{"SHOW NOTIFICATIONS", "HOME NOTES BUTTON", "NOTIFICATION ACCESS", "PER-APP RULES", "NOTE STYLE", "VOICE REPLY", "TOAST TIME", "SCENE TIME",
                    "TOAST POSITION", "DO NOT DISTURB", ADVANCED};
            case NOTES_ADV: return new String[]{"FLYOUT UP", "FLYOUT DOWN", "FLYOUT LEFT", "FLYOUT RIGHT", "WAKE PANEL DELAY", "SLEEP SETTLE", "NOTE CLOCK FONT", "REPLY KEY", "MUTE GOOGLE BEEP", "REPLY LANGUAGE", "SEND WITHOUT REVIEW", "MICROPHONE ACCESS", "GRANT WITH ADB", "OVERLAY SERVICE"};
            // 2.44 AirPlay, 2.45 with Miracast: the receivers. The public build has no INTERNET permission, so it shows none of this.
            case CASTING: return new String[]{"AIRPLAY", "MIRACAST (WINDOWS)", "RECEIVER NAME", "TYPE A NAME", "REQUIRE CODE", "STATUS", "CAST CHECK", ADVANCED};
            case CASTING_ADV: return new String[]{"RESOLUTION", "PICTURE TIMING", "H.265", "AUDIO LATENCY", "PICTURE FIT", "OVERSCAN SIZE", "OVERSCAN WIDTH", "OVERSCAN HEIGHT", "RESET OVERSCAN", "LOG"};
            case UPDATES: return new String[]{"UPDATE STATUS", "INSTALL NOW", "CHECK NOW", "AUTO CHECK", "PREVIOUS VERSION", "ROLL BACK", ADVANCED};
            case UPDATES_ADV: return new String[]{"BETAS", "AUTO INSTALL", "INSTALL PERMISSION",
                    "ALLOW INSTALLS WITH ADB", "ABOUT UPDATES"};
            case TESTS: return new String[]{"GAMEPAD TEST", "GYRO TEST", "3D MODEL DETAIL", "GYRO CALIBRATION", "CALIBRATION", "RESET CALIBRATION",
                    "CONTROLLER REPORT", "TEST HAPTICS", "TEST SOUNDS", "TEST NOTE", "REPLY TEST NOTE", "PREVIEW TRANSITION", "PREVIEW CLEAR", "DREAM NOTE TEST",
                    "WAKE TEST", "WAKE RESULT", "SLEEP TEST", "SLEEP RESULT", "NOTIFICATION LAB", "DIM TEST"};
            case SYSTEM_ADV: return new String[]{"DEFAULT HOME", "PACK PRESET", "PACKS ON TV", "PACK BUDGET", "MANAGE PRESETS", "PACK LINK",
                    "ABOUT PACKS", "RESTORE DISPLAY", "ANDROID SETTINGS", "INPUT", "FONTS"};
            case BRIGHT: return new String[]{"BRIGHTNESS", "NIGHT LIGHT", "WARMTH", "NIGHT LIGHT SCHEDULE", "NIGHT LIGHT START", "NIGHT LIGHT END",
                    "BEDTIME", "NIGHT LIGHT TEST", "IDLE DIM TIME", ADVANCED};
            case BRIGHT_ADV: return new String[]{"BEDTIME WARMTH", "IDLE DIM LEVEL", "UNDIM ON MOVEMENT", "DIM FLOOR",
                    "DIM METHOD", "NIGHT LIGHT METHOD", "DIM STATUS", "RESET DIM"};
            default: return new String[0];
        }
    }

    /** The screen Back goes to, or null for a tab. */
    static String parent(String screen) {
        switch (screen) {
            case CONTROLS_ADV: return CONTROLS;
            case APPS_ADV: return APPS;
            case LOOK: case SOUND: case PHONE: case NOTES: case UPDATES: case TESTS: case SYSTEM_ADV: case CASTING: return SYSTEM;
            case CASTING_ADV: return CASTING;
            case LOOK_ADV: case BRIGHT: return LOOK;
            case SOUND_ADV: return SOUND;
            case PHONE_TESTS: case IOS: case PHONE_ADV: case SPOTIFY: case PLAY: return PHONE;
            case NOTES_ADV: return NOTES;
            case UPDATES_ADV: return UPDATES;
            case BRIGHT_ADV: return BRIGHT;
            default: return null;
        }
    }

    /** The row on the parent screen that opens this screen, or null for a tab. */
    static String opener(String screen) {
        switch (screen) {
            case LOOK: return "LOOK";
            case SOUND: return "SOUND AND FEEL";
            case PHONE: return "PHONE LINK";
            case NOTES: return "NOTIFICATIONS";
            case UPDATES: return "UPDATES";
            case CASTING: return "CASTING";
            case TESTS: return "TESTS";
            case PHONE_TESTS: return "DIAGNOSTICS";
            case SPOTIFY: return "SPOTIFY";
            case PLAY: return "PLAY ON TV";
            case IOS: return "IPHONE AND IPAD ALERTS";
            case BRIGHT: return "BRIGHTNESS AND NIGHT LIGHT";
            case CONTROLS_ADV: case APPS_ADV: case LOOK_ADV: case SOUND_ADV: case NOTES_ADV: case UPDATES_ADV: case SYSTEM_ADV:
            case BRIGHT_ADV: case CASTING_ADV: case PHONE_ADV: return ADVANCED;
            default: return null;
        }
    }

    static String title(String screen) {
        switch (screen) {
            case CONTROLS_ADV: return "Controls: advanced";
            case APPS_ADV: return "Apps and games: advanced";
            case LOOK: return "Look";
            case LOOK_ADV: return "Look: advanced";
            case SOUND: return "Sound and feel";
            case SOUND_ADV: return "Sound and feel: advanced";
            case PHONE: return "Phone link";
            case NOTES: return "Notifications";
            case NOTES_ADV: return "Notifications: advanced";
            case UPDATES: return "Updates";
            case UPDATES_ADV: return "Updates: advanced";
            case TESTS: return "Tests";
            case PHONE_TESTS: return "Diagnostics";
            case PHONE_ADV: return "Phone link: advanced";
            case SPOTIFY: return "Spotify";
            case PLAY: return "Play on TV";
            case IOS: return "iPhone and iPad alerts";
            case SYSTEM_ADV: return "System: advanced";
            case CASTING: return "Casting";
            case CASTING_ADV: return "Casting: advanced";
            case BRIGHT: return "Brightness and night light";
            case BRIGHT_ADV: return "Brightness: advanced";
            default: return "";
        }
    }

    /** The tab index of a top screen, or -1. */
    static int tab(String screen) {
        for (int i = 0; i < TOPS.length; i++) if (TOPS[i].equals(screen)) return i;
        return -1;
    }

    /**
     * The screen a row lives on, for deep links and returns. ADVANCED is on many screens and returns null. A label that
     * names both a menu and a row inside it (PHONE LINK, CASTING) gives the first screen in SCREENS order, the menu row.
     */
    static String screenOf(String row) {
        if (row == null || ADVANCED.equals(row)) return null;
        for (String s : SCREENS) for (String r : rows(s)) if (r.equals(row)) return s;
        return null;
    }
}
