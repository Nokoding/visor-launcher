package com.nokoding.deck;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * 2.35 CLOSE ALL BACKGROUND, the decisions. Pure Java, never throws on null input.
 *
 * With Deck's own adb client connected it reads the running processes, force stops the targets that are running, reads
 * again and counts only what is really gone. Without adb the caller can only ask Android to drop background processes
 * (killBackgroundProcesses), which cannot be checked, so no number is claimed.
 *
 * Force stop is strong (an app stays stopped, with no alarms or push messages, until it is opened again), so only running
 * apps are stopped, and never a system part, the keyboard, an accessibility service, the screensaver, Deck, the home app,
 * the app in front or a protected app.
 */
final class CloseAll {
    private CloseAll() {}

    /** One shell line on the TV. */
    interface Shell { AdbResult run(String cmd); }

    interface Pause { void sleep(long ms); }

    /** What Android says about an installed package. */
    static final class App {
        final boolean system, updatedSystem, launchable;
        App(boolean system, boolean updatedSystem, boolean launchable) {
            this.system = system; this.updatedSystem = updatedSystem; this.launchable = launchable;
        }
    }

    interface Apps { /** Null when the package is not installed or cannot be read. */ App of(String pkg); }

    static final String PS = "ps -A -o NAME";
    static final long SETTLE_MS = 800;
    /** What is on screen as the TV sees it, a second check on top of what Deck saw. */
    static final String FRONT = "dumpsys activity activities | grep ResumedActivity";
    private static final java.util.regex.Pattern RECORD = java.util.regex.Pattern.compile(" u\\d+ ([A-Za-z0-9_.]+)/");
    static final String LIGHT = "LIGHT CLOSE ONLY, CONNECT ADB FOR FULL";
    static final String LIGHT_NO_LIST = "LIGHT CLOSE ONLY, ADB DID NOT LIST APPS";
    static final String NOTHING = "NOTHING TO CLOSE";

    /** Packages that are part of the box itself. Some are updated system apps, so the flags alone do not catch them. */
    private static final String[] CRITICAL_PREFIX = {"com.android.", "com.google.android.tv", "com.google.android.apps.tv.",
            "com.google.android.inputmethod", "com.google.android.ext.", "com.amlogic.", "com.droidlogic."};
    private static final String[] CRITICAL = {"android", "com.google.android.gms", "com.google.android.gsf", "com.google.android.katniss",
            "com.google.android.backdrop", "com.google.android.apps.mediashell", "com.google.android.packageinstaller",
            "com.google.android.permissioncontroller", "com.google.android.webview", "com.google.android.tts", "com.google.android.marvin.talkback"};

    static boolean critical(String pkg) {
        if (pkg == null) return true;
        for (String s : CRITICAL) if (s.equals(pkg)) return true;
        for (String s : CRITICAL_PREFIX) if (pkg.startsWith(s)) return true;
        return false;
    }

    /** A user's own app, or a preinstalled app that was updated and has an icon (YouTube, Netflix). */
    static boolean closable(String pkg, App a) {
        if (a == null || !KillCmd.validPackage(pkg) || critical(pkg)) return false;
        return !a.system || (a.updatedSystem && a.launchable);
    }

    /**
     * The apps to close: PerfMode.targets (never Deck, never the app in front, never the protect list) over the closable
     * candidates. running null means unknown (the light close), otherwise only running apps are kept.
     */
    static List<String> targets(List<String> candidates, Set<String> running, String foreground, String self, Set<String> protect, Apps apps) {
        ArrayList<String> ok = new ArrayList<>();
        if (candidates == null || apps == null) return ok;
        for (String p : candidates) {
            if (p == null || (running != null && !running.contains(p))) continue;
            if (closable(p, apps.of(p))) ok.add(p);
        }
        return PerfMode.targets(ok, foreground, self, protect);
    }

    /** The packages with a process, from the output of PS. Null when the output is not a process list. */
    static Set<String> running(AdbResult r) {
        if (r == null || !r.isOk() || r.text.endsWith("[CUT]")) return null;
        String[] lines = r.text.split("\n");
        if (lines.length < 2 || !lines[0].trim().equals("NAME")) return null;
        LinkedHashSet<String> out = new LinkedHashSet<>();
        for (int i = 1; i < lines.length; i++) {
            String n = lines[i].trim();
            int colon = n.indexOf(':');
            if (colon >= 0) n = n.substring(0, colon);
            if (KillCmd.validPackage(n)) out.add(n);
        }
        return out;
    }

    /** The packages of the resumed activities in the output of FRONT. Empty when there are none or it cannot be read. */
    static Set<String> front(AdbResult r) {
        LinkedHashSet<String> out = new LinkedHashSet<>();
        if (r == null || !r.isOk()) return out;
        java.util.regex.Matcher m = RECORD.matcher(r.text);
        while (m.find()) if (KillCmd.validPackage(m.group(1))) out.add(m.group(1));
        return out;
    }

    /** The result of a full close. closed and still are -1 when they could not be checked. */
    static final class Result {
        final int tried, closed, still;
        Result(int tried, int closed, int still) { this.tried = tried; this.closed = closed; this.still = still; }

        String line() {
            if (tried == 0) return NOTHING;
            if (closed < 0) return "SENT STOP TO " + apps(tried) + ", NOT CHECKED";
            if (still > 0) return "CLOSED " + apps(closed) + ", " + still + " STILL RUNNING";
            return "CLOSED " + apps(closed);
        }
    }

    static String apps(int n) { return n + (n == 1 ? " APP" : " APPS"); }

    /** Force stops the targets (all of them running now) and reads the process list again. */
    static Result stop(List<String> targets, Shell shell, Pause pause) {
        ArrayList<String> sent = new ArrayList<>();
        if (targets != null) for (String p : targets) {
            String cmd = KillCmd.forceStopShell(p);
            if (cmd == null) continue;
            shell.run(cmd);   // the second process list is the proof, not the answer to this line
            sent.add(p);
        }
        int n = sent.size();
        if (n == 0) return new Result(0, 0, 0);
        pause.sleep(SETTLE_MS);
        Set<String> after = running(shell.run(PS));
        if (after == null) return new Result(n, -1, -1);
        int still = 0;
        for (String p : sent) if (after.contains(p)) still++;
        return new Result(n, n - still, still);
    }
}
