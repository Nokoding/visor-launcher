package com.nokoding.deck;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/**
 * 2.5: one short plain sentence for every row in Setup and its sub screens. Panel shows the
 * focused row's sentence in the footer, next to the controller hints.
 *
 * A row is looked up by its id (its label in capitals, or an explicit id such as "anim.speed" for
 * rows built from the animation schema) and by the kind of the panel it sits in. The order:
 * "kind:ID" exactly, then "ID" exactly, then prefix entries ("kind:PREFIX*" and "PREFIX*", for rows
 * whose label ends in a changing part such as "ZIP  name"), then "kind:*", which covers screens
 * whose rows are data (app names, sound events, report lines). Pure Java, no Android types.
 *
 * Write each sentence as: what it does, then what the options mean. Plain words, no jargon.
 * The footer shows it in capitals like the rest of the HUD. A guard test (LogicTests) fails when a
 * row label in the source has no entry, so a new row cannot ship without its sentence.
 */
final class RowHelp {
    private RowHelp() {}

    private static final LinkedHashMap<String, String> MAP = new LinkedHashMap<>();
    private static final ArrayList<String> PREFIXES = new ArrayList<>();

    /** Panel kinds that show help. The hold OK app menus (tile, dock) and the plain input list do not. */
    static final String[] KINDS = {"settings", "adblab", "anim", "preview", "padtest", "homecmds", "install", "report", "icon",
            "custom", "light", "test", "addapp", "appact", "psapps", "pscmds", "remapkey", "remapact", "remapapp", "remapadv",
            "saver", "savercmds", "wpopts", "psmenu", "profiles", "profile", "combos", "combo", "comboact", "perf", "perfapps", "themeed",
            "notes", "noterules", "notedevices", "notelab", "linklog", "updates", "packlist", "adbclient", "bright",
            "ctladv", "appsadv", "look", "lookadv", "soundfeel", "soundadv", "phone", "notesadv", "updadv", "testmenu", "sysadv", "brightadv",
            "sndmatch", "phonetests", "phoneadv", "spotify", "playontv", "iosalerts", "casting", "castadv", "airlog", "castcheck",
        "adbphones"};

    private static void h(String id, String text) {
        MAP.put(id, text);
        if (id.endsWith("*")) PREFIXES.add(id);
    }

    static boolean covers(String kind) {
        if (kind == null) return false;
        for (String k : KINDS) if (k.equals(kind)) return true;
        return false;
    }

    /** The sentence for a row, or null when there is none. id is the row's label or explicit id. */
    static String of(String kind, String id) {
        if (id == null) return null;
        String up = id.toUpperCase(Locale.ROOT);
        String k = kind == null ? "" : kind;
        String s = MAP.get(k + ":" + up);
        if (s == null) s = MAP.get(up);
        if (s == null) s = byPrefix(k, up);
        if (s == null) s = byPrefix("", up);
        if (s == null) s = MAP.get(k + ":*");
        return s;
    }

    /** The kind part of a key ("install" in "install:ZIP  *"), or "" for a key that is not tied to a panel kind. */
    private static String kindOf(String key) {
        int c = key.indexOf(':');
        if (c <= 0) return "";
        String k = key.substring(0, c);
        return covers(k) ? k : "";
    }

    private static String byPrefix(String kind, String up) {
        String best = null;
        int bestLen = -1;
        for (String key : PREFIXES) {
            if (!kindOf(key).equals(kind)) continue;
            String pre = kind.isEmpty() ? key.substring(0, key.length() - 1) : key.substring(kind.length() + 1, key.length() - 1);
            if (pre.isEmpty()) continue;   // "kind:*" is the last resort, handled in of()
            if (up.startsWith(pre) && pre.length() > bestLen) { best = key; bestLen = pre.length(); }
        }
        return best == null ? null : MAP.get(best);
    }

    /** True when some entry knows this exact label (in any panel kind) or a prefix rule matches it. */
    static boolean known(String label) {
        if (label == null) return false;
        String up = label.toUpperCase(Locale.ROOT);
        for (Map.Entry<String, String> e : MAP.entrySet()) {
            String key = e.getKey();
            String k = kindOf(key);
            String id = k.isEmpty() ? key : key.substring(k.length() + 1);
            if (id.equals("*") || key.startsWith("tab:")) continue;
            if (id.endsWith("*") ? up.startsWith(id.substring(0, id.length() - 1)) : id.equals(up)) return true;
        }
        return false;
    }

    /** The sentence for a tab on the tab strip (focus on the strip), or null. */
    static String tab(String name) {
        return name == null ? null : MAP.get("tab:" + name.toUpperCase(Locale.ROOT));
    }

    /** Every entry key, for the guard tests. */
    static java.util.Set<String> keys() { return MAP.keySet(); }

    static String raw(String key) { return MAP.get(key); }

