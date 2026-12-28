package com.nokoding.deck;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

/**
 * 2.65 TV STEPS: the one running step, the finished runs and the one question on the TV. Pure Java. A run belongs to the
 * phone that started it. The question is only answered by the card (answer), never by a route.
 */
final class TvStepDesk {
    static final long KEEP_MS = 10 * 60_000, RUN_LIMIT_MS = 170_000, ASK_MS = 60_000;
    static final long WAIT_MS = 30_000, BLOCK_MS = 10 * 60_000;
    static final int MAX_RUNS = 8, MAX_LINES = 40, MAX_LINE = 200;

    static final String RUNNING = "running", DONE = "done", FAILED = "failed";

    static final class Run {
        String id = "", device = "", step = "", state = RUNNING, code = "", text = "";
        final List<String> lines = new ArrayList<>();
        File file;
        String type = "", name = "";
        long size, started, ended;
    }

    private final ArrayList<Run> runs = new ArrayList<>();

    /** The running step, or null. A run over its time limit is failed here. */
    synchronized Run running(long now) {
        for (Run r : runs) {
            if (!RUNNING.equals(r.state)) continue;
            if (now - r.started < RUN_LIMIT_MS) return r;
            end(r, false, "timeout", "It took too long. Look at the TV and try again", null, now);
        }
        return null;
    }

    /** A new run, or null when one is running. */
    synchronized Run begin(String id, String device, String step, long now) {
        if (running(now) != null) return null;
        sweep(now);
        Run r = new Run();
        r.id = id;
        r.device = device;
        r.step = step;
        r.started = now;
        runs.add(r);
        while (runs.size() > MAX_RUNS) drop(runs.remove(0));
        return r;
    }

    /** Ends a run once. A late answer of a run that already ended is dropped. */
    synchronized void end(Run r, boolean ok, String code, String text, List<String> lines, long now) {
        if (!RUNNING.equals(r.state)) return;
        r.state = ok ? DONE : FAILED;
        r.code = ok ? "" : code;
        r.text = clip(text);
        if (lines != null) for (String l : lines) if (r.lines.size() < MAX_LINES) r.lines.add(clip(l));
        r.ended = now;
    }

    /** Gives a running run its file. The files of earlier runs go. */
    synchronized void file(Run r, File f, String type, String name) {
        for (Run x : runs) if (x != r) drop(x);
        r.file = f;
        r.type = type;
        r.name = name;
        r.size = f.length();
    }

    synchronized Run find(String id, String device, long now) {
        sweep(now);
        for (Run r : runs) if (r.id.equals(id) && r.device.equals(device)) return r;
        return null;
    }

    private void sweep(long now) {
        for (int i = runs.size() - 1; i >= 0; i--) {
            Run r = runs.get(i);
            if (!RUNNING.equals(r.state) && now - r.ended > KEEP_MS) drop(runs.remove(i));
        }
    }

    private static void drop(Run r) {
        if (r.file != null) {
            // a file that is gone already is fine
            boolean gone = r.file.delete();
            if (gone || !r.file.exists()) r.file = null;
        }
    }

    private static String clip(String s) {
        String t = s == null ? "" : s;
        return t.length() > MAX_LINE ? t.substring(0, MAX_LINE) : t;
    }

    // ------------------------------------------------------------------ the question

    static final String WAITING = "waiting", ALLOWED = "allowed", REFUSED = "refused";

    static final class Ask {
        String id = "", device = "", name = "", code = "", state = WAITING, why = "";
        long until;
    }

    private Ask ask;
    private long quietUntil, blockedUntil;
    private int refusals;

    private void expire(long now) {
        if (ask != null && WAITING.equals(ask.state) && now >= ask.until) {
            ask.state = FAILED;
            ask.why = "expired";
            quietUntil = now + WAIT_MS;
        }
    }

    /** The question now, or null. */
    synchronized Ask current(long now) {
        expire(now);
        return ask;
    }

    synchronized int waitSeconds(long now) {
        long until = Math.max(quietUntil, blockedUntil);
        return until <= now ? 0 : (int) ((until - now + 999) / 1000);
    }

    /** A new question, the same one for the same phone, or null when another is up or the TV just asked. */
    synchronized Ask ask(String id, String device, String name, String code, long now) {
        expire(now);
        if (ask != null && WAITING.equals(ask.state)) return ask.device.equals(device) ? ask : null;
        if (waitSeconds(now) > 0) return null;
        Ask a = new Ask();
        a.id = id;
        a.device = device;
        a.name = name;
        a.code = code;
        a.until = now + ASK_MS;
        ask = a;
        return a;
    }

    /** OK or BACK on the card. Returns the question when this press answered it. */
    synchronized Ask answer(String id, boolean ok, long now) {
        expire(now);
        if (ask == null || !ask.id.equals(id) || !WAITING.equals(ask.state)) return null;
        ask.state = ok ? ALLOWED : REFUSED;
        if (ok) {
            refusals = 0;
        } else {
            quietUntil = now + WAIT_MS;
            if (++refusals >= 2) { blockedUntil = now + BLOCK_MS; refusals = 0; }
        }
        return ask;
    }

    /** The card could not be shown, or was closed without an answer. */
    synchronized void lost(String id, String why, long now) {
        expire(now);
        if (ask == null || !ask.id.equals(id) || !WAITING.equals(ask.state)) return;
        ask.state = FAILED;
        ask.why = why;
        quietUntil = now + WAIT_MS;
    }
}
