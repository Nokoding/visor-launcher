package com.nokoding.visorlink;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * 1.5: the zips waiting on SEND ZIP and what became of each. One for the whole app, so a rotation, a second share or a
 * screen built again neither loses a zip nor sends it twice. Nothing is sent until start() is called, which only the
 * SEND TO TV and TRY AGAIN buttons do. Pure Java, so the JVM tests run it against a local test server.
 */
final class ZipBox {
    static final int COPYING = 0, READY = 1, BAD = 2, WAITING = 3, SENDING = 4, DONE = 5, FAILED = 6, CANCELLED = 7;
    /** Kept free on the phone after a copy. */
    static final long SPARE = 16L << 20;

    static final class Item {
        volatile String name = "pack.zip";
        File file;
        long size;
        volatile int state = COPYING;
        /** Why it is BAD or FAILED. */
        String problem = "";
        /** What the names inside say, "" when unclear. */
        String found = "";
        /** What will be sent: found, or the person's choice. */
        String kind = "";
        boolean use = true;
        volatile int percent;
        // the TV's answer
        String installed = "";
        /** 1.15: its id on the TV (Deck 2.66), else "". */
        String tvId = "";
        int files, review;
        boolean used;

        boolean finished() { return state == DONE || state == BAD || state == CANCELLED; }
    }

    /** The one box of the app. */
    static final ZipBox APP = new ZipBox();

    private final List<Item> items = new ArrayList<Item>();
    private boolean sending;
    private volatile boolean cancel;
    /** The last send ended because the TV does not know this phone: the screen offers PAIR. */
    private volatile boolean unpaired;
    /** The screen on show, told after every change. May be called on any thread. */
    volatile Runnable changed;
    private int number;

    private void tell() {
        Runnable r = changed;
        if (r != null) r.run();
    }

    synchronized List<Item> items() { return new ArrayList<Item>(items); }

    synchronized boolean sending() { return sending; }

    boolean unpaired() { return unpaired; }

    /** A new zip, with the private file its copy goes to. The shared name is never used as a path. */
    synchronized Item add(File dir, String name) {
        if (items.size() >= ZipShare.MAX) return null;
        Item it = new Item();
        it.name = ZipShare.name(name);
        it.file = new File(dir, "z" + System.currentTimeMillis() + "-" + (++number) + ".zip");
        items.add(it);
        return it;
    }

    /** Drops what is over and done with, before new zips come in. */
    synchronized void prune() {
        if (sending) return;
        for (int i = items.size() - 1; i >= 0; i--) if (items.get(i).finished()) delete(items.remove(i));
    }

    /**
     * Copies the shared file and looks inside. in may be null (it could not be opened). free is the phone's free space.
     * Call on a worker thread.
     */
    void copy(Item it, InputStream in, long free) {
        String problem = "";
        long total = 0;
        try {
            if (in == null) throw new IOException("no stream");
            File dir = it.file.getParentFile();
            if (!dir.isDirectory() && !dir.mkdirs()) throw new IOException("no folder");
            OutputStream out = new FileOutputStream(it.file);
            try {
                byte[] buf = new byte[16 * 1024];
                int n;
                while ((n = in.read(buf)) >= 0) {
                    total += n;
                    if (total > ZipPeek.MAX_ANY) { problem = ZipPeek.overCap(ZipPeek.MAX_ANY); break; }
                    if (total + SPARE > free) { problem = "NOT ENOUGH SPACE ON THE PHONE"; break; }
                    out.write(buf, 0, n);
                    if (!has(it)) break; // the screen was closed
                }
            } finally {
                out.close();
            }
        } catch (IOException e) {
            problem = "COULD NOT READ THE FILE";
        } catch (RuntimeException e) {
            problem = "COULD NOT READ THE FILE";
        } finally {
            if (in != null) try { in.close(); } catch (IOException ignored) { /* nothing to do */ }
        }
        ZipPeek.Look look = null;
        if (problem.isEmpty()) {
            look = ZipPeek.look(it.file);
            problem = look.problem;
        }
        synchronized (this) {
            if (!items.contains(it)) { delete(it); return; }
            it.size = total;
            if (problem.isEmpty()) {
                it.found = it.kind = look.kind;
                it.state = READY;
            } else {
                it.problem = problem;
                it.state = BAD;
                delete(it);
            }
        }
        tell();
    }

    private synchronized boolean has(Item it) { return items.contains(it); }

    private static void delete(Item it) {
        if (it.file != null) it.file.delete();
    }

    synchronized void choose(Item it, String kind) {
        if (it.state != READY && it.state != FAILED) return;
        if (it.size > ZipPeek.cap(kind)) {
            it.kind = "";
            it.problem = ZipPeek.overCap(ZipPeek.cap(kind));
        } else {
            it.kind = kind;
            it.problem = "";
            it.state = READY;
        }
        tell();
    }

    private static boolean sendable(Item it) { return (it.state == READY || it.state == FAILED) && !it.kind.isEmpty(); }