    static {
        // ---- tabs
        h("tab:CONTROLS", "The remote, the controller sticks and touchpad, button remaps and the input lab.");
        h("tab:APPS AND GAMES", "Which apps show up, game profiles, performance mode and the control center tiles.");
        h("tab:SYSTEM", "Menus for the look, sound, phone link, notifications, updates and tests.");
        h("tab:SOUNDS", "Plays each Visor sound once so you can hear it.");
        h("tab:HAPTICS", "Plays each rumble pattern once on the controller.");

        // ---- 2.27 GRANT MYSELF and ADB LAB
        h("tab:TEST", "The tests of the three ways to pair the TV with its own Wireless debugging.");
        h("tab:LOG", "What the lab saw and could not read, newest line first.");
        h("tab:GUIDE", "Plain steps and the exact adb lines to run from another device.");
        h("adblab:*", "A line of the result, the log or the steps on this screen.");
        h("GRANT MYSELF", "Opens the screen where Visor switches on its own notification access and overlay service without adb, also inside ADB LAB.");
        h("ALLOWED PHONES", "Lists the phones that may run commands on this TV, and forgets one when you ask.");
        h("adbphones:*", "A phone that may run commands on this TV, and OK twice takes that away.");
        h("ADB LAB", "Opens adb with STATUS, CONNECT and SETUP MYSELF, and the pairing tests and log in ADVANCED.");
        h("adblab:STATUS", "Says in one line if adb is connected, or what to do next.");
        h("SETUP STEPS", "Shows the eleven setup lines with the result of each, and can delete Visor's adb key.");
        h("adblab:LAST RESULT", "Says in one line what the last connect, setup or grant did.");
        h("SECURE SETTINGS PERMISSION", "Shows whether Visor holds WRITE_SECURE_SETTINGS, which it needs to write its own entries.");
        h("NOTIFICATION LISTENER", "Shows whether Visor's notification listener is in Android's list and whether it is running.");
        h("ACCESSIBILITY SERVICE", "Shows whether Visor's overlay service is in Android's accessibility list and whether it is running.");
        h("GRANT NOW", "Writes Visor's two entries into the secure settings, keeps every other app's entry and reads them back.");
        h("TAKE BACK", "Removes only Visor's two entries from the lists, after you press OK again.");
        h("LAST RESULT", "Says in one line what the last grant or take back did.");
        h("STILL NEEDS ADB", "Lists what Visor cannot do for itself and still needs the adb shell for.");
        h("ABOUT GRANT MYSELF", "Explains what the grant writes and that it has not been tried on a TV yet.");
        h("START PAIRING", "Does the whole chain in order: overlay service, auto read, Wireless debugging, then tells you what to press.");
        h("PAIRING STEPS", "Says what START PAIRING does, before you press it.");
        h("KEYPAD CORNER", "Shows where the keypad sits, and Menu or the channel keys move it to the next corner.");
        h("ADB CLIENT", "Says whether an adb client is plugged in and connected, and without one every step says NEEDS ADB CLIENT.");
        h("OPEN WIRELESS DEBUGGING", "Tries the Google TV Developer options and Settings screens in turn and logs which one opened.");
        h("AUTO READ", "ON watches the Settings windows for 3 minutes and reads the pairing port and code off the dialog.");
        h("AUTO READ STATE", "Says what the watcher met, such as a blocked text tree, an empty window or a readable dialog.");
        h("PORT AND CODE READ", "Shows the pairing port and the six digit code the lab read, or typed on the keypad.");
        h("CONNECT PORT READ", "Shows the connect port read from the main Wireless debugging page.");
        h("OVERLAY KEYPAD", "ON gets a number pad ready for 3 minutes, shown when the dialog is read or when you press Menu.");
        h("TRY KEYPAD HERE", "Shows the number pad over Visor now to test the drawing and the keys, and Back closes it.");
        h("KEYPAD RESULT", "Shows the port and code that were typed on the keypad last.");
        h("OVERLAY OVER SETTINGS", "Says whether Android lists the keypad window above the Settings window, which is the whole test.");
        h("PAIR WITH WHAT WAS READ", "Sends the port and code the lab holds to the adb client, or says NEEDS ADB CLIENT when the build has none.");
        h("PAIR RESULT", "Shows what the last pair call answered.");
        h("CONNECT", "Reconnects Visor's adb client if it has paired before, and starts pairing if it cannot.");
        h("SHELL TEST", "Asks the adb client to run the command id on the TV and shows the answer.");
        h("ABOUT THE LAB", "Explains that nothing is faked, that the log is memory only and what it shows.");
        h("REFRESH LOG", "Reads the log again, because it keeps filling while you are in Settings.");
        h("CLEAR LOG", "Empties the log.");
        h("LOG IS EMPTY", "Tells you how to make the lab write its first lines.");
        h("TV ADDRESS", "Shows the TV's own address, which the guide steps use.");
        h("ABOUT THE PORTS", "Reminds you that the ports change after a reboot and the pairing port changes every time the pop up opens.");

        // ---- 2.30 the adb client, SETUP MYSELF and the shell box
        h("tab:SHELL", "One command box with a few read only commands and the answer.");
        h("SETUP MYSELF", "Runs the eleven setup lines over adb, then switches on Visor's notification access and service.");
        h("ADB CONNECTION", "Shows whether Visor's adb client is connected to this TV, and to which port.");
        h("RUN SETUP", "Reads each setting, sets it only if needed, reads it again and shows the result for every line.");
        h("SETUP RESULT", "Says in one line how many of the eleven lines are in place.");
        h("adbclient:TAKE BACK", "Deletes Visor's adb key and the saved connection after you press OK again, so the TV needs pairing again.");
        h("ABOUT SETUP MYSELF", "Explains that only the eleven listed lines run and that none of this has been tried on a TV yet.");
        h("adbclient:*", "One line of the setup list with its result.");
        h("CONNECT RESULT", "Shows what the last connect call answered.");
        h("ADB STATE", "Shows whether the adb client is connected to this TV.");
        h("SHELL COMMAND", "Picks one of a few read only commands to run on the TV, because a remote has no keyboard.");
        h("COMMAND LINE", "Shows the exact line that RUN SHELL COMMAND sends to the TV.");
        h("RUN SHELL COMMAND", "Runs the chosen command on the TV through the adb client and shows the answer below it.");
        h("SHELL RESULT", "Shows what the last shell command printed, or why it was refused.");
        h("DISCONNECT", "Closes the adb connection to this TV and keeps the key.");
        h("FORGET ADB KEY", "Deletes Visor's adb key and the saved connection after you press OK again, and the TV needs pairing again.");

        // ---- Setup, LOOK
        h("LAYOUT", "Chooses how your apps are laid out: WHEEL is an arc you spin, GRID is a plain grid of tiles.");
        h("THEME", "Changes the colors of the whole screen, and the two squares next to the name show the theme's colors.");
        h("THEME EDITOR", "Opens the full theme editor: five colors, a readability check, and theme files you can save and share.");
        h("COLOR", "Picks which of the five theme colors the three sliders below change.");
        h("HEX", "Shows the color you are editing as a hex code such as #FF2E97.");
        h("READABILITY", "Says whether the text, accent and panels have enough contrast, or what is hard to read.");
        h("SAVED THEMES", "Lists the theme files found in the themes folder.");
        h("LOAD THEME", "Loads the theme file picked above into the CUSTOM theme.");
        h("THEME NAME", "The name the theme file is saved under.");
        h("SAVE THEME FILE", "Writes your colors to a theme file in the themes folder, ready to share.");
        h("RELOAD THEMES", "Looks in the themes folder again after you pushed a new file with adb.");
        h("THEMES FOLDER", "Shows the folder on the TV where theme files go.");
        h("RESET THEME EDITOR", "Forgets the editor's colors and goes back to the two color mixer for the CUSTOM theme.");
        h("CUSTOM COLORS", "Opens sliders to mix your own two colors, which then become the CUSTOM theme.");
        h("CLOCK", "Shows the time with AM and PM when set to 12 HOUR, or on a 24 hour clock when set to 24 HOUR.");
        h("STATS PANEL", "ON shows a small readout of network speed, memory, storage and Visor's own frame rate.");

        // ---- Setup, MOTION
        h("REDUCE EFFECTS", "ON turns off the heavy motion for slower boxes, so panels appear at once and text only fades in.");
        h("PAN DIRECTION", "Sets which way the background drifts as you move: FOLLOW goes with you, OPPOSITE goes against you.");
        h("WHEEL STICK", "Picks the thumbstick that spins the wheel, RIGHT or LEFT, and the other stick moves around like the D-pad.");
        h("WHEEL STICK SPEED", "Sets how fast the stick spins the wheel, from 25% (slow) to 500% (very fast), and it never runs away.");
        h("GYRO SWAY", "ON tilts the focused tile as you tilt the controller, if the controller has motion sensors.");
        h("GYRO SENSOR", "Shows whether a motion sensor was found on the controller, and OK checks again.");
        h("GYRO DIRECTION", "Sets which way the tile tilts: FOLLOW tilts with the controller, OPPOSITE tilts against it.");
        h("GYRO STRENGTH", "Sets how far the tile tilts for each turn of the controller, from 25 (slight) to 200 (big).");
        h("POINTER EFFECTS", "ON adds a glow that follows the pointer, and in grid mode it pushes nearby tiles away.");
        h("EFFECT STRENGTH", "Sets how strong the pointer glow and push are, from 0 (none) to 100 (full).");
        h("GLOW SIZE", "Sets how big the pointer glow is, from 50 (small) to 150 (large).");
        h("THEMED CURSOR", "ON swaps the plain arrow for a cursor in the colors of your theme.");
        h("HIDE SYSTEM CURSOR", "ON hides Android's own cursor so only Visor's cursor shows.");
        h("POINTER SEEN", "Shows whether Visor has received any mouse or touchpad movement yet, and OK checks again.");

        // ---- Setup, ANIMATIONS
        h("OPTIONS FLYOUT", "Opens the settings for the menu animation: typing style, speed, glide and more.");
        h("HOW IT WORKS", "Explains the animation settings in short: one set of options drives every menu, and any key finishes an animation.");

        // ---- Setup, SOUND
        h("SOUND PACK", "Chooses which set of sounds Visor plays: BUILT-IN is made in code, the others come from your files.");
        h("VOLUME", "Sets how loud Visor's own sounds are, from 0 (silent) to 100 (full).");
        h("MUTE", "ON silences all of Visor's sounds without changing the volume.");
        h("INSTALL PACK", "Opens a list of zip files you can unpack into a sound pack, and of packs you can switch to.");
        h("sndmatch:MATCH SOUND", "Left and Right pick the file for this Visor sound, and OK plays it.");
        h("sndmatch:SAVE", "Keeps these choices in the pack file of this pack and switches to it.");
        h("sndmatch:PUT IT BACK", "Sets every sound back to how it was when this screen opened.");
        h("install:MATCH  *", "Opens the list of Visor sounds so you can change which file each one plays.");
        h("tab:MOVING", "The sounds for moving, choosing and going back.");
        h("tab:MENUS", "The sounds for menus, the flyout, switches and the volume boxes.");
        h("tab:ALERTS", "The sounds for opening apps, errors, notes and voice reply.");
        h("tab:OTHER", "The sounds for a loaded pack, a finished test and a change of input.");
        h("RELOAD PACKS", "Looks for new sound pack folders and zip files, and installs any new zips.");
        h("TEST SOUNDS", "Opens a list where each Visor sound plays once when you press OK.");
        h("PACK STATUS", "Shows how the chosen sound pack loaded and which sounds it replaced.");
        h("ZIP STATUS", "Shows the result of the last sound pack zip that Visor looked at.");
        h("FOLDER", "Shows the folder on the TV where sound pack folders or zip files go.");

        // ---- Setup, PAD
        h("HAPTICS", "ON makes the controller rumble as you move and select, and OFF keeps it still.");
        h("RUMBLE STRENGTH", "Sets how hard the controller rumbles, from OFF through 25%, 50% and 75% up to 100%.");
        h("FEEL", "Picks the rumble style: CRISP is short and sharp, SOFT is longer and gentler, HEAVY is stronger.");
        h("WHEEL HUM", "ON adds a rumble that builds the longer you keep spinning the wheel.");
        h("RUMBLE STATUS", "Shows whether Visor found a controller that can rumble.");
        h("TEST HAPTICS", "Opens a list where each rumble pattern plays once when you press OK.");
        h("LIGHT BAR", "Sets the controller's light bar: OFF, MATCH THEME uses your theme color, CUSTOM uses the color you pick.");
        h("LIGHT COLOR", "Opens sliders to pick the light bar color, and turns the light bar to CUSTOM.");
        h("LIGHT BRIGHTNESS", "Sets how bright the light bar is, from 0 (dark) to 100 (full).");
        h("PULSE ON LOCK-ON", "ON flashes the light bar for a moment each time the lock-on frame settles on a tile.");
        h("LIGHT STATUS", "Shows whether this box lets Visor control the controller's light bar.");
        h("PLAYER LEDS", "Sets what the controller's five small lights show: OFF, WHEEL POSITION, BATTERY LEVEL or a LOCK-ON FLASH.");
        h("PLAYER LEDS STATUS", "Shows whether the controller's player lights can be controlled.");
        h("GAMEPAD TEST", "Opens a full screen check that lights each button as you press it, in a FULL or QUICK mode.");
        h("3D MODEL DETAIL", "FULL draws every triangle of the controller model in the gyro test, LIGHT draws a 12,000 triangle version that is easier on a slow box.");
        h("GYRO TEST", "Opens a 3D controller that turns with your real one, so you can see the motion sensor work.");
        h("GYRO CALIBRATION", "Walks you through three steps that measure the sensor's resting error and which way its axes point.");
        h("CALIBRATION", "Shows the saved gyro calibration for the connected controller.");
        h("RESET CALIBRATION", "Deletes the saved gyro calibration for the connected controller, and asks you to press OK again first.");
        h("CONTROLLER REPORT", "Writes a report of what this box exposes about your controller, which helps when something does not work.");
        h("OPENING APPS FROM THE OVERLAY", "Shows whether Android let the overlay open an app: WORKS, BLOCKED BY ANDROID or NOT TRIED YET.");
        h("SHOW ENABLE COMMANDS", "Opens the adb commands that turn the PS menu over apps on or off.");
        h("TEST PS OVERLAY", "Opens the PS menu over whatever is on screen, to check that the overlay window works.");
        h("OVERLAY CAPTURE", "ON lets Visor take the PS button over other apps, and OFF gives the button back to every app.");
        h("GAMES KEEP THE PS BUTTON", "ON leaves the PS button to games, so Visor's menu opens only over other apps.");
        h("PS BUTTON APPS", "Opens a list of every app where you can choose whether Visor or the app gets the PS button.");

        // ---- Setup, APPS
        h("ADD APP", "Lists every app on the box, including ones Android TV hides, so you can add it to the wheel.");
        h("SHOW ALL APPS", "ON also shows apps that Android TV normally leaves off the launcher.");
        h("SHOW HIDDEN APPS", "ON brings back the apps you hid from the wheel, and OFF keeps them out of sight.");
        h("RECENT APPS IN DOCK", "ON puts your recently opened apps in the dock after a divider.");
        h("RECENT COUNT", "Sets how many recent apps the dock shows, from 0 to 8.");
        h("RECENTS SOURCE", "Chooses where recents come from: VISOR counts only apps opened from Visor, SYSTEM USAGE asks Android.");
        h("USAGE ACCESS", "Shows whether Android's usage history is allowed, which only SYSTEM USAGE needs, and OK checks again.");
        h("ICON MODE", "Chooses how icons look: SHARPER uses the biggest art on a dark plate, ORIGINAL shows each app's own icon.");
        h("ICON PACK", "Picks a set of replacement icons from your icons folder, or NONE to use each app's own.");
        h("ICON PACK STATUS", "Shows how the chosen icon pack loaded and how many icons it replaced.");
        h("RELOAD ICONS", "Reads the icons folder again so new pictures and packs show up.");
        h("CUSTOM ICON FOLDER", "Shows the folder on the TV where your own icon pictures or icon pack zips go.");
        h("RESET LAYOUT", "Puts the wheel order back to the start and clears hidden apps, dock pins and apps you added, after you press OK again.");

        // ---- 2.36 the menus of the new Setup
        h("ADVANCED", "Opens the rows of this screen that you rarely need to change.");
        h("LOOK", "Opens the layout, colors, clock, wallpaper, icons, screensaver, brightness and effects.");
        h("SOUND AND FEEL", "Opens the sound pack, volume, rumble, light bar and player lights.");
        h("settings:CASTING", "Opens AirPlay and Miracast, so phones and computers can show their screens on this TV.");
        h("casting:AIRPLAY", "For Apple devices: OFF, always in the background, or a control center switch.");
        h("casting:MIRACAST (WINDOWS)", "Windows 10 and 11 project with Win+K on the same Wi-Fi, and Visor needs its ADB set up.");
        h("casting:RECEIVER NAME", "The name your phone or computer shows in its list of screens.");
        h("casting:TYPE A NAME", "Type your own name for this TV with the keyboard, the Google TV phone app or a Bluetooth keyboard.");
        h("casting:REQUIRE CODE", "For AirPlay only, ON makes a new phone type a 4 digit code, shown over other apps with the PS menu service on.");
        h("casting:STATUS", "What both receivers are doing and the address of this TV, and OK reads it again.");
        h("castadv:RESOLUTION", "The largest picture a sender may send, and how many pictures a second it may send at most.");
        h("castadv:PICTURE TIMING", "QUICK shows each picture at once, and SMOOTH holds pictures and sound back a moment so motion comes out even.");
        h("casting:CAST CHECK", "Tests which resolution this TV can decode, and shows how the last Miracast session went.");
        h("castcheck:BEFORE YOU CAST", "Casting is on already, and the check only measures.");
        h("castcheck:RUN IT", "Starts the check, which takes about 15 seconds and stops with Back.");
        h("castcheck:NOT NOW", "Goes back to Casting, and this is not asked again.");
        h("castcheck:RUN THE CHECK", "Decodes three test pictures for about 15 seconds, and Back stops it.");
        h("castcheck:RESULT", "The best resolution the check passed on this TV.");
        h("castcheck:USE IT", "Sets RESOLUTION to the best mode the check named.");
        h("castcheck:720P 60", "How the decoder did with 1280 by 720 at 60 pictures a second.");
        h("castcheck:1080P 30", "How the decoder did with 1920 by 1080 at 30 pictures a second.");
        h("castcheck:1080P 60", "How the decoder did with 1920 by 1080 at 60 pictures a second.");
        h("castcheck:THIS TV", "The video decoder that was tested and what the screen can show.");
        h("castcheck:WI-FI", "The band and link speed when the check ran, where Android tells them.");
        h("castcheck:LAST CAST", "What the last Miracast session measured, which is the only test of the sender and the Wi-Fi.");
        h("castcheck:ABOUT THE CHECK", "What the check does and what it cannot tell.");
        h("castadv:H.265", "Lets the phone send newer HEVC video, which only helps if the box can decode it.");
        h("castadv:AUDIO LATENCY", "How long sound waits before it plays, so raise it if sound stutters.");
        h("castadv:PICTURE FIT", "For a mirrored landscape picture, FIT shows all of it, STRETCH fills the TV and ZOOM cuts the edges.");
        h("castadv:OVERSCAN SIZE", "Makes the mirrored picture or video smaller or larger on the TV, and 100 is normal.");
        h("castadv:OVERSCAN WIDTH", "Makes only the width of the picture smaller or larger, and 100 is normal.");
        h("castadv:OVERSCAN HEIGHT", "Makes only the height of the picture smaller or larger, and 100 is normal.");
        h("castadv:RESET OVERSCAN", "Puts the overscan size, width and height back to 100.");
        h("castadv:LOG", "Shows what the casting receivers wrote down, newest first.");
        h("airlog:DETAILED LOG", "ON writes much more about each connection, for tracking down a problem.");
        h("airlog:REFRESH LOG", "Reads the casting log again.");
        h("airlog:CLEAR CASTING LOG", "Deletes every line of the casting log.");
        h("airlog:NO LOG YET", "Nothing has been written to the casting log yet.");
        h("airlog:LINE *", "One line of the casting log, newest first.");
        h("phone:TESTS", "Opens the checks for mouse and keyboard, play on TV and iPhone alerts.");
        h("IPHONE AND IPAD ALERTS", "Shows the alerts of one iPhone or iPad on this TV, over Bluetooth.");
        h("ALERTS ON THIS TV", "ON keeps the Bluetooth link in the background and shows new iPhone or iPad alerts as notes.");
        h("ALERTS STATUS", "Says whether the alerts are on, connected or waiting, and what is in the way if they cannot run.");
        h("PAIR AN IPHONE OR IPAD", "Shows this TV to the iPhone or iPad, so you can pick it in the Bluetooth settings there.");
        h("settings:PHONE LINK", "Opens the phone link switch, paired phones, the address, players, Spotify and checks.");
        h("DIAGNOSTICS", "Opens the checks for the mouse and keyboard, Play on TV and iPhone or iPad alerts.");
        h("PLAY ON TV", "Picks the apps that play what a paired phone sends to this TV, for videos and YouTube.");
        h("SPOTIFY", "Opens the Spotify tile switch and signs Spotify out of this TV.");
        h("TESTS", "Opens the controller, sound, note, transition, screen wake and dim tests.");
        h("CONTROL CENTER TILES", "Opens the control center sections, where you hide tiles or move them.");
        h("PS BUTTON STATUS", "Says whether the PS button reaches Visor and whether its menu can open over other apps.");

        // ---- Setup, SYSTEM
        h("OPEN GOOGLE TV HOME", "Opens the stock Google TV home screen for a moment.");
        h("DEFAULT HOME APP", "Opens Android's own page for choosing which app is your home screen.");
        h("ANDROID SETTINGS", "Opens the box's normal Android settings.");
        h("DEFAULT HOME", "Shows whether Visor is the home screen that the Home button opens.");
        h("HOME ADB COMMANDS", "Opens the adb commands that make Visor the default home screen, and how to undo them.");
        h("VERSION", "Shows which version of Visor is installed.");
        h("FONTS", "Shows whether Visor's own fonts loaded or the plain system font is used instead.");
        h("REMOTE MODE UI", "AUTO adapts the screens to a TV remote, so Right opens a deeper row and Left goes back, and OFF keeps the gamepad look.");
        h("REMOTE MENU KEY", "Picks the remote key that opens Setup on a press and the control center on a hold, PRESS A KEY learns any key and OFF turns it off.");
        h("INPUT LAB", "Press a remote key, then a pad button, and it shows the device, source numbers and verdict Visor gave each one.");
        h("INPUT", "Shows which kind of input Visor is reacting to now: REMOTE, GAMEPAD or POINTER.");

        // ---- Gamepad test chooser
        h("FULL TEST", "Starts the gamepad test where buttons stay lit, and it ends in confetti once all 16 are pressed.");
        h("QUICK TEST", "Starts the gamepad test where a button lights only while you hold it, which is good for finding a flaky one.");
        h("HOW TO EXIT", "Tells you the ways out of the test, since the test takes over all the buttons.");
        h("OPTIONAL BUTTONS", "Explains that the PS button and touchpad click are shown but not counted, since many boxes swallow them.");

        // ---- Options flyout (rows made from the animation schema)
        h("PREVIEW", "Plays the real menu animation on a sample app so you can see your settings at work.");
        h("ANIM.TEXT", "Picks how menu text appears: TYPE writes it letter by letter, FADE fades it in, NONE shows it at once.");
        h("ANIM.DIR", "Sets the direction the text types in: LEFT TO RIGHT or RIGHT TO LEFT, and the rows mirror to match.");
        h("ANIM.SPEED", "Sets how fast TYPE writes letters, from 40 to 200 characters per second.");
        h("ANIM.STAGGER", "Sets the delay between one row starting and the next, from 0 (together) to 200 milliseconds.");
        h("ANIM.CURSOR", "ON shows a block cursor on the line that is being typed.");
        h("ANIM.SOUND", "ON plays the quiet tick while text types and the sounds for opening and closing.");
        h("ANIM.GLIDE", "ON lets the app's icon glide to the side when a menu opens, and OFF makes it jump.");
        h("ANIM.SIDE", "Sets which side of the screen the app menu opens on, LEFT or RIGHT.");
        h("ANIM.SCALE", "Makes every animation faster or slower at once, from half the normal time (quick) to double the time (slow).");
        h("ANIM.STYLE", "Picks the panel look: SOLID is a dark panel, GLASS lets the screen show through.");
        h("ANIM.SCREEN.*", "Turns the animation on or off for this one screen, and REDUCE EFFECTS still wins.");
        h("SCREENS", "Explains the switches below: turn one off to show that screen without any animation.");
        h("RESET TO DEFAULTS", "Puts every animation option back to its starting value, and asks you to press OK again first.");
        h("SAVED AS", "Shows the name these options are saved under, which a future theme file can set too.");
        h("preview:*", "Pretends to be a real menu row so you can see the animation, and OK or BACK returns to the options.");
        h("THIS IS A PREVIEW", "Tells you that nothing on this screen changes your apps.");

        // ---- Home adb commands
        h("homecmds:NOW", "Shows whether Visor is the default home screen right now.");
        h("1. MAKE VISOR THE HOME ROLE", "The first adb command: it gives Visor the home role, which is the main step.");
        h("2. SET THE HOME ACTIVITY", "The second adb command: it also sets Visor's home screen as the preferred one.");
        h("3. ONLY AFTER A DAY WITHOUT TROUBLE AND A REBOOT TEST", "An optional third command that disables Google TV's launcher, so only try it after a day of trouble free use.");
        h("UNDO STEP 3", "The adb command that turns Google TV's launcher back on.");
        h("WHY HOME STILL OPENS GOOGLE TV", "Explains that Google TV's launcher wins the Home button while it is enabled, which is not a Visor bug.");

        // ---- Install pack
        h("STORAGE NOT AVAILABLE", "Tells you the TV's storage could not be read, so try again later.");
        h("install:ZIP  *", "A zip file in the sound packs folder: OK unpacks it into a sound pack and switches to it.");
        h("install:BUILT-IN", "Switches back to the sounds Visor makes itself.");
        h("install:PACK  *", "An installed sound pack: OK switches to it.");
        h("NO ZIPS YET", "Tells you there is no zip file to install, and where to put one.");
        h("FROM A PHONE (TERMUX)", "Shows the one command that sends a sound pack zip from your phone to the TV.");
        h("install:LAST RESULT", "Shows what happened the last time Visor looked for sound pack zips.");

        // ---- Controller report
        h("NEEDS ANDROID 12", "The controller report needs Android 12, and this box is older.");
        h("SAVED TO", "Shows the file where the report was written, so you can copy it off the TV.");
        h("report:LAST TEST", "Shows the result of the last light bar color test.");
        h("TEST RED", "Turns the controller's light bar red, to check that Visor can control it.");
        h("TEST GREEN", "Turns the controller's light bar green, to check that Visor can control it.");
        h("TEST BLUE", "Turns the controller's light bar blue, to check that Visor can control it.");
        h("TEST OFF", "Turns the controller's light bar off, to check that Visor can control it.");
        h("WRITE REPORT AGAIN", "Collects the controller details again and writes a fresh report.");
        h("report:*", "One finding in the controller report, shown in full as a line of text.");

        // ---- Change icon
        h("PACKAGE", "Shows the app's package name, which is also the name to give your own icon file.");
        h("MATCHING FILE", "Shows which picture of yours Visor found for this app, or that none was found.");
        h("HOW TO ADD ONE", "Shows the adb command that puts your own icon picture in the right place.");
        h("USE CUSTOM ICON", "ON shows your own picture for this app, and OFF goes back to the normal icon.");
        h("NOW SHOWING", "Shows where the icon on screen right now came from.");

        // ---- Custom colors and light bar color
        h("PRIMARY HUE", "Slides the main color around the color wheel, from 0 to 350 degrees.");
        h("PRIMARY SATURATION", "Sets how strong the main color is, from 0 (gray) to 100 (full color).");
        h("PRIMARY BRIGHTNESS", "Sets how bright the main color is, from 30 (dark) to 100 (bright).");
        h("SECONDARY HUE", "Slides the second color around the color wheel, from 0 to 350 degrees.");
        h("SECONDARY SATURATION", "Sets how strong the second color is, from 0 (gray) to 100 (full color).");
        h("SECONDARY BRIGHTNESS", "Sets how bright the second color is, from 30 (dark) to 100 (bright).");
        h("custom:PRESET", "Fills the sliders with a ready made pair of colors to start from.");
        h("light:PRESET", "Fills the sliders with a ready made light bar color to start from.");
        h("DONE", "Goes back to Setup with your custom colors in place.");
        h("HUE", "Slides the light bar color around the color wheel, from 0 to 350 degrees.");
        h("SATURATION", "Sets how strong the light bar color is, from 0 (white) to 100 (full color).");
        h("BRIGHTNESS", "Sets how bright the light bar color is, from 0 (dark) to 100 (full).");
        h("USE THEME CUSTOM PRIMARY", "Copies the main color of your custom theme into the light bar color.");

        // ---- Test sounds and haptics
        h("test:*", "Plays this one once when you press OK, even if the sounds or rumble are switched off elsewhere.");
        h("test:STATUS", "Shows whether a controller that can rumble is connected, and what strength is set.");
        h("test:WHEEL_HUM (1.5 S DEMO)", "Plays a short demo of the hum that builds while you spin the wheel.");

        // ---- Add app and the app actions
        h("SCANNING INSTALLED APPS", "Tells you Visor is still reading the list of apps on the box.");
        h("NO LAUNCHABLE APPS FOUND", "Tells you that Visor found no apps it could start.");
        h("addapp:*", "Opens this app's page, where you can add it to the wheel, pin it to the dock or open it.");
        h("ADD TO WHEEL", "Puts this app on the wheel so it shows with your others.");
        h("ON THE WHEEL", "Shows whether this app is on the wheel and visible or hidden.");
        h("UNHIDE", "Brings this app back onto the wheel.");
        h("PIN TO DOCK", "Pins this app to the dock so it is always one step away.");
        h("REMOVE FROM DOCK", "Takes this app off the dock.");
        h("REMOVE FROM WHEEL", "Takes this app off the wheel, which you added by hand.");
        h("OPEN NOW", "Starts this app right away.");

        // ---- PS button apps
        h("SHOW", "Filters the list: ALL apps, only GAMES, or only the apps you CHANGED.");
        h("NOTHING CHANGED YET", "Tells you that no app has its own PS button choice yet.");
        h("NO APP IS MARKED AS A GAME", "Tells you that Android has not marked any installed app as a game.");
        h("psapps:DEFAULT", "Explains who gets the PS button for apps you have not changed.");
        h("psapps:*", "Chooses who gets the PS button in this app: VISOR opens Visor's menu, THE APP keeps the button for itself.");

        // ---- PS overlay adb commands
        h("pscmds:NOW", "Shows whether the PS menu over other apps is on right now.");
        h("OTHER ACCESSIBILITY SERVICES ON", "Shows how many other accessibility services are on, since the commands must keep them.");
        h("EASIEST: FROM TERMUX ON YOUR PHONE", "Shows the one command that turns the PS menu on from your phone, and it keeps other services safe.");
        h("IF IT SWITCHES ITSELF OFF AGAIN", "Some TVs keep switching the PS menu service off for a sideloaded app, and this command lets Visor keep it on.");
        h("OR 1. ADD VISOR'S SERVICE", "The first adb command by hand: it lists Visor's service as an accessibility service.");
        h("2. TURN ACCESSIBILITY ON", "The second adb command by hand: it switches accessibility on.");
        h("TURN IT OFF", "The command that turns the PS menu back off.");
        h("OR BY HAND (VISOR WAS THE ONLY ONE)", "The adb command that clears the accessibility list, safe only when Visor was the single service.");
        h("BY HAND: OTHER SERVICES ARE ON, KEEP THEM", "The adb command that reads the current accessibility list so you can keep the other services.");
        h("THEN PUT THAT LIST BACK WITH THIS ADDED AT THE END", "The text to add at the end of that list, after a colon.");
        h("AND", "The adb command that switches accessibility on after you set the list.");
        h("TURN IT OFF (KEEPS THE OTHERS)", "The command that turns the PS menu off and leaves your other services alone.");
        h("WHY ADB", "Explains that Android 13 and newer block this setting in the menus, and adb is allowed.");
        h("STUCK IN AN APP", "Tells you how to get out: hold PS for 4 seconds, or set OVERLAY CAPTURE to OFF.");
        h("IF THE PS BUTTON NEVER ARRIVES", "Explains that some boxes eat the PS button before any app, and then the overlay cannot work.");
        h("AFTER A GOOGLE TV UPDATE", "Tells you to run the enable command again if the menu stops opening.");

        // ---- 2.6 button remap: the REMAP tab
        h("LEARN A BUTTON", "Opens a screen where you press any remote button to see its name and codes, and whether Visor and the service can catch it.");
        h("REMAP OUTSIDE VISOR", "Shows whether remaps also work in other apps, which they do only while the overlay service is on.");
        h("REMAPS ON", "OFF pauses every button remap and combo without deleting any of them.");
        h("LOW BATTERY NOTE", "A note when a controller battery is at 20 percent, and again at 10.");
        h("REMAP IN GAMES", "ON lets remaps work in games too, and OFF leaves every button alone in the apps marked as games.");
        h("RESET ALL REMAPS", "Removes every button remap and turns the advanced switches off, after you press OK again.");
        h("ADVANCED REMAP", "Opens a warning first, then the system buttons such as the D-pad, OK, Back, media and volume.");
        h("remapkey:SHORT PRESS", "Picks what happens when you tap the button, from a list of actions.");
        h("remapkey:LONG PRESS", "Picks what happens when you hold the button for half a second, from the same list.");
        h("CLEAR THIS BUTTON", "Puts this button back to default, after you press OK again.");
        h("WHERE IT WORKS", "Tells you where this remap can act, since Android may keep some buttons for itself.");
        h("remapapp:*", "Picks this app for LAUNCH APP, and the button opens it from then on.");
        h("IF NAVIGATION BREAKS", "Lists the three ways out if a remap leaves you unable to move around.");
        h("SYSTEM WIDE NAVIGATION REMAP", "ON lets the D-pad, OK and Back run actions in every app, after a last warning, and OFF keeps that to Visor.");
        h("REMAP HOME", "Lets the Home button run an action, behind a last warning, and only if the service has seen Home.");
        h("SWAP OK AND BACK IN VISOR", "Makes OK act as Back and Back act as OK inside Visor only, and other apps keep the normal buttons.");
        h("SWAP LEFT AND RIGHT IN VISOR", "Makes left act as right and right as left inside Visor only, which suits a left handed layout.");
        h("TURN OFF ADVANCED REMAP", "Clears every system button remap and locks advanced remap again, after you press OK again.");
        for (RemapKey.Def d : RemapKey.all()) h("REMAP.KEY." + d.code, d.help);
        h("REMAP.KEY.OTHER", "Sets what this learned button does, on a short press and on a long press.");
        for (int a = 0; a < RemapAction.COUNT; a++) h(RemapAction.helpId(a).toUpperCase(Locale.ROOT), RemapAction.help(a));
        h("REMAP.ACT.SAME", RemapAction.SAME_HELP);

        // ---- 2.8 control center, task manager, game profiles, touchpad volume
        h("TOUCHPAD VOLUME", "OFF, or the controller key to hold while you drag a finger on the touchpad to change the volume.");
        h("TOUCHPAD DIRECTION", "Chooses whether dragging up and down or left and right changes the volume.");
        h("TOUCHPAD SENSITIVITY", "How many volume steps a drag across the whole touchpad makes: fewer is calmer, more is quicker.");
        h("TOUCHPAD INVERT", "ON flips the direction, so the drag that raised the volume lowers it.");
        h("TOUCHPAD SEEN", "Shows what the touchpad last reported when you press OK, and the D-pad with the key held is the fallback if it stays empty.");
        h("GAME PROFILES", "Opens the apps that have a display profile, to lower the picture size for a heavy game and put it back after.");
        h("RESTORE DISPLAY", "Puts the display size and density back to the panel's own values and drops any applied game profile.");
        h("psmenu:*", "Shows or hides this tile in the control center, or moves it up or down inside its section.");
        h("PROTECTED APPS", "Shows how many apps are kept out of CLOSE ALL BACKGROUND by you, besides Visor and the app in front.");
        h("CLEAR PROTECT LIST", "Empties the list of apps you protected from CLOSE ALL BACKGROUND.");
        h("RESET PS MENU", "Shows every tile again in the original order.");

        // ---- 2.23 notifications
        h("NOTIFICATIONS", "Opens the pop up and wake scene settings for notes from the TV and from a paired phone.");
        h("SHOW NOTIFICATIONS", "ON shows pop ups and the wake scene for notes, and OFF ignores every note.");
        h("NOTIFICATION ACCESS", "Shows whether Android lets Visor read notifications, and OK opens the Android page where you allow it.");
        h("GRANT WITH ADB", "Shows the one adb line that gives Visor notification access from your phone or computer.");
        h("OVERLAY SERVICE", "Shows whether the PS overlay service runs, because pop ups over other apps need it.");
        h("PHONE LINK", "ON lets a paired phone send notes to this TV over your home network, and OFF stops the receiver.");
        h("LINK STATUS", "Shows whether the phone receiver is listening, or why it is not.");
        h("LINK ADDRESS", "Shows the box's address and port, which the phone needs if it cannot find the TV by itself.");
        h("LINK PORT", "Picks the port the phone receiver uses, and changing it restarts the receiver.");
        h("LINK KEEP ALIVE", "ON keeps the phone link answering while the TV idles, with a Wi-Fi lock, a bounded wake lock and a quiet service, and OFF uses the least power.");
        h("PAIRED DEVICES", "Opens the list of phones that may send notes, where you pair a new one or remove one.");
        h("PER-APP RULES", "Opens the apps that posted notes, to choose which may wake the TV and which notes stay until cleared.");
        h("TOAST TIME", "Sets how long a pop up stays on screen before it leaves, from 4 to 15 seconds.");
        h("SCENE TIME", "Sets how long the note scene stays up after a wake, before Visor puts the TV back to sleep if you pressed nothing.");
        h("TOAST POSITION", "Puts the pop ups at the top or the bottom, on the right side for VISOR and on the left side for DISCORD.");
        h("NOTE STYLE", "VISOR is Visor's own card, DISCORD is a dark rounded card with the sender's picture that slides in from the left.");
        h("VOICE REPLY", "ON lets you hold OK on a flyout to answer a note that can take a reply.");
        h("REPLY KEY", "Sets the key you hold to speak a reply, a long press of OK by default.");
        h("MUTE GOOGLE BEEP", "ON mutes the TV's media sound for a moment when listening starts and stops, so the speech beep is not heard.");
        h("REPLY LANGUAGE", "Picks the language the speech service listens for.");
        h("SEND WITHOUT REVIEW", "ON sends the words as soon as you let go, OFF shows them first and waits for OK.");
        h("MICROPHONE ACCESS", "Shows whether Android lets Visor use the microphone, and OK asks for it.");
        h("REPLY TEST NOTE", "Posts a repliable note that sends nothing, to try speaking a reply.");
        h("NOTE CLOCK FONT", "Opens a preview of the big clock in the note scene so you can pick one of four heavy condensed fonts.");
        h("FLYOUT UP", "Chooses what pressing Up twice does on the notification flyout.");
        h("FLYOUT DOWN", "Chooses what pressing Down twice does on the notification flyout.");
        h("FLYOUT LEFT", "Chooses what pressing Left twice does on the notification flyout.");
        h("FLYOUT RIGHT", "Chooses what pressing Right twice does on the notification flyout.");
        h("CONTROL CENTER VOLUME STYLE", "Draws the volume box of the control center as a bar, an upright bar or a knob.");
        h("CONTROL CENTER BRIGHTNESS STYLE", "Draws the brightness box of the control center as a bar, an upright bar or a knob.");
        h("KNOB DIRECTION", "Sets which way the control center knobs turn as the value goes up.");
        h("HOME NOTES BUTTON", "Shows a button on the home screen that opens your notifications, with the unread count.");
        h("PREVIOUS VERSION", "The one version Visor keeps from before the last update, for rolling back.");
        h("ROLL BACK", "Puts the version before the last update back, after you confirm twice.");
        h("FLYOUT ARROWS", "ON draws the arrows outside the card and one line in the middle, OFF keeps the four pills inside it.");
        h("TRANSITION", "Picks how the note scene appears on a wake and leaves on sleep or Back, from FADE, CRT, TILES, GLITCH, MATRIX or RANDOM.");
        h("TRANSITION OUT", "Gives the scene its own style for leaving on sleep or Back, and SAME AS WAKE uses the TRANSITION row for all three.");
        h("WAKE PANEL DELAY", "Holds the wake scene black for this long after the screen is on, so the transition starts when the TV panel shows a picture.");
        h("SLEEP SETTLE", "Waits this long after the sleep transition ends and before the screen locks, with the scene already black.");
        h("PREVIEW TRANSITION", "Plays the wake, sleep and Back transitions on a mock scene so you can see the style without waiting for a note.");
        h("EXPAND KEY", "Sets the remote key that expands a collapsed pop up, PS MENU KEY by default, which is the key that opens the control center.");
        h("CLEAR ANIMATION", "FULL slides the cleared cards up while their text is typed away, FADE ONLY just fades them, and OFF removes them at once.");
        h("DREAM NOTE TEST", "Starts the screensaver preview, sends a test note after 3 seconds and clears it 6 seconds later, so both transitions play.");
        h("PREVIEW CLEAR", "Posts three test notes and clears them two seconds later, so you can watch the clear animation.");
        h("DO NOT DISTURB", "OFF shows pop ups as normal, and 1 HOUR or UNTIL I TURN IT OFF hides them and keeps the TV asleep.");
        h("NOTE SOUND FILE", "DEFAULT uses the note sound of the sound pack or the built in tone, or pick one sound file from your sound pack folders.");
        h("NOTE SOUND", "ON plays a short tone when a new note arrives.");
        h("RUMBLE ON NEW NOTE", "ON gives the controller a short buzz when a new note arrives, if one is connected.");
        h("TEST NOTE", "Posts a test note so you can see how a pop up looks and which key opens it.");
        h("WAKE TEST", "Gives you 10 seconds to turn the TV off, then wakes it and plays the wake transition, and the TURN_SCREEN_ON appop must be allowed.");
        h("WAKE RESULT", "Shows what the last wake test found, including the adb line if Android refused.");
        h("SLEEP TEST", "Plays the sleep transition after 5 seconds, locks the screen, and reads the screen state again to see whether the box slept.");
        h("SLEEP RESULT", "Shows what the last sleep test found.");
        h("PACK PRESET", "Picks which preset Visor uses, or BUILT-IN (NONE) to go back to what you had before the first preset.");
        h("PACK BUDGET", "Sets the most room all presets together may take on this TV, from 16 to 256 MB, and a send that would go over is refused.");
        h("PACKS ON TV", "Shows how many presets the TV holds and how much of the budget they use.");
        h("MANAGE PRESETS", "Opens the list of presets on this TV, where you mark favorites and delete one.");
        h("PACK LINK", "Says whether PHONE LINK is on, because presets arrive over the same phone link as notes.");
        h("ABOUT PACKS", "Explains that presets come from the Visor Link app, that favorites are kept first, and that the adb scripts still work.");
        h("NO PRESETS YET", "No preset has been sent from a phone yet.");
        h("packlist:DELETE  *", "Deletes this preset and its files from the TV after you press OK again.");
        h("packlist:*", "Marks this preset as a favorite, which the TV keeps first, or as normal.");
        h("NOTIFICATION LAB", "Opens the last 20 raw notifications and the reason Visor showed or skipped each one.");
        // ---- 2.29 link keep alive and link log
        h("LINK LOG", "Opens the phone receiver's own log: requests, wakes, power state, network changes and how fast notes reached the screen.");
        h("MOUSE AND KEYBOARD CHECK", "Tries the virtual mouse and keyboard on this TV once and shows a short code you can report.");
        h("IN CONTROL NOW", "Names the phone that is the mouse and keyboard of this TV right now.");
        h("MAY CONTROL THE TV", "This phone may be mouse and keyboard here, and OK twice takes that away.");
        h("PLAY ON TV PLAYER", "Picks the app that plays videos a phone sends, or makes the TV ask which one every time.");
        h("YOUTUBE APP", "Picks the app that opens YouTube links a phone sends, like SmartTube, or asks every time.");
        h("TWITCH APP", "Picks the app that opens Twitch links a phone sends, or makes the TV ask which one every time.");
        h("PLAY TEST", "Plays a short clip from this TV in a player you pick, and says how much of it the player read.");
        h("IPHONE ALERTS TEST", "Finds out whether this TV can read the alerts of an iPhone or iPad over Bluetooth, as a watch does.");
        h("SPOTIFY TILE", "Shows or hides the Spotify row at the bottom of the control center SYSTEM page.");
        h("SPOTIFY SIGN OUT", "Deletes Spotify from this TV, and you can also remove the app on your Spotify account page.");
        h("LINK HEALTH", "Shows whether the receiver listens now, when the last request came and what LINK KEEP ALIVE holds.");
        h("LATENCY", "Shows how long the last 20 phone notes took on the TV, from the request arriving to the card being drawn.");
        h("POWER NOW", "Shows the power state of the box now: Doze, battery saver, Low Power Standby, battery optimization and the standby bucket.");
        h("LAST WAKE", "Shows what the last wake by a note found, including the screen state before and after and the try that worked.");
        h("REFRESH LOG", "Reads the log and the numbers again, because this screen does not change by itself.");
        h("CLEAR LINK LOG", "Deletes every line of the link log from memory and from its file after you press OK again.");
        h("ABOUT THE LINK LOG", "Explains that the log stays on this box, where its file is and that no token or note text is written.");
        h("NO LOG YET", "The link log is empty because nothing has happened since it was last cleared.");
        h("linklog:NOTE *", "Shows how one of the last phone notes spent its time on the TV, in milliseconds per step.");
        h("linklog:*", "Shows one line of the link log with its date and time, newest first.");
        h("UPDATES", "Opens the update screen, where Visor looks for a newer version on GitHub and installs it.");
        h("UPDATE STATUS", "Shows the version you have, the newest one found, what the updater is doing and when it last checked.");
        h("CHECK NOW", "Asks GitHub for the newest release now and downloads it if it is newer than this Visor.");
        h("INSTALL NOW", "Installs the downloaded and checked update, and Visor restarts when Android is done.");
        h("AUTO CHECK", "How often Visor asks GitHub for a new version by itself: never, every hour, once a day or once a week.");
        h("BETAS", "ON also offers test builds that GitHub marks as prerelease, and OFF offers plain releases only.");
        h("AUTO INSTALL", "ON installs a downloaded update by itself, but only while Visor home or the screensaver shows, never over a game or video.");
        h("INSTALL PERMISSION", "Says whether Android lets Visor install apps, which the update needs.");
        h("ALLOW INSTALLS WITH ADB", "Shows the one adb line that lets Visor install its own update, if Android has it off.");
        h("ABOUT UPDATES", "Explains where updates come from, what is checked before an install and what the restart needs.");
        h("PAIR NEW DEVICE", "Opens a 2 minute window with a QR code and a 6 digit code that a phone uses to pair.");
        h("REMOVE ALL", "Forgets every paired phone, so none of them can send notes until paired again.");
        h("ABOUT PAIRING", "Explains the pairing window, the token and why the link is plain HTTP on your home network.");
        h("UNMUTE ALL APPS", "Ends every MUTE FOR 1 HOUR you set from a card.");
        h("ABOUT APP RULES", "Explains the three wake rules and what KEEP does.");
        h("NO APPS YET", "No app has posted a note yet, so there is nothing to set.");
        h("ABOUT THE LAB", "Explains that the lab lives in memory only and is gone when Visor restarts.");
        h("NOTHING YET", "No notification has arrived since Visor started.");
        h("notelab:*", "One notification as Android gave it, then what Visor decided.");
        h("noterules:KEEP  *", "ON keeps this app's notes on screen until you clear them, even when the app marks them ongoing.");
        h("noterules:*", "Picks when this app may wake the TV: always, only for a direct message or a mention, or never.");
        h("notedevices:*", "A paired phone, and OK twice removes it so it can no longer send notes.");
        h("profiles:*", "Opens this app's game profile, or starts one for it.");
        h("ADD A PROFILE", "Picks an installed app and gives it a display profile.");
        h("DISPLAY ACCESS", "Says whether Visor may change the display itself, and shows the one adb command that allows it.");
        h("IF THE PICTURE LOOKS WRONG", "Shows the adb line that puts the display back from your phone, even if Visor cannot.");
        h("NO APPS FOUND", "Visor's list of apps is empty, so there is nothing to pick.");
        h("SCALE", "How much of the full picture size the game gets, with the size and density it would use.");
        h("METHOD", "How the profile is applied: game mode, Visor itself, a phone helper, or only showing the commands.");
        h("AUTO RESTORE", "ON puts the display back when the app has been gone for a few seconds, OFF leaves it until you restore it.");
        h("PERFORMANCE MODE FOR THIS GAME", "Makes performance mode always run or never run for this game, or follows the global setting.");
        h("VOLUME FOR THIS GAME", "Sets the music volume when this game comes to the front and puts the old volume back when you leave it.");
        h("LAUNCH WITH PROFILE", "ON applies the profile first when you start the app from Visor, and asks you to keep it the first time.");
        h("WHAT IT DOES", "Explains in plain words what the chosen method does and what it cannot do.");
        h("ADB COMMAND", "Shows the exact commands that turn this profile on and off from adb.");
        h("REMOVE PROFILE", "Deletes this app's profile without changing the display.");

        // ---- 2.12 performance mode
        h("PERFORMANCE MODE", "Opens the settings that close background apps when a game starts, to free memory and CPU for the game.");
        h("MODE", "OFF does nothing, GAMES acts when an app that Android calls a game starts, CHOSEN APPS acts only for the apps you pick.");
        h("CHOSEN APPS", "Opens the list where you turn performance mode on for single apps, for games that Android does not mark as games.");
        h("CLOSE BACKGROUND NOW", "Ends the background processes of your recent apps right away, after you press OK again.");
        h("ABOUT PERFORMANCE MODE", "Explains what performance mode closes, what it leaves alone and that closed apps start again when opened.");
        h("LAST RESULT", "Shows what the last close did, with the free memory before and after.");
        h("EXIT GAME", "Says where the exit game tile is: the control center goes back to Visor and closes the game.");
        h("perfapps:*", "Turns performance mode on or off for this app when MODE is CHOSEN APPS.");

        // ---- 2.10 stick volume
        h("STICK VOLUME", "OFF, or the controller key to hold while you spin the right thumbstick round its rim to change the volume.");
        h("STICK VOLUME SPEED", "How far you spin the stick for one volume step: slow needs a wide spin, faster needs a small one.");
        h("STICK VOLUME INVERT", "ON flips the direction, so a clockwise spin lowers the volume.");

        // ---- 2.31 brightness, idle dim and night light
        h("BRIGHTNESS AND NIGHT LIGHT", "Opens the software dim, the idle dim like SmartTube and the warm night light, all on the controller or the remote.");
        h("BRIGHTNESS", "Sets how bright the picture is, from the floor to 100 percent, by laying a dark layer over everything.");
        h("NIGHT LIGHT", "ON warms the colors like Night Shift, and OFF fades back to the normal picture.");
        h("WARMTH", "Left is less warm and right is more warm, and you see it change while night light is on.");
        h("BEDTIME", "From this time until the night light end time, the colors go on to the warmer bedtime value.");
        h("BEDTIME WARMTH", "How warm the picture gets from bedtime on, never less warm than the WARMTH row.");
        h("NIGHT LIGHT TEST", "Tries each real color method on a test picture, and UP or DOWN fixes one that is too dark or too bright.");
        h("NIGHT LIGHT SCHEDULE", "ON warms slowly up to the start time and cools after the end, and a switch by hand stays until the next one.");
        h("NIGHT LIGHT START", "The time of day the night light schedule turns it on, from 18:00 to 02:00.");
        h("NIGHT LIGHT END", "The time of day the night light schedule turns it off, from 04:00 to 10:00.");
        h("IDLE DIM TIME", "How long with no key, stick or touch before the screen eases down, or OFF, and it never dims while media plays.");
        h("IDLE DIM LEVEL", "How much of the brightness is left when the screen dims by itself, and any key brings it back quickly.");
        h("UNDIM ON MOVEMENT", "Brings a dimmed screen back when the picture moves, for casts only or for every app, which takes a look each few seconds.");
        h("DIM FLOOR", "The darkest the brightness control may go, so you can never black out the screen and lose the menus.");
        h("DIM METHOD", "OVERLAY lays a dark layer over the screen, and EXTRA DIM tries Android's own extra dim and falls back to the overlay if it fails.");
        h("NIGHT LIGHT METHOD", "AUTO uses what the test found, and the two real color methods only work after a yes in that test.");
        h("BRIGHTNESS KEY", "OFF, or the controller key to hold while you move the right stick for brightness, and with R3 it toggles night light.");
        h("BRIGHTNESS STICK", "SPIN turns the right stick round its rim like stick volume, and UP AND DOWN pushes it up for brighter and down for darker.");
        h("BRIGHTNESS INVERT", "ON flips the direction, so the spin or push that made the screen brighter makes it darker.");
        h("DIM TEST", "Fades to the floor, then shows the night light, then goes back, so you can see both on your TV.");
        h("DIM STATUS", "Says which layer dims, which method draws the night light and how warm, and whether media is seen.");
        h("RESET DIM", "Puts the brightness to 100 percent and turns night light off and lets go of Android's own methods, after you press OK again.");

        // ---- 2.9 tutorial and combos
        h("TUTORIAL", "Opens the lessons that teach the controls and the features, starting where you stopped last time.");
        h("COMBOS", "Opens the list of button combos, where two buttons held together run an action.");
        h("NEW COMBO", "Waits for you to hold one button and press another, then asks what the pair should do.");
        h("HOW COMBOS WORK", "Explains that the first button still reaches the app, that only the second is taken, and where combos work.");
        h("COMBOS OUTSIDE VISOR", "Says whether the overlay service is on, which combos need to work over other apps.");
        h("combos:*", "Opens this combo, to change its action or clear it.");
        h("ACTION", "Chooses what this combo does, from the same list as a single button.");
        h("CLEAR THIS COMBO", "Removes this combo, and the two buttons go back to doing only their own jobs, after you press OK again.");
        h("comboact:*", "Makes this the action of the combo.");

        // ---- 2.7 clock, wallpaper and screensaver (LOOK tab and its screens)
        h("CLOCK SECONDS", "ON shows seconds on the clock and ticks once a second, OFF shows hours and minutes and ticks once a minute.");
        h("SECOND CLOCK ZONE", "Adds a small second clock for another city under the main clock and on the screensaver, or OFF for none.");
        h("WALLPAPER", "Chooses the picture behind everything: the built-in skyline, a plain dark background, or a pack from the wallpapers folder.");
        h("WALLPAPER OPTIONS", "Opens the options of the chosen wallpaper pack, such as parallax, dim, tint, zoom and the frame rate cap.");
        h("RELOAD WALLPAPERS", "Unpacks new wallpaper zips from the wallpapers folder and loads the chosen wallpaper again.");
        h("WALLPAPER FOLDER", "Shows where wallpaper packs go on the TV, either as folders or as zip files.");
        h("WALLPAPER STATUS", "Says what is loaded, or why a pack could not be used and Visor fell back to the skyline.");
        h("SCREENSAVER", "Opens the settings of Visor's own screensaver, a clock screen the TV shows when it has been idle.");
        h("wpopts:PACK", "Shows the name, author and type of the loaded pack, and anything Visor fixed in its settings file.");
        h("RESET OPTIONS", "Puts every option of this wallpaper back to its default, after you press OK again.");
        h("WP.PARALLAX", "Sets how far each layer moves with the camera, where 0 keeps the picture still and 200 doubles the pack's own setting.");
        h("WP.PAN", "Sets how fast the picture follows the camera and drifts on the screensaver, where 100 is normal.");
        h("WP.DIM", "Darkens the wallpaper so the menus stay readable, from 0 to 80 percent.");
        h("WP.TINT", "Mixes the theme's accent color into the picture, from 0 to 100 percent.");
        h("WP.ZOOM", "Enlarges the picture, which also gives it more room to move without showing an edge.");
        h("WP.SPEED", "Slows an animated wallpaper by pausing it in short bursts, and it can never play faster than the file.");
        h("WP.FPS", "Caps how many times a second an animated wallpaper redraws, which spares the box's weak graphics chip.");
        h("WP.CUSTOM", "An option that comes from the wallpaper pack itself, and its author decides what it changes.");
        h("SCREENSAVER STYLE", "Chooses what the screensaver shows: CLOCK only, CLOCK AND WALLPAPER, or WALLPAPER ONLY.");
        h("SCREENSAVER DIM", "Sets how dark the screensaver is, from 30 to 95 percent, and a higher number is darker.");
        h("SCREENSAVER MOTION", "ON pans the background slowly and glides the clock to a new place each minute, OFF keeps the picture still and jumps the clock instead.");
        h("SCREENSAVER STATS", "ON adds a small line with the network link and memory use under the clock, OFF leaves it out.");
        h("SCREENSAVER EXIT", "Sets how the screensaver leaves, CROSS FADE melts it into the screen that appears, VIA BLACK fades to black first and CUT jumps.");
        h("PREVIEW SCREENSAVER", "Starts the screensaver now inside Visor, and any key, stick push or pointer move brings you back.");
        h("MUSIC SCREEN", "ON turns the screensaver into a now playing screen while music plays or was paused in the last 5 minutes.");
        h("PHONE MUSIC", "Shows music from a paired phone with Visor Link, and then Up, Down and the volume keys turn the phone's volume.");
        h("MUSIC SCREEN STYLE", "Sets the look of the music screen, NEON has corner brackets and a small glitch, GLASS is a calm frosted card.");
        h("MUSIC SCREEN AFTER", "Opens the music screen after this long without a key while music plays, never over a video or a game.");
        h("MUSIC BARS", "REAL follows the sound and falls back to CALM when Android will not let Visor hear it, CALM is made up, OFF hides them.");
        h("MUSIC BARS ACCESS", "Asks Android for the microphone permission that REAL bars need, Visor records nothing and keeps nothing.");
        h("PREVIEW MUSIC SCREEN", "Shows the music screen now, with a made up song when nothing plays, and Back leaves it.");
        h("MUSIC SOURCE", "Shows which app Visor hears music from, or that the notification listener is off.");
        h("SCREENSAVER STATUS", "Reads Android's settings and says whether the TV will use Visor's screensaver and when it starts.");
        h("OPEN ANDROID SCREENSAVER SETTINGS", "Tries to open the TV's own screensaver page, which some Google TV builds do not have.");
        h("SET AS SYSTEM SCREENSAVER", "Shows the adb commands that make Visor's screensaver the one Android uses.");
        h("savercmds:NOW", "Shows what Android has set for the screensaver right now.");
        h("1. CHOOSE VISOR AS THE SCREENSAVER", "The adb command that names Visor's screensaver as the one to use.");
        h("2. TURN SCREENSAVERS ON", "The adb command that switches screensavers on, which some boxes ship with off.");
        h("3. START IT WHEN THE TV IS IDLE", "The adb command that lets Android start the screensaver when the idle time runs out.");
        h("OPTIONAL: START AFTER 15 MINUTES", "The adb command that sets how long the TV waits before the screensaver starts, here 15 minutes.");
        h("savercmds:FROM A PHONE (TERMUX)", "Shows the one command that does all of this from your phone with the helper script.");
        h("savercmds:UNDO", "The adb command that drops Visor's choice so Android goes back to its own screensaver.");
        h("TRY IT NOW", "The adb command that starts the screensaver preview from your phone without waiting for the idle time.");
    }
}
