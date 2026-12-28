package com.nokoding.visorlink;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Process;
import android.os.SystemClock;

import java.net.Inet4Address;
import java.net.InetAddress;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;

/**
 * The note lane. One daemon worker thread at foreground priority posts notes to the TV one at a time. A note goes onto the queue
 * the moment the notification listener hands it over, and the worker takes it with no delay, no batching and no timer. The TV
 * address comes from AddressCache (no lookup per note), the connection is kept warm when the TV allows it (WarmHttp), and the
 * retry rules are in SendFlow. The packs lane does not share this thread or any lock with it. When the TV does not answer,
 * everything still waiting is dropped, so retries never pile up. The latency of every send goes into STATS.
 */
final class Sender {
    private static final int QUEUE_MAX = 20;
    /** Do not look a typed host name up again for this long after a failure. */
    private static final long FOLLOW_COOLDOWN_MS = 15000;

    static final LatencyStats STATS = new LatencyStats();
    static final AddressCache CACHE = new AddressCache();
    static final WarmHttp NET = new WarmHttp();

    private static final class Job {
        final String json;
        final long t0;
        final Context ctx;
        Job(Context ctx, String json, long t0) { this.ctx = ctx; this.json = json; this.t0 = t0; }
    }

    private static final BlockingQueue<Job> QUEUE = new ArrayBlockingQueue<>(QUEUE_MAX);
    private static Thread worker;
    private static long followFailedAt = Long.MIN_VALUE / 2;
    /** The last answer of the TV said that voice replies wait. */
    private static volatile boolean repliesWaiting;