    /** True when SEND TO TV may be pressed: something to send, nothing still copying and nothing without a kind. */
    synchronized boolean canSend() {
        if (sending) return false;
        boolean any = false;
        for (Item it : items) {
            if (it.state == COPYING || ((it.state == READY || it.state == FAILED) && it.kind.isEmpty())) return false;
            if (sendable(it)) any = true;
        }
        return any;
    }

    /** The tap on SEND TO TV. False when there is nothing to do or a send is already running; then nothing must be started. */
    synchronized boolean start() {
        if (!canSend()) return false;
        for (Item it : items) {
            if (!sendable(it)) continue;
            it.state = WAITING;
            it.problem = "";
            it.percent = 0;
        }
        sending = true;
        cancel = false;
        unpaired = false;
        tell();
        return true;
    }

    /** CANCEL: the one on its way and the ones still waiting are dropped, and their copies deleted. */
    synchronized void cancel() {
        if (!sending) return;
        cancel = true;
        for (Item it : items) {
            if (it.state == WAITING) {
                it.state = CANCELLED;
                delete(it);
            }
        }
        tell();
    }

    private synchronized Item next() {
        if (!cancel) {
            for (Item it : items) {
                if (it.state == WAITING) {
                    it.state = SENDING;
                    return it;
                }
            }
        }
        sending = false;
        return null;
    }

    private synchronized void failAll(String why) {
        for (Item it : items) {
            if (it.state == WAITING) {
                it.state = FAILED;
                it.problem = why;
            }
        }
        sending = false;
    }

    /** Sends what start() marked, one at a time. Blocking: call it on a worker thread, once after each true start(). */
    void run(PackClient c) {
        try {
            PackClient.StateResult s = c.state();
            if (s.tv == null || !s.tv.zips) {
                unpaired = s.reply.status == 401;
                failAll(s.tv != null ? UPDATE : say(s.reply));
                return;
            }
            Item it;
            while ((it = next()) != null) {
                tell();
                send(c, it);
                tell();
            }
        } finally {
            synchronized (this) {
                for (Item it : items) {
                    if (it.state == WAITING || it.state == SENDING) {
                        it.state = FAILED;
                        it.problem = "SOMETHING WENT WRONG";
                    }
                }
                sending = false;
            }
            tell();
        }
    }

    private void send(PackClient c, final Item it) {
        PackReply r = c.putZip(it.file, it.name, it.kind, it.use, new PackClient.Progress() {
            @Override public boolean onBytes(long sent, long total) {
                int p = total <= 0 ? 0 : (int) (sent * 100 / total);
                if (p != it.percent) {
                    it.percent = p;
                    tell();
                }
                return !cancel;
            }
        });
        synchronized (this) {
            if (r.ok() && installed(it, r.body)) {
                it.state = DONE;
                delete(it);
            } else if (cancel) {
                it.state = CANCELLED;
                delete(it);
            } else {
                it.state = FAILED;
                it.problem = r.ok() ? "BAD ANSWER FROM THE TV" : say(r);
                if (r.status == 401) unpaired = true;
                if ("kind".equals(r.code)) it.kind = "";
            }
        }
    }

    static final String UPDATE = "NEEDS VISOR 2.67, THE TV HAS AN OLDER ONE";

    /** Reads the TV's 200 answer into the item. False when it is not one. */
    static boolean installed(Item it, String json) {
        try {
            JSONObject o = new JSONObject(json);
            if (!o.optBoolean("ok")) return false;
            it.installed = shorten(o.optString("name", ""), 60);
            it.files = o.optInt("files");
            it.review = Math.max(0, o.optInt("review"));
            it.used = o.optBoolean("used");
            it.tvId = TvState.zipId(o.optString("id", "")) ? o.optString("id") : "";
            return true;
        } catch (JSONException e) {
            return false;
        }
    }

    private static String shorten(String s, int max) { return s.length() > max ? s.substring(0, max) : s; }

    /** A line for the screen. */
    static String say(PackReply r) {
        if (r.status < 0) return "TV NOT FOUND";
        if (r.ok()) return "OK";
        if (r.status == 401 || r.status == 403 || r.status == 429) return r.say();
        if (r.status == 404 || r.status == 405) return UPDATE;
        return r.error.isEmpty() ? "TV ERROR " + r.status : shorten(r.error, 120).toUpperCase(Locale.ROOT);
    }

    /** SEND ZIP was left with Back, or DONE: every copy goes. Does nothing while a send runs. */
    synchronized void clear() {
        if (sending) return;
        for (Item it : items) delete(it);
        items.clear();
        unpaired = false;
    }

    /** Deletes copies nobody is waiting for, left when the app was closed or killed. */
    synchronized void sweep(File dir) {
        File[] all = dir.listFiles();
        if (all == null) return;
        for (File f : all) {
            boolean wanted = false;
            for (Item it : items) if (f.equals(it.file)) wanted = true;
            if (!wanted) f.delete();
        }
    }
}
