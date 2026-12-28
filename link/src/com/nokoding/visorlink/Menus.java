package com.nokoding.visorlink;

import java.util.List;

/**
 * 1.15: the words under the menu rows and on the check pages (docs/specs/menus.md). A row says how its page stands now.
 * No Android classes, so the JVM tests run it.
 */
final class Menus {
    private Menus() {}

    static final String[] CHECKS = {"test.mouse", "test.play", "test.iphone"};

    /** The state of one Deck step: what it last said, else what the TV kept, else that it never ran. */
    static String step(boolean running, boolean ran, boolean ok, String text, String tvKept) {
        if (running) return "RUNNING ON THE TV";
        if (ran) return (ok ? "" : "FAILED. ") + text;
        return tvKept == null || tvKept.isEmpty() || "NOT RUN YET".equals(tvKept) ? "NEVER RUN" : tvKept;
    }

    /** SETTINGS, DIAGNOSTICS: the newest check. at[i] is 0 when check i never ran from this phone. */
    static String diagnostics(String[] names, long[] at, boolean[] ok) {
        int newest = -1;
        for (int i = 0; i < names.length; i++) if (at[i] > 0 && (newest < 0 || at[i] > at[newest])) newest = i;
        return newest < 0 ? "NEVER RUN" : names[newest] + (ok[newest] ? ": PASSED" : ": FAILED");
    }

    /** DECK SETUP, from the lines this phone saw run. ran counts lines with any result, done the ones that passed. */
    static String setup(int lines, int ran, int done) {
        if (ran == 0 || lines == 0) return "NOT RUN FROM THIS PHONE YET";
        return done >= lines ? "DONE" : (lines - done) + (lines - done == 1 ? " LINE LEFT" : " LINES LEFT");
    }

    /** True when a line of a SET UP EVERYTHING result says this setup line is in place. */
    static boolean lineDone(List<String> lines, String title) {
        for (String l : lines) {
            if (!l.startsWith(title + ": ")) continue;
            String s = l.substring(title.length() + 2);
            return s.startsWith("ALREADY SET") || s.startsWith("SET AND CHECKED") || s.startsWith("RAN, NO CHECK");
        }
        return false;
    }

    /** NOTIFICATIONS on the home screen. */
    static String notifications(boolean access, boolean forward, boolean dnd, int apps) {
        if (!access) return "NOTIFICATION ACCESS IS OFF";
        if (!forward) return "OFF";
        if (dnd) return "DO NOT DISTURB IS ON";
        return apps == 0 ? "ON, NO APPS CHOSEN" : "ON, " + apps + (apps == 1 ? " APP" : " APPS");
    }

    /** What to do when a step failed. code is Deck's run or refusal code. */
    static String fix(String id, String code) {
        if ("notallowed".equals(code)) return "PRESS RUN AGAIN AND ALLOW THIS PHONE ON THE TV.";
        if ("adbunpaired".equals(code) || "noadb".equals(code)) return "VISOR HAS NO ADB YET. GO TO SETTINGS → DEVELOPER TOOLS → VISOR'S ADB → PAIR.";
        if ("wifioff".equals(code)) return "TURN WIRELESS DEBUGGING ON IN THE TV'S DEVELOPER OPTIONS, THEN RUN AGAIN.";
        if ("android".equals(code)) return "THIS TV'S ANDROID IS TOO OLD FOR IT. THERE IS NOTHING TO FIX.";
        if ("busy".equals(code)) return "ANOTHER STEP IS RUNNING. WAIT FOR IT, THEN RUN AGAIN.";
        if ("timeout".equals(code)) return "LOOK AT THE TV. IT MAY BE WAITING FOR YOU. THEN RUN AGAIN.";
        if ("test.mouse".equals(id)) return "RUN SET UP EVERYTHING IN VISOR SETUP, THEN RUN THIS AGAIN.";
        if ("test.play".equals(id)) return "PICK ANOTHER PLAYER ON THE TV AND RUN IT AGAIN.";
        if (id.startsWith("test.iphone")) return "ON THE IPHONE OR IPAD OPEN SETTINGS → BLUETOOTH AND CHECK IT IS CONNECTED TO THE TV.";
        return "CHECK THE TV IS ON AND ON THE SAME WI-FI, THEN RUN AGAIN.";
    }

    /** One sentence on what a page checks or what its file holds. "" when Deck's own sentence is used. */
    static String about(String id) {
        if ("test.mouse".equals(id)) return "CHECKS THAT THE TV ACCEPTS THE PHONE AS A MOUSE AND A KEYBOARD.";
        if ("test.play".equals(id)) return "PLAYS A SHORT CLIP ON THE TV TO SHOW THAT VIDEO PLAYS THERE.";
        if ("test.iphone".equals(id)) return "CHECKS THAT THE TV CAN READ ALERTS FROM AN IPHONE OR IPAD OVER BLUETOOTH.";
        if ("tv.picture".equals(id)) return "HOLDS ONE PICTURE OF WHAT THE TV SHOWS NOW, WHATEVER IS ON IT.";
        if ("tv.report".equals(id)) return "HOLDS VERSIONS, TEST RESULTS, LOGS AND A PICTURE OF THE SCREEN. NAMES, ADDRESSES AND CODES ARE TAKEN OUT OF THE TEXT.";
        return "";
    }
}
