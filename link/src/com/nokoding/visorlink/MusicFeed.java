package com.nokoding.visorlink;

import java.io.IOException;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.Proxy;

/**
 * 1.7 phone music: the two threads that talk to the TV. One reports what plays (MusicPlan) and sends a cover when the TV
 * asks for it, the other holds one request open for keys while a song plays or was just paused. Neither touches the note
 * lane, and neither takes a wake lock. Both end when there is nothing to do. Pure Java. Song names are never logged.
 */
final class MusicFeed {
    static final int COVER_MAX = 256 * 1024;
    /** The TV holds a key request for 20 seconds. */
    static final int KEY_READ_MS = 27_000;
    static final long KEY_GAP_MS = 250L, EMPTY_GAP_MS = 2_000L, OLD_TV_MS = 10 * 60_000L, BACKOFF_MAX_MS = 60_000L;
    static final int GIVE_UP = 5;

    /** What the phone gives the feed. */
    interface Env {
        long now();
        /** The TV's address, or null when it must not be tried now. */
        AddressCache.Addr tv();
        /** The pairing token, or null. */
        String token();
        /** The TV forgot this phone. */
        void unpaired(String token);
        /** The TV stopped answering several times. */
        void lost();
        /** The picture as a JPEG of at most 640 pixels and COVER_MAX bytes, or null. */
        byte[] encode(Object art);
        /** A key from the TV. */
        void key(String a, long v);
        /** A short line for the link log. Never a title. */
        void log(String words);
    }

    private final Env env;
    private final MusicPlan plan;
    private final WarmHttp net = new WarmHttp();
    private final WarmHttp keyNet;
    private final Object lock = new Object();
    private MusicSnap snap;
    private Thread sender, waiter;
    private boolean enabled, coverWanted;
    private long quietUntil = Long.MIN_VALUE / 2;
    private int failures, version, seen;
    private String said = "";

    MusicFeed(Env env, long session) {
        this.env = env;
        this.plan = new MusicPlan(session);
        this.keyNet = new WarmHttp(WarmHttp.CONNECT_MS, KEY_READ_MS);
    }

    /** What plays now (null: nothing). Call for every change. */
    void offer(MusicSnap s) {
        synchronized (lock) {
            enabled = true;
            snap = s;
            version++;
            start();
            lock.notifyAll();
        }
    }

    /** PHONE MUSIC was switched off. The TV is told once. */
    void off() {
        synchronized (lock) {
            enabled = false;
            snap = null;
            version++;
            if (plan.saidSomething()) start();
            lock.notifyAll();
        }
    }

    /** Ends the threads without a word to the TV. A held request ends on its own. */
    void stop() {
        synchronized (lock) {
            enabled = false;
            snap = null;
            version++;
            plan.sent(null, env.now());
            lock.notifyAll();
        }
    }

    private boolean holding() {
        return enabled && !plan.slow && snap != null && snap.alive(env.now()) && plan.saidSomething();
    }

    private void start() {
        if (sender == null) sender = thread("visorlink-music", this::report);
    }

    private static Thread thread(String name, Runnable r) {
        Thread t = new Thread(r, name);
        t.setDaemon(true);
        t.start();
        return t;
    }

    private boolean busy() {
        synchronized (lock) { return sender != null || waiter != null; }
    }

    /** For the tests. */
    boolean idleNow() { return !busy(); }

    // ------------------------------------------------------------------ reports

