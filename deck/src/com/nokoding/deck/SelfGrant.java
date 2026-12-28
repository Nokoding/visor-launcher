package com.nokoding.deck;

import java.util.ArrayList;
import java.util.List;

/**
 * 2.27 GRANT MYSELF: Deck switches on its own notification listener and its own accessibility service by writing
 * the two secure settings itself. It needs android.permission.WRITE_SECURE_SETTINGS, which Deck already has when the
 * owner ran `pm grant` once (the DECK DISPLAY step). No adb is needed after that for these two.
 *
 * Pure Java, no Android types. The Android side (SelfGrantRunner) hands in a Store that reads and writes
 * Settings.Secure. Everything that decides what to write lives here, so it can be tested on a JVM.
 *
 * The rules:
 * - Both settings are one colon separated list for the whole TV. Other apps' entries are never dropped, reordered
 *   or rewritten. Deck's entry is added once, at the end.
 * - Idempotent: when Deck is already listed (in the long or the short form) nothing is written at all.
 * - After a write the value is read back. The report says "written and read back" only when it really is.
 * - A written setting is not a running service. The report says so, and the Setup screen checks the live state.
 *
 * Not verified on a real box: whether Android 14 on the onn box starts a service from a written setting when the app
 * was sideloaded (restricted settings). The report points at the one adb line that is known to fix it.
 */
final class SelfGrant {
    private SelfGrant() {}

    static final String PKG = "com.nokoding.deck";
    static final String LISTENER = PKG + "/" + PKG + ".DeckNoteService";
    static final String SERVICE = PKG + "/" + PKG + ".PsService";
    static final String LISTENER_SETTING = "enabled_notification_listeners";
    static final String A11Y_SETTING = "enabled_accessibility_services";
    static final String A11Y_FLAG = "accessibility_enabled";
    static final String PERMISSION = "android.permission.WRITE_SECURE_SETTINGS";
    static final String GRANT_LINE = "adb shell pm grant " + PKG + " " + PERMISSION;
    static final String RESTRICTED_LINE = "adb shell appops set " + PKG + " ACCESS_RESTRICTED_SETTINGS allow";

    /** Secure settings as the runner provides them. */
    interface Store {
        /** The current value, or null when the setting is not set. */
        String get(String key);

        /** Writes the value. Returns null when Android accepted it, otherwise a short reason. */
        String put(String key, String value);
    }

    // ------------------------------------------------------------------ list handling

    /** "pkg/.Cls" and "pkg/pkg.Cls" name the same component. Anything without a slash is returned as it is. */
    static String expand(String entry) {
        if (entry == null) return "";
        String e = entry.trim();
        int s = e.indexOf('/');
        if (s <= 0 || s == e.length() - 1) return e;
        String pkg = e.substring(0, s), cls = e.substring(s + 1);
        if (cls.charAt(0) == '.') cls = pkg + cls;
        return pkg + "/" + cls;
    }

    static boolean same(String a, String b) {
        String x = expand(a), y = expand(b);
        return !x.isEmpty() && x.equals(y);
    }

    /** The entries as they are, in order, without blanks and without the literal "null" adb prints for an unset value. */
    static List<String> entries(String value) {
        ArrayList<String> out = new ArrayList<>();
        if (value == null) return out;
        String v = value.trim();
        if (v.isEmpty() || v.equals("null")) return out;
        for (String part : v.split(":")) {
            String p = part.trim();
            if (p.isEmpty() || p.equals("null")) continue;
            out.add(p);
        }
        return out;
    }

    static boolean listed(String value, String component) {
        for (String s : entries(value)) if (same(s, component)) return true;
        return false;
    }

    /** What to write for one setting. */
    static final class Plan {
        /** The whole value to write. Equals the current entries when nothing changes. */
        final String value;
        /** False when the component is already listed: write nothing. */
        final boolean change;
        /** How many other entries the list has, which are all kept. */
        final int others;

        Plan(String value, boolean change, int others) {
            this.value = value;
            this.change = change;
            this.others = others;
        }
    }

