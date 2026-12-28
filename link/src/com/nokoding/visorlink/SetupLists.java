package com.nokoding.visorlink;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * The one time commands that Android does not let an app give itself, as saved lists the ADB TERMINAL runs with its
 * SETUP buttons. Every command here must stay the same as deck/tools/setup-all.sh and docs/adb-commands.md (the
 * groups access, overlay, display, saver, home, notify). A test keeps the literal commands. Pure Java.
 */
final class SetupLists {
    static final String PKG = "com.nokoding.deck";
    static final String LISTENER = PKG + "/" + PKG + ".DeckNoteService";
    static final String DREAM = PKG + "/" + PKG + ".DeckDream";

    /** One step. A plain step is one shell line. The overlay step is special: it reads, merges and writes a list. */
    static final class Step {
        final String title;
        final String command;
        /** False for a step that is harmless to fail (the setup script ignores its failure too). */
        final boolean required;
        final boolean overlay;

        Step(String title, String command, boolean required, boolean overlay) {
            this.title = title;
            this.command = command;
            this.required = required;
            this.overlay = overlay;
        }
    }

    static final class SetupList {
        final String id;
        final String title;
        final String help;
        final List<Step> steps;

        SetupList(String id, String title, String help, Step... steps) {
            this.id = id;
            this.title = title;
            this.help = help;
            this.steps = Collections.unmodifiableList(new ArrayList<>(Arrays.asList(steps)));
        }
    }

    private static Step cmd(String title, String command) { return new Step(title, command, true, false); }

    static final SetupList ACCESS = new SetupList("access", "USAGE ACCESS",
            "For the task manager and the system recents source.",
            cmd("grant usage access", "appops set " + PKG + " GET_USAGE_STATS allow"),
            cmd("check it", "appops get " + PKG + " GET_USAGE_STATS"));

    static final SetupList OVERLAY = new SetupList("overlay", "OVERLAY SERVICE",
            "The PS menu over other apps, remap and combos in other apps, volume gestures in other apps. Keeps your other accessibility services.",
            new Step("allow restricted settings (harmless where not needed)", "appops set " + PKG + " ACCESS_RESTRICTED_SETTINGS allow", false, false),
            new Step("add Visor to the accessibility service list", null, true, true));

    static final SetupList DISPLAY = new SetupList("display", "DISPLAY ACCESS",
            "Lets Visor change the display itself (experimental).",
            cmd("grant WRITE_SECURE_SETTINGS", "pm grant " + PKG + " android.permission.WRITE_SECURE_SETTINGS"));

    static final SetupList SAVER = new SetupList("saver", "SCREENSAVER",
            "Makes Visor the TV's screensaver. The idle time is left alone.",
            cmd("set the screensaver", "settings put secure screensaver_components " + DREAM),
            cmd("switch screensavers on", "settings put secure screensaver_enabled 1"),
            cmd("start it when idle", "settings put secure screensaver_activate_on_sleep 1"));

    static final SetupList HOME = new SetupList("home", "HOME ROLE",
            "Gives Visor the home role. Google TV's own launcher is NOT turned off here.",
            cmd("give Visor the home role", "cmd role add-role-holder --user 0 android.app.role.HOME " + PKG),
            cmd("set the home activity", "cmd package set-home-activity " + PKG + "/.HomeActivity"),
            cmd("show who holds home", "cmd role get-role-holders android.app.role.HOME"));

    static final SetupList NOTIFY = new SetupList("notify", "NOTIFICATIONS",
            "Lets Visor read notifications and wake the screen for one.",
            cmd("grant notification access", "cmd notification allow_listener " + LISTENER),
            cmd("allow turning the screen on", "appops set " + PKG + " TURN_SCREEN_ON allow"));

    static final SetupList CHECK = new SetupList("check", "CHECK STATUS",
            "Only reads. Changes nothing.",
            cmd("is Visor installed", "pm path " + PKG),
            cmd("usage access", "appops get " + PKG + " GET_USAGE_STATS"),
            cmd("accessibility services", "settings get secure " + OverlayMerge.KEY),
            cmd("accessibility on", "settings get secure accessibility_enabled"),
            cmd("notification listeners", "settings get secure enabled_notification_listeners"),
            cmd("screen on appop", "appops get " + PKG + " TURN_SCREEN_ON"),
            cmd("screensaver", "settings get secure screensaver_components"),
            cmd("home holder", "cmd role get-role-holders android.app.role.HOME"));

    /** The buttons, in the order setup-all.sh runs its groups. */
    static final List<SetupList> ALL = Collections.unmodifiableList(Arrays.asList(ACCESS, OVERLAY, DISPLAY, SAVER, HOME, NOTIFY));

    /** The shell line for an APK install is built by AdbSession (cmd package install -r -S size), not listed here. */
    static List<String> literalCommands() {
        List<String> out = new ArrayList<>();
        for (SetupList l : ALL) {
            for (Step s : l.steps) {
                if (s.command != null) out.add(s.command);
            }
        }
        return out;
    }
}