    private static final SendFlow.Env ENV = new SendFlow.Env() {
        @Override public long now() { return SystemClock.elapsedRealtime(); }
        @Override public void sleep(long ms) {
            try { Thread.sleep(ms); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
        }
    };

    private static final SendFlow.Net NOTE_NET = new SendFlow.Net() {
        @Override public WarmHttp.Reply post(String ip, int port, String token, String json) {
            PackClient.noteStarted(); // counts against the TV's 10 a second, never waits
            WarmHttp.Reply r = NET.call("POST", ip, port, "/note", token, json, Http.JSON_TYPE);
            if (ReplyModel.hint(r.body) > 0) repliesWaiting = true;
            return r;
        }
        @Override public void drop() { NET.close(); }
    };

    private Sender() {}

    /** Queues one JSON body. t0 is SystemClock.elapsedRealtime() at the listener callback. Drops it when the queue is full. */
    static synchronized void send(Context c, String json, long t0) {
        if (worker == null || !worker.isAlive()) {
            worker = new Thread(new Runnable() {
                @Override public void run() {
                    Process.setThreadPriority(Process.THREAD_PRIORITY_FOREGROUND);
                    loop();
                }
            }, "visorlink-send");
            worker.setDaemon(true);
            worker.start();
        }
        QUEUE.offer(new Job(c.getApplicationContext(), json, t0)); // a full queue means the TV is slow: drop the newest
    }

    private static void loop() {
        while (true) {
            Job job;
            try {
                job = QUEUE.take();
            } catch (InterruptedException e) {
                return;
            }
            Context c = job.ctx;
            SharedPreferences sp = Prefs.of(c);
            String result = one(c, sp, job);
            Prefs.setResult(sp, result);
            LinkLog.add(c, "NOTE: " + result + "  " + (SystemClock.elapsedRealtime() - job.t0) + " MS");
            if (repliesWaiting) {
                repliesWaiting = false;
                ReplyPoller.kick(c);
            }
            if (LinkResult.unreachable(result) || LinkResult.NOT_PAIRED.equals(result) || LinkResult.UNPAIRED.equals(result)) {
                QUEUE.clear();
            }
        }
    }

    private static String one(Context c, SharedPreferences sp, Job job) {
        String token = Prefs.token(sp);
        if (token == null) return LinkResult.NOT_PAIRED;
        if (!follow(sp)) {
            STATS.add(ENV.now() - job.t0, false, false);
            return LinkResult.TV_NOT_FOUND;
        }
        SendFlow.Result r = new SendFlow(CACHE, NOTE_NET, new TvResolver(c), ENV).note(token, job.json, job.t0);
        STATS.add(r.ms, r.sent(), r.retried());
        if (r.moved != null) Prefs.saveAddress(sp, r.moved.ip, r.moved.port);
        // 401 means the TV removed this phone. Forget the token so the screen shows UNPAIRED.
        if (LinkResult.UNPAIRED.equals(r.word)) Prefs.clearTokenIf(sp, token);
        return r.word;
    }

    /** Makes the cache match the pairing. A literal address costs nothing. A typed name is looked up once, here, not per note. */
    private static boolean follow(SharedPreferences sp) {
        String host = Prefs.tvHost(sp);
        int port = Prefs.tvPort(sp);
        if (!CACHE.needsFollow(host, port)) return true;
        long now = ENV.now();
        if (now - followFailedAt < FOLLOW_COOLDOWN_MS) return false;
        String ip = literal(host);
        if (ip == null) {
            followFailedAt = now;
            return false;
        }
        CACHE.follow(host, port, ip, now);
        return true;
    }

    /** The TV's cached address, following the stored pairing first. Null when a typed name cannot be looked up. */
    static AddressCache.Addr address(SharedPreferences sp) {
        synchronized (Sender.class) {
            return follow(sp) ? CACHE.current() : null;
        }
    }

    /** The IPv4 text for a host: itself when it already is one, else one lookup. Null unless the result is a private address. */
    static String literal(String host) {
        String h = Address.cleanHost(host);
        if (h.isEmpty()) return null;
        if (Address.ipv4(h) != null) return Address.isPrivateHost(h) ? h : null;
        try {
            for (InetAddress a : InetAddress.getAllByName(h)) {
                if (a instanceof Inet4Address) {
                    String ip = a.getHostAddress();
                    return ip != null && Address.isPrivateHost(ip) ? ip : null;
                }
            }
        } catch (java.io.IOException | RuntimeException e) {
            return null;
        }
        return null;
    }

    /**
     * GET /ping on the same warm connection the notes use. Blocking: call it from a worker thread. Records the round trip in STATS
     * and returns the result word (PAIRED, UNPAIRED, TV NOT FOUND, NOT PAIRED or TV ERROR n). A 401 clears the pairing token.
     */
    static String ping(Context c) {
        SharedPreferences sp = Prefs.of(c.getApplicationContext());
        String token = Prefs.token(sp);
        if (token == null) return LinkResult.NOT_PAIRED;
        if (!follow(sp)) {
            STATS.ping(0, -1, false, SystemClock.elapsedRealtime());
            return LinkResult.TV_NOT_FOUND;
        }
        AddressCache.Addr a = CACHE.current();
        WarmHttp.Reply r = NET.call("GET", a.ip, a.port, "/ping", token, null, null);
        if (!r.answered() && r.reused) r = NET.call("GET", a.ip, a.port, "/ping", token, null, null);
        boolean ok = r.status >= 200 && r.status < 300;
        if (r.answered()) CACHE.confirm(SystemClock.elapsedRealtime());
        else CACHE.failed(SystemClock.elapsedRealtime());
        if (ReplyModel.hint(r.body) > 0) ReplyPoller.kick(c);
        STATS.ping(r.totalMs, r.reused ? -1 : r.connectMs, ok, SystemClock.elapsedRealtime());
        if (r.status == 401) Prefs.clearTokenIf(sp, token);
        return r.answered() ? LinkResult.fromPing(r.status) : LinkResult.TV_NOT_FOUND;
    }

    /**
     * The phone's network changed. Drops the warm connection, marks the address stale and, in the background, checks that the TV
     * still answers at the cached address, searching for it only when it does not. Cheap when nothing is paired.
     */
    static void networkChanged(final Context c) {
        final Context app = c.getApplicationContext();
        final SharedPreferences sp = Prefs.of(app);
        final String token = Prefs.token(sp);
        if (token == null) return;
        NET.close();
        CACHE.networkChanged(ENV.now());
        new Thread(new Runnable() {
            @Override public void run() {
                if (!follow(sp)) return;
                AddressCache.Addr a = CACHE.current();
                if (a == null) return;
                WarmHttp.Reply r = NET.call("GET", a.ip, a.port, "/ping", token, null, null);
                if (r.answered()) {
                    CACHE.confirm(ENV.now());
                    return;
                }
                if (!CACHE.shouldRefresh(ENV.now())) return;
                CACHE.refreshStarted(ENV.now());
                AddressCache.Addr found = new TvResolver(app).refresh(token, SendFlow.REFRESH_MS);
                if (found != null && !found.same(a)) {
                    Prefs.saveAddress(sp, found.ip, found.port); // first, so follow() sees the same address as the cache
                    CACHE.refreshed(found.ip, found.port, ENV.now());
                }
            }
        }, "visorlink-netchange").start();
    }

    /** Pairing changed or the app is closing the link: the cache starts over from the stored pairing. */
    static void forgetAddress() {
        NET.close();
        CACHE.clear();
    }
}
