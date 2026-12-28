package com.nokoding.visorlink;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Runs a SetupLists list through a shell, one step at a time, like setup-all.sh: every command is shown before it
 * runs, a step that fails is reported and the others still run. The shell is an interface, so the JVM tests run
 * this against a fake TV. Pure Java.
 */
final class SetupRunner {
    /** Runs one shell line on the TV and returns everything it printed. */
    interface Shell {
        String exec(String command) throws IOException;
    }

    /** Where the lines for the terminal go. */
    interface Log {
        void line(String text);
    }

    static final class Result {
        final List<String> failed = new ArrayList<>();
        boolean ok() { return failed.isEmpty(); }
    }

    private static final String SENTINEL = "__VLEXIT__";
    private static final Pattern EXIT = Pattern.compile(SENTINEL + "(\\d+)\\s*$");

    private SetupRunner() {}

    /** The line sent to the TV: the command, then its exit code printed on a marked line. */
    static String wrap(String command) {
        return command + "; echo " + SENTINEL + "$?";
    }

    /** Output of one command, without the marker line, and its exit code (-1 when the marker is missing). */
    static final class Out {
        final String text;
        final int code;
        Out(String text, int code) { this.text = text; this.code = code; }
    }

    static Out split(String raw) {
        String s = raw == null ? "" : raw.replace("\r", "");
        Matcher m = EXIT.matcher(s);
        if (!m.find()) return new Out(s.trim(), -1);
        int code;
        try { code = Integer.parseInt(m.group(1)); } catch (NumberFormatException e) { code = -1; }
        return new Out(s.substring(0, m.start()).trim(), code);
    }

    static Out exec(Shell sh, Log log, String command) throws IOException {
        log.line("+ " + command);
        Out o = split(sh.exec(wrap(command)));
        if (!o.text.isEmpty()) log.line(o.text);
        return o;
    }

    /** Runs the list. Throws IOException when the connection breaks (nothing after that can run). */
    static Result run(SetupLists.SetupList list, Shell sh, Log log) throws IOException {
        Result r = new Result();
        log.line("== " + list.title);
        for (SetupLists.Step step : list.steps) {
            if (step.overlay) {
                if (!overlay(sh, log)) r.failed.add(step.title);
                continue;
            }
            Out o = exec(sh, log, step.command);
            if (o.code != 0) {
                if (step.required) {
                    r.failed.add(step.title);
                    log.line("! " + step.title + " did not finish (exit " + (o.code < 0 ? "unknown" : String.valueOf(o.code)) + ")");
                } else {
                    log.line("  (ignored, this one is harmless to fail)");
                }
            }
        }
        return r;
    }

    /** Runs several lists. */
    static Result runAll(List<SetupLists.SetupList> lists, Shell sh, Log log) throws IOException {
        Result total = new Result();
        for (SetupLists.SetupList l : lists) total.failed.addAll(run(l, sh, log).failed);
        log.line(total.ok() ? "done." : "done, but these did not finish: " + total.failed);
        return total;
    }

    /** The overlay step: read the list, add only Deck's entry, write it back, switch accessibility on, read it again. */
    static boolean overlay(Shell sh, Log log) throws IOException {
        Out cur = exec(sh, log, "settings get secure " + OverlayMerge.KEY);
        if (cur.code != 0) return false;
        String current = OverlayMerge.clean(cur.text);
        String wanted;
        if (OverlayMerge.hasDeck(current)) {
            wanted = current;
            log.line("Visor is already listed, keeping the list as it is");
        } else {
            wanted = OverlayMerge.withDeck(current);
            if (!OverlayMerge.safe(wanted)) {
                log.line("! the current list has unexpected characters, not touching it: " + current);
                return false;
            }
            log.line("writing: " + wanted);
            if (exec(sh, log, OverlayMerge.putCommand(wanted)).code != 0) return false;
        }
        if (exec(sh, log, "settings put secure accessibility_enabled 1").code != 0) return false;
        Out check = exec(sh, log, "settings get secure " + OverlayMerge.KEY);
        String now = OverlayMerge.clean(check.text);
        if (!now.equals(wanted)) {
            log.line("! the TV did not keep the new list (it reads: " + (now.isEmpty() ? "empty" : now) + ")."
                    + " If the TV log says 'disallowed by device admin policy', see docs/adb-commands.md, PS overlay");
            return false;
        }
        log.line("done. Open Visor → Setup → PAD. PS OVERLAY should say ON.");
        return true;
    }
}
