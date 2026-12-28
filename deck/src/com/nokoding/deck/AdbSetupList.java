package com.nokoding.deck;

import java.util.Locale;

/**
 * 2.30 SETUP MYSELF: the user's setup list, the one and only list of commands a button may run on the TV. Each item
 * has its setter line and, where Android has one, the read command that checks it afterwards. The lines are the same
 * as the setup lists of docs/adb-commands.md and deck/tools/setup-all.sh. The last three are the Power state lines of
 * 2.29 (setup-all.sh, power group), in the same order (see docs/adb-commands.md, Power state). allows() is the gate: the runner asks it for every line and
 * a line that is not here never reaches the shell. Pure Java.
 */
final class AdbSetupList {
    private AdbSetupList() {}

    static final String PKG = "com.nokoding.deck";
    static final String LISTENER = PKG + "/" + PKG + ".DeckNoteService";

    /** Decides from the text a check command printed whether the setting is in place. */
    interface Match {
        boolean ok(String out);
    }

    static final class Item {
        final String id, title, command, check, help;
        final boolean danger;
        final Match match;

        Item(String id, String title, String command, String check, Match match, boolean danger, String help) {
            this.id = id;
            this.title = title;
            this.command = command;
            this.check = check;
            this.match = match;
            this.danger = danger;
            this.help = help;
        }
    }

    private static Match has(final String... parts) {
        return new Match() {
            @Override public boolean ok(String out) {
                String o = out == null ? "" : out.toLowerCase(Locale.ROOT);
                for (String p : parts) if (!o.contains(p.toLowerCase(Locale.ROOT))) return false;
                return true;
            }
        };
    }

    private static Match allow(final String op) {
        return new Match() {
            @Override public boolean ok(String out) {
                String o = out == null ? "" : out.toLowerCase(Locale.ROOT);
                return o.contains(op.toLowerCase(Locale.ROOT) + ": allow");
            }
        };
    }

    /** am get-standby-bucket prints the number 10 for ACTIVE, and some builds print the name. */
    private static final Match BUCKET = new Match() {
        @Override public boolean ok(String out) {
            String o = out == null ? "" : out.trim().toLowerCase(Locale.ROOT);
            return o.equals("10") || o.contains("active");
        }
    };

    /** Nothing in the list is dangerous. The flag exists so a dangerous line could never run without a confirm. */
    static final Item[] ITEMS = {
        new Item("secure", "SECURE SETTINGS PERMISSION", "pm grant " + PKG + " android.permission.WRITE_SECURE_SETTINGS",
                "dumpsys package " + PKG + " | grep WRITE_SECURE_SETTINGS", has("WRITE_SECURE_SETTINGS: granted=true"), false,
                "Lets Visor write its own secure settings."),
        new Item("listener", "NOTIFICATION ACCESS", "cmd notification allow_listener " + LISTENER,
                "settings get secure enabled_notification_listeners", has(PKG + "/", "DeckNoteService"), false,
                "Lets Visor read notifications."),
        new Item("screenon", "TURN THE SCREEN ON", "appops set " + PKG + " TURN_SCREEN_ON allow",
                "appops get " + PKG + " TURN_SCREEN_ON", allow("TURN_SCREEN_ON"), false,
                "Lets a note wake the TV."),
        new Item("mic", "MICROPHONE", "pm grant " + PKG + " android.permission.RECORD_AUDIO",
                "dumpsys package " + PKG + " | grep RECORD_AUDIO", has("RECORD_AUDIO: granted=true"), false,
                "Lets Visor hear a spoken reply."),
        new Item("bluetooth", "BLUETOOTH NAMES", "pm grant " + PKG + " android.permission.BLUETOOTH_CONNECT",
                "dumpsys package " + PKG + " | grep BLUETOOTH_CONNECT", has("BLUETOOTH_CONNECT: granted=true"), false,
                "Lets the Bluetooth tile name what is connected."),
        new Item("install", "INSTALL APPS", "appops set " + PKG + " REQUEST_INSTALL_PACKAGES allow",
                "appops get " + PKG + " REQUEST_INSTALL_PACKAGES", allow("REQUEST_INSTALL_PACKAGES"), false,
                "Lets the updater install Visor."),
        new Item("usage", "USAGE ACCESS", "appops set " + PKG + " GET_USAGE_STATS allow",
                "appops get " + PKG + " GET_USAGE_STATS", allow("GET_USAGE_STATS"), false,
                "Lets the task manager read app use."),
        new Item("restricted", "RESTRICTED SETTINGS", "appops set " + PKG + " ACCESS_RESTRICTED_SETTINGS allow",
                "appops get " + PKG + " ACCESS_RESTRICTED_SETTINGS", allow("ACCESS_RESTRICTED_SETTINGS"), false,
                "Lets a sideloaded app run an accessibility service."),
        new Item("idle", "BATTERY WHITELIST", "dumpsys deviceidle whitelist +" + PKG,
                "dumpsys deviceidle whitelist", has("," + PKG + ","), false,
                "Keeps Visor out of doze."),
        new Item("bg", "RUN IN THE BACKGROUND", "cmd appops set " + PKG + " RUN_ANY_IN_BACKGROUND allow",
                "cmd appops get " + PKG + " RUN_ANY_IN_BACKGROUND", allow("RUN_ANY_IN_BACKGROUND"), false,
                "Lets Visor keep running behind other apps."),
        new Item("bucket", "STANDBY BUCKET ACTIVE", "am set-standby-bucket " + PKG + " active",
                "am get-standby-bucket " + PKG, BUCKET, false,
                "Puts Visor in the active standby bucket."),
    };

    static int size() { return ITEMS.length; }

    /** True only for a setter or a check line of this list. Nothing else may run from a button. */
    static boolean allows(String cmd) {
        if (cmd == null) return false;
        for (Item it : ITEMS) {
            if (it.command.equals(cmd)) return true;
            if (it.check != null && it.check.equals(cmd)) return true;
        }
        return false;
    }

    /** The setter lines in order, for the docs and the guards. */
    static String[] commands() {
        String[] out = new String[ITEMS.length];
        for (int i = 0; i < out.length; i++) out[i] = ITEMS[i].command;
        return out;
    }
}