    /** The current list plus the component, once, at the end. Every other entry stays exactly as it was. */
    static Plan plan(String current, String component) {
        List<String> e = entries(current);
        int others = 0;
        boolean have = false;
        for (String s : e) { if (same(s, component)) have = true; else others++; }
        if (have) return new Plan(String.join(":", e), false, others);
        ArrayList<String> out = new ArrayList<>(e);
        out.add(component);
        return new Plan(String.join(":", out), true, others);
    }

    /** The current list without the component (every other entry stays). Empty when it was the only one. */
    static String without(String current, String component) {
        ArrayList<String> out = new ArrayList<>();
        for (String s : entries(current)) if (!same(s, component)) out.add(s);
        return String.join(":", out);
    }

    /** True when the value is safe to put into a secure setting list: component name characters and colons only. */
    static boolean safeComponent(String c) {
        if (c == null || c.indexOf('/') <= 0) return false;
        return PsSetup.safeValue(c) && c.indexOf(':') < 0;
    }

    // ------------------------------------------------------------------ the report

    /** What happened, in lines the Setup screen shows one by one, and a short summary for the row. */
    static final class Report {
        final ArrayList<String> lines = new ArrayList<>();
        boolean wrote;
        boolean refused;
        boolean listenerListed, serviceListed;
        boolean needsPermission;
        String summary = "";

        void add(String s) { lines.add(s); }
    }

    /**
     * Grants what Deck can grant itself.
     *
     * @param holds           Deck holds WRITE_SECURE_SETTINGS right now
     * @param listenerInBuild the notification listener exists in this build (the public build has none)
     * @param doListener      grant the notification listener
     * @param doService       grant the accessibility service
     */
    static Report grant(Store s, boolean holds, boolean listenerInBuild, boolean doListener, boolean doService) {
        Report r = new Report();
        if (!holds) {
            r.needsPermission = true;
            r.add("VISOR DOES NOT HOLD WRITE_SECURE_SETTINGS YET, SO NOTHING WAS WRITTEN.");
            r.add("RUN THIS ONCE FROM A PHONE OR COMPUTER: " + GRANT_LINE);
            r.add("AFTER THAT THIS BUTTON WORKS WITH NO ADB.");
            r.summary = "NEEDS THE ONE ADB GRANT FIRST";
            return r;
        }
        if (doListener) {
            if (!listenerInBuild) {
                r.add("NOTIFICATION ACCESS: NOT IN THIS BUILD. THE PUBLIC BUILD HAS NO LISTENER.");
            } else {
                r.listenerListed = addOne(s, r, LISTENER_SETTING, LISTENER, "NOTIFICATION ACCESS");
            }
        }
        if (doService) {
            r.serviceListed = addOne(s, r, A11Y_SETTING, SERVICE, "OVERLAY SERVICE");
            if (r.serviceListed) flag(s, r);
        }
        r.summary = summary(r, doListener && listenerInBuild, doService);
        return r;
    }

    /** Takes Deck's two entries out again. Other apps' entries stay. */
    static Report revoke(Store s, boolean holds, boolean listenerInBuild) {
        Report r = new Report();
        if (!holds) {
            r.needsPermission = true;
            r.add("VISOR DOES NOT HOLD WRITE_SECURE_SETTINGS, SO IT CANNOT TAKE THE ENTRIES BACK.");
            r.add("FROM A PHONE: adb shell cmd notification disallow_listener " + LISTENER);
            r.summary = "NEEDS THE ONE ADB GRANT FIRST";
            return r;
        }
        if (listenerInBuild) takeOne(s, r, LISTENER_SETTING, LISTENER, "NOTIFICATION ACCESS");
        takeOne(s, r, A11Y_SETTING, SERVICE, "OVERLAY SERVICE");
        r.summary = r.refused ? "ANDROID REFUSED A WRITE" : (r.wrote ? "TAKEN BACK" : "NOTHING TO TAKE BACK");
        return r;
    }

