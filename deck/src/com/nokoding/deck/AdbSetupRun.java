package com.nokoding.deck;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 * 2.30 SETUP MYSELF: the run of a setup list as a pure state machine. For every item it first reads the setting with
 * the item's check command. If it is already set, the item says ALREADY SET and the setter is not sent (so a second
 * run changes nothing). Otherwise it sends the setter, then reads again and says whether the reading matches. A setter
 * that exits with an error says FAILED and the run goes on with the next item. A broken connection ends the run and the
 * rest says NOT RUN. An item marked dangerous is skipped unless the run was confirmed (nothing in the list is).
 *
 * Two ways to drive it, both used: next() and result() one line at a time, or run(shell), which loops them. The
 * machine never sends a line that is not in its items. The tests run it against a fake shell. Pure Java.
 */
final class AdbSetupRun {
    /** One answer from the TV: the text a command printed and its exit code (-1 when unknown). */
    static final class Out {
        final String text;
        final int code;

        Out(String text, int code) {
            this.text = text == null ? "" : text;
            this.code = code;
        }
    }

    interface Shell {
        Out exec(String command) throws IOException;
    }

    interface Log {
        void line(String text);
    }

    /** An item's state. */
    static final int WAITING = 0, CHECKING = 1, RUNNING = 2, ALREADY = 3, DONE = 4, UNCHECKED = 5, MISMATCH = 6, FAILED = 7, SKIPPED = 8;
    static final String[] STATE_NAMES = {"WAITING", "READING IT", "RUNNING", "ALREADY SET", "SET AND CHECKED", "RAN, NO CHECK", "RAN, CHECK DID NOT MATCH", "FAILED", "NOT RUN"};

    /** The whole run. */
    static final int IDLE = 0, RUN = 1, FINISHED = 2, ABORTED = 3;
    static final String[] PHASE_NAMES = {"NOT RUN YET", "RUNNING", "FINISHED", "STOPPED, THE CONNECTION BROKE"};

    private static final int PRE = 0, SET = 1, POST = 2;

    private final AdbSetupList.Item[] items;
    private final int[] state;
    private final String[] note;
    private int phase = IDLE, cur, sub;
    private boolean confirmed;
    private String sent;

    AdbSetupRun(AdbSetupList.Item[] items) {
        this.items = items;
        state = new int[items.length];
        note = new String[items.length];
        reset();
    }

    private void reset() {
        for (int i = 0; i < items.length; i++) { state[i] = WAITING; note[i] = ""; }
        cur = 0;
        sub = PRE;
        sent = null;
    }

    // ------------------------------------------------------------------ reading it

    synchronized int phase() { return phase; }

    synchronized int size() { return items.length; }

    synchronized int state(int i) { return state[i]; }

    synchronized String note(int i) { return note[i]; }

    synchronized String title(int i) { return items[i].title; }

    synchronized boolean running() { return phase == RUN; }

    /** Items that are in place now: already set, set and checked, or ran with no check. */
    synchronized int okCount() {
        int n = 0;
        for (int s : state) if (s == ALREADY || s == DONE || s == UNCHECKED) n++;
        return n;
    }

    private int count(int st) {
        int n = 0;
        for (int s : state) if (s == st) n++;
        return n;
    }

    /** One line per item for the screen: "1 SECURE SETTINGS PERMISSION: ALREADY SET". */
    synchronized List<String> lines() {
        ArrayList<String> out = new ArrayList<>();
        for (int i = 0; i < items.length; i++) {
            String t = (i + 1) + " " + items[i].title + ": " + STATE_NAMES[state[i]];
            if (!note[i].isEmpty()) t += ". " + note[i];
            out.add(t);
        }
        return out;
    }

    /** The short line for the row. */
    synchronized String summary() {
        if (phase == IDLE) return "NOT RUN YET";
        if (phase == RUN) return "RUNNING, " + okCount() + " OF " + items.length + " IN PLACE SO FAR";
        StringBuilder b = new StringBuilder();
        int bad = count(FAILED), mis = count(MISMATCH), skipped = count(SKIPPED);
        if (bad == 0 && mis == 0 && skipped == 0) {
            b.append("ALL ").append(items.length).append(" IN PLACE");
            int al = count(ALREADY);
            if (al > 0) b.append(" (").append(al).append(" WERE ALREADY SET)");
            return b.toString();
        }
        b.append(okCount()).append(" OF ").append(items.length).append(" IN PLACE");
        if (mis > 0) b.append(", ").append(mis).append(" CHECK DID NOT MATCH");
        if (bad > 0) b.append(", ").append(bad).append(" FAILED");
        if (skipped > 0) b.append(", ").append(skipped).append(" NOT RUN");
        return b.toString();
    }

    // ------------------------------------------------------------------ driving it one line at a time

    /** Starts a run from the top. confirmDanger lets items marked dangerous run. */
    synchronized void start(boolean confirmDanger) {
        reset();
        confirmed = confirmDanger;
        phase = RUN;
        skipUnconfirmed();
        if (cur >= items.length) phase = FINISHED;
    }