    private void report() {
        try {
            while (true) {
                MusicSnap s;
                String body;
                boolean leaving;
                synchronized (lock) {
                    long now = env.now();
                    seen = version;
                    leaving = !enabled;
                    if (leaving && !plan.saidSomething()) return;
                    s = snap;
                    long due = leaving ? 0 : plan.due(s, now);
                    if (due >= 0) due = Math.max(due, quietUntil - now);
                    if (coverWanted && !leaving && s != null && quietUntil <= now) due = 0;
                    // nothing more to say: the thread ends, the next change starts one again
                    if (due < 0) return;
                    // a TV that stays away is not asked forever about a song that no longer plays
                    if (failures >= GIVE_UP && !leaving && (s == null || !s.playing)) return;
                    if (due > 0) {
                        if (leaving) return;
                        lock.wait(due);
                        continue;
                    }
                    if (!leaving && plan.due(s, now) != 0) {
                        body = null;   // only the cover
                    } else {
                        body = leaving ? plan.off() : plan.body(s, now);
                    }
                }
                if (body != null && !post(body, s, leaving)) {
                    if (leaving) return;
                    continue;
                }
                cover();
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } finally {
            synchronized (lock) {
                sender = null;
                // something changed while this thread was ending
                if (version != seen && (enabled || plan.saidSomething())) start();
            }
        }
    }

    private boolean post(String body, MusicSnap s, boolean leaving) {
        String token = env.token();
        AddressCache.Addr a = token == null ? null : env.tv();
        if (a == null) {
            failed(0, token);   // not paired, or not on wifi: nothing was tried
            return false;
        }
        WarmHttp.Reply r = net.call("POST", a.ip, a.port, "/music", token, body, Http.JSON_TYPE);
        if (!r.answered() && r.reused) r = net.call("POST", a.ip, a.port, "/music", token, body, Http.JSON_TYPE);
        if (r.status != 200) {
            failed(r.status, token);
            return false;
        }
        MusicPlan.Answer ans = MusicPlan.answer(r.body);
        synchronized (lock) {
            failures = 0;
            quietUntil = Long.MIN_VALUE / 2;
            plan.slow = ans.off || ans.idle;
            if (!leaving) plan.sent(s, env.now());
            coverWanted = ans.cover;
            if (holding() && waiter == null) waiter = thread("visorlink-music-keys", this::keys);
        }
        say(ans.off ? "PHONE MUSIC IS OFF ON THE TV" : "THE TV SHOWS WHAT THE PHONE PLAYS");
        return true;
    }

    private void failed(int status, String token) {
        if (status == 401) {
            env.unpaired(token);
            say("THE TV NO LONGER KNOWS THIS PHONE");
        }
        boolean lost;
        synchronized (lock) {
            failures++;
            long wait = status == 404 ? OLD_TV_MS : status == 401 || token == null ? BACKOFF_MAX_MS
                    : status == 429 ? 2000 : Math.min(BACKOFF_MAX_MS, 1000L << Math.min(failures, 6));
            quietUntil = env.now() + wait;
            coverWanted = false;
            lost = status < 0 && failures == 3;
            if (status == 401 || token == null) {
                enabled = false;
                plan.sent(null, env.now());
            }
        }
        if (status == 404) say("PHONE MUSIC NEEDS VISOR 2.67, THE TV HAS AN OLDER ONE");
        if (lost) env.lost();
    }

    private void say(String words) {
        synchronized (lock) {
            if (words.equals(said)) return;
            said = words;
        }
        env.log("MUSIC: " + words);
    }

    // ------------------------------------------------------------------ the cover

    private void cover() {
        MusicSnap s;
        int song;
        synchronized (lock) {
            if (!coverWanted || !enabled) return;
            coverWanted = false;
            s = snap;
            song = plan.song();
        }
        if (s == null || s.art == null) return;
        byte[] jpeg = env.encode(s.art);
        String token = env.token();
        AddressCache.Addr a = env.tv();
        if (jpeg == null || jpeg.length == 0 || jpeg.length > COVER_MAX || token == null || a == null) return;
        // if it does not arrive the TV asks again with the next report
        putCover(a, token, plan.session(), song, jpeg);
    }

    static int putCover(AddressCache.Addr a, String token, long session, int song, byte[] jpeg) {
        HttpURLConnection c = null;
        try {
            c = (HttpURLConnection) java.net.URI.create("http://" + a.ip + ":" + a.port + "/music/cover").toURL().openConnection(Proxy.NO_PROXY);
            c.setConnectTimeout(Http.TIMEOUT_MS);
            c.setReadTimeout(8000);
            c.setInstanceFollowRedirects(false);
            c.setUseCaches(false);
            c.setRequestMethod("PUT");
            c.setRequestProperty(Token.HEADER, token);
            c.setRequestProperty(Http.APP_HEADER, Http.APP_VERSION);
            c.setRequestProperty("X-Music-Session", String.valueOf(session));
            c.setRequestProperty("X-Music-Song", String.valueOf(song));
            c.setRequestProperty("Content-Type", "image/jpeg");
            c.setDoOutput(true);
            c.setFixedLengthStreamingMode(jpeg.length);
            try (OutputStream os = c.getOutputStream()) { os.write(jpeg); }
            return c.getResponseCode();
        } catch (IOException | RuntimeException e) {
            return -1;
        } finally {
            if (c != null) c.disconnect();
        }
    }

    // ------------------------------------------------------------------ keys

    private void keys() {
        try {
            while (true) {
                synchronized (lock) {
                    if (!holding()) return;
                }
                long asked = env.now();
                String token = env.token();
                AddressCache.Addr a = token == null ? null : env.tv();
                if (a == null) return;
                WarmHttp.Reply r = keyNet.call("GET", a.ip, a.port, "/music/keys", token, null, null);
                // the reports say what is wrong, and start this again when the TV answers
                if (r.status != 200) return;
                MusicPlan.Answer ans = MusicPlan.answer(r.body);
                boolean take;
                synchronized (lock) {
                    take = enabled;
                    plan.slow = ans.off || ans.idle;
                    if (ans.cover) {
                        coverWanted = true;
                        start();
                        lock.notifyAll();
                    }
                }
                if (take) for (MusicPlan.Key k : ans.keys) env.key(k.a, k.v);
                synchronized (lock) {
                    // a TV that answers at once with nothing is not asked again and again
                    boolean hurried = ans.keys.isEmpty() && env.now() - asked < 1000;
                    long left = asked + (hurried ? EMPTY_GAP_MS : KEY_GAP_MS) - env.now();
                    if (left > 0) lock.wait(left);
                }
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } finally {
            synchronized (lock) { waiter = null; }
        }
    }
}
