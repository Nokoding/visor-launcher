package com.nokoding.deck;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * 2.30: what the ADB LAB shell box refuses to run on the TV, as pure checks. check() returns null when a command may
 * run and a plain sentence when it may not. The rules:
 * - rm, and rmdir, unlink: never.
 * - reboot, and the other ways to power the box off or restart it: never.
 * - su: never. Nested shells and wrappers (sh, bash, eval, exec, xargs, busybox and the like) are refused too,
 *   because they could hide a command from these checks.
 * - pm uninstall of any package but Deck: never. pm clear of any package but Deck: never. The same for cmd package. Every
 *   package name on the line must be Deck's, so a second name cannot hide behind the first.
 * - settings put or delete in the global table: only the keys in GLOBAL_ALLOWED.
 * A command line is split at ; && || | & and new lines, and every part is checked. Command substitution ($( and a
 * back tick) is refused, because it hides a command inside another. This is a guard against slips and against the
 * buttons being misused, not a sandbox: the shell is the TV's adb shell and its user already owns nothing else.
 */
final class AdbShellGuard {
    private AdbShellGuard() {}

    static final String PKG = "com.nokoding.deck";

    /** The global settings the box may write: the three animation speeds, the usual TV speed up. */
    static final String[] GLOBAL_ALLOWED = {"window_animation_scale", "transition_animation_scale", "animator_duration_scale"};

    private static final Set<String> WRAPPERS = new HashSet<>(Arrays.asList("sh", "bash", "ash", "dash", "zsh", "eval", "exec", "xargs", "busybox", "toybox", "nohup", "time", "timeout", "env", "command", "sudo", "doas", "script", "setsid", "nsenter", "chroot"));

    private static final Set<String> NEVER = new HashSet<>(Arrays.asList("rm", "rmdir", "unlink", "reboot", "su", "shutdown"));

    /** Null when the command may run, else a plain sentence for the screen. */
    static String check(String cmd) {
        if (cmd == null || cmd.trim().isEmpty()) return null;
        if (cmd.indexOf('`') >= 0 || cmd.contains("$(")) return "REFUSED. THE SHELL BOX DOES NOT RUN A COMMAND INSIDE ANOTHER ($( OR A BACK TICK).";
        for (String part : split(cmd)) {
            List<String> t = tokens(part);
            if (t.isEmpty()) continue;
            String why = checkPart(t);
            if (why != null) return why;
        }
        return null;
    }

    /** Splits at ; && || | & and new lines. A quote is not understood on purpose: a separator inside a quote is split too, which is only stricter. */
    static List<String> split(String cmd) {
        ArrayList<String> out = new ArrayList<>();
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < cmd.length(); i++) {
            char c = cmd.charAt(i);
            if (c == ';' || c == '|' || c == '&' || c == '\n' || c == '\r' || c == '(' || c == ')' || c == '{' || c == '}') {
                out.add(b.toString());
                b.setLength(0);
            } else {
                b.append(c);
            }
        }
        out.add(b.toString());
        return out;
    }

    static List<String> tokens(String part) {
        ArrayList<String> out = new ArrayList<>();
        for (String s : part.trim().split("\\s+")) {
            String x = unquote(s);
            if (!x.isEmpty()) out.add(x);
        }
        return out;
    }

    private static String unquote(String s) {
        return s.replace("\"", "").replace("'", "").replace("\\", "");
    }

    /** The command word without a path: /system/bin/rm is rm. */
    static String word(String t) {
        int slash = t.lastIndexOf('/');
        String w = slash >= 0 ? t.substring(slash + 1) : t;
        return w.toLowerCase(Locale.ROOT);
    }

    private static String checkPart(List<String> t) {
        int i = 0;
        // leading NAME=value assignments are not the command
        while (i < t.size() && t.get(i).matches("[A-Za-z_][A-Za-z0-9_]*=.*")) i++;
        if (i >= t.size()) return null;
        String w = word(t.get(i));
        List<String> rest = t.subList(i + 1, t.size());
        if (NEVER.contains(w)) return refuse(w);
        if (WRAPPERS.contains(w)) return "REFUSED. THE SHELL BOX DOES NOT RUN " + w + ", BECAUSE IT CAN HIDE ANOTHER COMMAND.";
        if (w.equals("svc") && rest.size() >= 2 && word(rest.get(0)).equals("power")) {
            String a = word(rest.get(1));
            if (a.equals("reboot") || a.equals("shutdown")) return refuse("svc power " + a);
        }
        if (w.equals("setprop") && !rest.isEmpty() && rest.get(0).equals("sys.powerctl")) return refuse("setprop sys.powerctl");
        if (w.equals("pm") || w.equals("cmd")) return packageCommand(w, rest);
        if (w.equals("settings")) return settingsCommand(rest);
        return null;
    }

    private static String refuse(String what) {
        return "REFUSED. THE SHELL BOX DOES NOT RUN " + what + ".";
    }

    /** pm uninstall PKG and pm clear PKG, also as cmd package. Only Deck's own package passes. */
    private static String packageCommand(String w, List<String> rest) {
        List<String> a = rest;
        if (w.equals("cmd")) {
            if (a.isEmpty() || !word(a.get(0)).equals("package")) return null;
            a = a.subList(1, a.size());
        }
        // the verb is the first word that is not an option
        int i = 0;
        while (i < a.size() && a.get(i).startsWith("-")) i++;
        if (i >= a.size()) return null;
        String verb = word(a.get(i));
        if (!verb.equals("uninstall") && !verb.equals("clear")) return null;
        List<String> pkgs = packages(a.subList(i + 1, a.size()));
        String other = pkgs.isEmpty() ? "" : null;
        for (String p : pkgs) if (!p.equals(PKG)) { other = p; break; }
        if (other == null) return null;
        return "REFUSED. THE SHELL BOX DOES NOT RUN " + (w.equals("cmd") ? "cmd package " : "pm ") + verb + " FOR ANOTHER APP" + (other.isEmpty() ? " (NO PACKAGE NAME GIVEN)" : " (" + clip(other) + ")") + ".";
    }

    /** Every word that is not an option and not a number. All of them must be Deck's package, so a second name cannot hide behind the first. */
    private static List<String> packages(List<String> a) {
        ArrayList<String> out = new ArrayList<>();
        for (String s : a) {
            if (s.startsWith("-")) continue;
            if (s.matches("\\d+")) continue;
            out.add(s);
        }
        return out;
    }

    /** settings put or delete in the global table: only the allowed keys. */
    private static String settingsCommand(List<String> rest) {
        int i = 0;
        while (i < rest.size() && rest.get(i).startsWith("-")) {
            // --user N takes a value
            if (rest.get(i).equals("--user") && i + 1 < rest.size()) i++;
            i++;
        }
        if (i + 1 >= rest.size()) return null;
        String verb = rest.get(i).toLowerCase(Locale.ROOT);
        String table = rest.get(i + 1).toLowerCase(Locale.ROOT);
        if (!table.equals("global")) return null;
        if (!verb.equals("put") && !verb.equals("delete")) return null;
        String key = i + 2 < rest.size() ? rest.get(i + 2) : "";
        for (String k : GLOBAL_ALLOWED) if (k.equals(key)) return null;
        return "REFUSED. THE SHELL BOX WRITES ONLY THESE GLOBAL SETTINGS: " + String.join(", ", GLOBAL_ALLOWED) + ".";
    }

    private static String clip(String s) { return s.length() > 40 ? s.substring(0, 40) : s; }
}