    private void skipUnconfirmed() {
        while (cur < items.length && items[cur].danger && !confirmed) {
            state[cur] = SKIPPED;
            note[cur] = "DANGEROUS, NEEDS A CONFIRM";
            cur++;
            sub = PRE;
        }
    }

    /** The next line to send to the TV, or null when the run is over (or was not started). Send it, then call result(). */
    synchronized String next() {
        if (phase != RUN) return null;
        if (sent != null) return sent;
        AdbSetupList.Item it = items[cur];
        if (sub == PRE && it.check == null) sub = SET;
        if (sub == PRE) { state[cur] = CHECKING; sent = it.check; }
        else if (sub == SET) { state[cur] = RUNNING; sent = it.command; }
        else { state[cur] = CHECKING; sent = it.check; }
        return sent;
    }

    /** The TV's answer to the line next() returned. */
    synchronized void result(Out o) {
        if (phase != RUN || sent == null) return;
        sent = null;
        AdbSetupList.Item it = items[cur];
        if (sub == PRE) {
            if (it.match.ok(o.text)) { done(ALREADY, "NOTHING SENT"); return; }
            sub = SET;
            state[cur] = WAITING;
            return;
        }
        if (sub == SET) {
            if (o.code > 0) { done(FAILED, "EXIT " + o.code + firstLine(o.text)); return; }
            if (it.check == null) { done(UNCHECKED, "NO READ COMMAND TO CHECK IT"); return; }
            sub = POST;
            state[cur] = WAITING;
            return;
        }
        if (it.match.ok(o.text)) done(DONE, "READ BACK: " + reading(o.text));
        else done(MISMATCH, "IT READS: " + reading(o.text));
    }

    /** The connection broke while a line was out. The current item fails and the rest is not run. */
    synchronized void broke(String why) {
        if (phase != RUN) return;
        sent = null;
        if (cur < items.length) { state[cur] = FAILED; note[cur] = "NO ANSWER: " + clip(why, 60); }
        for (int i = cur + 1; i < items.length; i++) { state[i] = SKIPPED; note[i] = "NOT RUN"; }
        phase = ABORTED;
    }

    private void done(int st, String n) {
        state[cur] = st;
        note[cur] = n;
        cur++;
        sub = PRE;
        skipUnconfirmed();
        if (cur >= items.length) phase = FINISHED;
    }

    private static String firstLine(String t) {
        String s = t == null ? "" : t.trim();
        int nl = s.indexOf('\n');
        if (nl >= 0) s = s.substring(0, nl);
        return s.isEmpty() ? "" : ": " + clip(s, 70);
    }

    private static String reading(String t) {
        String s = t == null ? "" : t.trim();
        if (s.isEmpty()) return "(NOTHING)";
        int nl = s.indexOf('\n');
        if (nl >= 0) s = s.substring(0, nl);
        return clip(s, 60);
    }

    private static String clip(String s, int n) { return s.length() > n ? s.substring(0, n) + "..." : s; }

    // ------------------------------------------------------------------ driving it with a shell

    /** Runs the whole list through a shell, one line at a time. Blocking: call it from a worker thread. */
    void run(Shell sh, boolean confirmDanger, Log log) {
        start(confirmDanger);
        String cmd;
        while ((cmd = next()) != null) {
            if (!AdbSetupList.allows(cmd)) { broke("A LINE OUTSIDE THE LIST WAS REFUSED"); return; }
            if (log != null) log.line("+ " + cmd);
            Out o;
            try {
                o = sh.exec(cmd);
            } catch (IOException e) {
                broke(String.valueOf(e.getMessage()));
                if (log != null) log.line("! " + e.getMessage());
                return;
            }
            if (log != null) log.line("  -> exit " + (o.code < 0 ? "?" : String.valueOf(o.code)) + (o.text.isEmpty() ? "" : ", " + reading(o.text)));
            result(o);
        }
    }

    /** Turns a bridge answer into an Out. A refused or lost connection throws IOException so the run stops. */
    static Out fromResult(AdbResult r) throws IOException {
        if (r.isOk()) {
            String t = r.text.equals("(NO OUTPUT)") ? "" : r.text;
            if (t.endsWith(" [CUT]")) t = t.substring(0, t.length() - 6);
            return new Out(t, 0);
        }
        if (r.needsClient()) throw new IOException(AdbResult.NEEDS_CLIENT);
        if (r.text.startsWith("EXIT ")) {
            int sp = r.text.indexOf(':');
            String head = sp < 0 ? r.text.substring(5) : r.text.substring(5, sp);
            String body = sp < 0 ? "" : r.text.substring(sp + 1).trim();
            try { return new Out(body, Integer.parseInt(head.trim())); } catch (NumberFormatException e) { return new Out(body, 1); }
        }
        throw new IOException(r.text);
    }
}