    private static boolean addOne(Store s, Report r, String key, String component, String name) {
        String before = s.get(key);
        Plan p = plan(before, component);
        if (!p.change) {
            r.add(name + ": ALREADY LISTED, NOTHING WRITTEN. " + p.others + " OTHER ENTRIES UNTOUCHED.");
            return true;
        }
        if (!safeComponent(component) || !PsSetup.safeValue(p.value)) {
            r.refused = true;
            r.add(name + ": THE EXISTING LIST HAS ODD CHARACTERS, SO VISOR DID NOT TOUCH IT.");
            return false;
        }
        String err = s.put(key, p.value);
        if (err != null) {
            r.refused = true;
            r.add(name + ": ANDROID REFUSED THE WRITE (" + err + ").");
            return false;
        }
        r.wrote = true;
        boolean back = listed(s.get(key), component);
        if (!back) {
            r.refused = true;
            r.add(name + ": WRITTEN, BUT THE READ BACK DOES NOT HAVE IT. ANDROID CHANGED IT.");
            return false;
        }
        r.add(name + ": WRITTEN AND READ BACK. " + p.others + " OTHER ENTRIES KEPT.");
        return true;
    }

    private static void flag(Store s, Report r) {
        String f = s.get(A11Y_FLAG);
        if (f != null && f.trim().equals("1")) return;
        String err = s.put(A11Y_FLAG, "1");
        if (err != null) {
            r.refused = true;
            r.add("ACCESSIBILITY SWITCH: ANDROID REFUSED THE WRITE (" + err + ").");
            return;
        }
        r.wrote = true;
        String back = s.get(A11Y_FLAG);
        r.add(back != null && back.trim().equals("1") ? "ACCESSIBILITY SWITCH: TURNED ON." : "ACCESSIBILITY SWITCH: WRITTEN, BUT IT READS BACK AS OFF.");
    }

    private static void takeOne(Store s, Report r, String key, String component, String name) {
        String before = s.get(key);
        if (!listed(before, component)) {
            r.add(name + ": WAS NOT LISTED.");
            return;
        }
        String v = without(before, component);
        String err = s.put(key, v);
        if (err != null) {
            r.refused = true;
            r.add(name + ": ANDROID REFUSED THE WRITE (" + err + ").");
            return;
        }
        r.wrote = true;
        r.add(listed(s.get(key), component) ? name + ": STILL LISTED AFTER THE WRITE." : name + ": TAKEN OUT. OTHER ENTRIES KEPT.");
    }

    private static String summary(Report r, boolean listenerAsked, boolean serviceAsked) {
        if (r.refused) return "ANDROID REFUSED OR CHANGED A WRITE. SEE THE LINES BELOW";
        boolean ok = (!listenerAsked || r.listenerListed) && (!serviceAsked || r.serviceListed);
        if (!ok) return "NOT DONE";
        return r.wrote ? "WRITTEN. NOW CHECKING IF THE SERVICES START" : "ALREADY LISTED";
    }

    // ------------------------------------------------------------------ the live check, a moment after the write

    /**
     * One line about a service that is listed: running or not. A listed service that does not run is the known
     * Android 13 and newer block for sideloaded apps, with one adb line that fixes it.
     */
    static String live(String name, boolean listed, boolean running) {
        if (running) return name + ": RUNNING.";
        if (!listed) return name + ": NOT LISTED.";
        return name + ": LISTED BUT NOT RUNNING. ANDROID MAY BLOCK SIDELOADED APPS (RESTRICTED SETTINGS). FROM A PHONE: " + RESTRICTED_LINE;
    }

    /** The Setup row's short status. */
    static String status(boolean holds, boolean listenerListed, boolean listenerRunning, boolean serviceListed, boolean serviceRunning) {
        if (listenerRunning && serviceRunning) return "BOTH RUNNING";
        if (!holds && !(listenerListed && serviceListed)) return "NEEDS ADB GRANT FIRST";
        if (listenerListed && serviceListed) return "LISTED, NOT ALL RUNNING";
        return holds ? "READY TO GRANT" : "NEEDS ADB GRANT FIRST";
    }

    /** What Deck still cannot do for itself, because it needs the adb shell. */
    static String[] stillNeedsAdb() {
        return new String[]{
                "THE ONE GRANT OF WRITE_SECURE_SETTINGS ITSELF",
                "USAGE ACCESS (APPOPS GET_USAGE_STATS)",
                "THE WAKE APPOP (APPOPS TURN_SCREEN_ON)",
                "THE RESTRICTED SETTINGS APPOP, IF ANDROID BLOCKS THE SERVICE",
                "THE HOME ROLE AND TURNING GOOGLE TV'S LAUNCHER OFF",
                "INSTALLING AN APK"};
    }
}
