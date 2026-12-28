package com.nokoding.visorlink;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;

import java.io.File;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 1.14 TV STEPS: what the two screens share. It lives as long as the process, so a step keeps running when the screen is left
 * and its result is still under it on the way back. Everything here is touched on the main thread only.
 */
final class StepHub {
    /** The last thing a step did. */
    static final class Kept {
        boolean running, ok;
        /** 1.15: when it ended, 0 when not known. */
        long at;
        String code = "", text = "";
        final List<String> lines = new ArrayList<>();
        /** The picture or report, while the process lives. */
        File file;
        String type = "";
    }

    private static final String PREFS = "tvsteps";
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    static Steps.Board board;
    /** Why there is no list: kind and words of StepClient.Fail, "" when fine. */
    static String problem = "", problemKind = "";
    /** The step the guided setup runs when it is done, or "". */
    static String pending = "";
    /** The id of the step running from this phone, or "". */
    static String running = "";

    private static final Map<String, Kept> KEPT = new HashMap<>();
    private static Runnable listener;
    private static boolean loading;

    private StepHub() {}

    static void listen(Runnable r) {
        listener = r;
    }

    static void forget(Runnable r) {
        if (listener == r) listener = null;
    }

    private static void changed() {
        if (listener != null) listener.run();
    }

    static File dir(Context c) {
        File d = new File(c.getCacheDir(), "tvsteps");
        d.mkdirs();
        return d;
    }

    /** A client for the paired TV. Blocking: worker threads only. */
    static StepClient client(Context c) throws StepClient.Fail {
        SharedPreferences sp = Prefs.of(c);
        String token = Prefs.token(sp);
        if (token == null) throw new StepClient.Fail(StepClient.UNPAIRED, "unpaired", "PAIR THIS PHONE WITH YOUR TV FIRST");
        AddressCache.Addr a = Sender.address(sp);
        String base = a == null ? null : Address.url(a.ip, a.port, "");
        if (base == null) throw new StepClient.Fail(StepClient.OFFLINE, "", "THE TV DOES NOT ANSWER");
        return new StepClient(base, token);
    }

    /** The kept result of a step, also from an earlier run of the app (words only, never the file). */
    static Kept kept(Context c, String id) {
        Kept k = KEPT.get(id);
        if (k != null) return k;
        String s = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(id, null);
        if (s == null) return null;
        String[] p = s.split("\n", -1);
        if (p.length < 3) return null;
        k = new Kept();
        k.ok = "done".equals(p[0]);
        k.code = p[1];
        k.text = p[2];
        for (int i = 3; i < p.length; i++) k.lines.add(p[i]);
        k.at = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getLong(id + ".at", 0);
        KEPT.put(id, k);
        return k;
    }

    private static void keep(Context c, String id, Kept k) {
        StringBuilder s = new StringBuilder(k.ok ? "done" : "failed").append('\n').append(k.code).append('\n').append(k.text.replace('\n', ' '));
        for (String l : k.lines) s.append('\n').append(l.replace('\n', ' '));
        c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(id, s.toString()).putLong(id + ".at", k.at).apply();
    }

    /** GET /steps in the background. */
    static void refresh(Context context) {
        if (loading) return;
        loading = true;
        final Context c = context.getApplicationContext();
        new Thread(new Runnable() {
            @Override public void run() {
                Steps.Board got = null;
                String words = "", kind = "", used = null;
                try {
                    StepClient tv = client(c);
                    used = tv.token();
                    got = tv.board();
                } catch (StepClient.Fail f) {
                    words = f.getMessage();
                    kind = f.kind;
                }
                final Steps.Board b = got;
                final String w = words, k = kind, token = used;
                MAIN.post(new Runnable() {
                    @Override public void run() {
                        loading = false;
                        if (StepClient.UNPAIRED.equals(k)) Prefs.clearTokenIf(Prefs.of(c), token);
                        if (b != null) board = b;
                        problem = w;
                        problemKind = k;
                        changed();
                    }
                });
            }
        }, "visorlink-steps").start();
    }

    interface Ended {
        void ended(String id, Kept k);
    }

    /** Runs one step. Ignored while another one runs. */
    static boolean start(Context context, final String id, final Ended ended) {
        if (!running.isEmpty()) return false;
        final Context c = context.getApplicationContext();
        Steps.Step listed = board == null ? null : board.find(id);
        final boolean makesFile = listed != null && !"text".equals(listed.gives);
        running = id;
        final Kept now = new Kept();
        now.running = true;
        now.text = "RUNNING ON THE TV";
        KEPT.put(id, now);
        changed();
        new Thread(new Runnable() {
            @Override public void run() {
                StepRunner.End end;
                String used = null;
                try {
                    StepClient tv = client(c);
                    used = tv.token();
                    File dir = dir(c);
                    // one picture or report at a time, old ones go
                    if (makesFile) clear(dir);
                    end = StepRunner.run(tv, id, dir, new StepRunner.Sleeper() {
                        @Override public void sleep(long ms) throws InterruptedException { Thread.sleep(ms); }
                    });
                } catch (StepClient.Fail f) {
                    end = new StepRunner.End();
                    end.code = f.code;
                    end.kind = f.kind;
                    end.text = f.getMessage();
                }
                final StepRunner.End e = end;
                final String token = used;
                MAIN.post(new Runnable() {
                    @Override public void run() {
                        running = "";
                        if (StepClient.UNPAIRED.equals(e.kind)) Prefs.clearTokenIf(Prefs.of(c), token);
                        Kept k = new Kept();
                        k.ok = e.ok;
                        k.code = e.code;
                        k.text = e.text;
                        if (e.run != null) k.lines.addAll(e.run.lines);
                        if (e.file != null) {
                            k.file = e.file;
                            k.type = e.run.fileType;
                        }
                        k.at = System.currentTimeMillis();
                        KEPT.put(id, k);
                        keep(c, id, k);
                        if ("setup.all".equals(id)) keepLines(c, k);
                        changed();
                        refresh(c);
                        if (ended != null) ended.ended(id, k);
                    }
                });
            }
        }, "visorlink-step").start();
        return true;
    }

    /** 1.15: SET UP EVERYTHING answers for every line, so each line's page and DECK SETUP know. */
    private static void keepLines(Context c, Kept all) {
        if (board == null) return;
        for (Steps.Step s : board.group(Steps.SETUP)) {
            if ("setup.all".equals(s.id)) continue;
            boolean done = all.ok || Menus.lineDone(all.lines, s.title);
            Kept k = new Kept();
            k.ok = done;
            k.at = all.at;
            k.code = done ? "" : all.code;
            k.text = done ? "DONE BY SET UP EVERYTHING" : "SET UP EVERYTHING DID NOT FINISH IT";
            KEPT.put(s.id, k);
            keep(c, s.id, k);
        }
    }

    private static void clear(File dir) {
        File[] old = dir.listFiles();
        if (old != null) for (File f : old) f.delete();
    }
}
