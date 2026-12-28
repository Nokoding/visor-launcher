package com.nokoding.visorlink;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.PowerManager;
import android.os.SystemClock;

/**
 * 1.3: the thread that collects the TV's replies. It runs for an hour after the last note that could be answered (PollPlan) and is woken
 * early by kick(). The rules are in ReplyRelay, PollPlan and ReplyBook (JVM tests). This class has NOT been run on a phone.
 */
final class ReplyPoller {
    static final ReplyBook BOOK = new ReplyBook();
    private static final WarmHttp NET = new WarmHttp();
    private static final Object LOCK = new Object();
    private static Thread thread;
    private static boolean kicked;

    static {
        NET.maxBody = 64 * 1024;
    }

    private ReplyPoller() {}

    /** Poll now: a repliable note was just sent, or the TV said that replies wait. */
    static void kick(Context c) {
        final Context app = c.getApplicationContext();
        synchronized (LOCK) {
            kicked = true;
            if (thread == null) {
                thread = new Thread(new Runnable() {
                    @Override public void run() { loop(app); }
                }, "visorlink-replies");
                thread.setDaemon(true);
                thread.start();
            } else {
                LOCK.notifyAll();
            }
        }
    }

    private static void loop(final Context app) {
        final SharedPreferences sp = Prefs.of(app);
        PowerManager pm = (PowerManager) app.getSystemService(Context.POWER_SERVICE);
        PowerManager.WakeLock wake = pm == null ? null : pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "visorlink:reply");
        if (wake != null) wake.setReferenceCounted(false);
        ReplyRelay relay = new ReplyRelay(BOOK);
        int failures = 0;
        boolean exited = false;
        try {
            while (true) {
                synchronized (LOCK) { kicked = false; }
                final String token = Prefs.token(sp);
                if (token == null) break;
                if (wake != null && Prefs.keepAlive(sp) && PollPlan.holdAwake(SystemClock.elapsedRealtime(), BOOK.lastRepliableAt())) {
                    wake.acquire(40_000L);
                }
                final AddressCache.Addr a = Sender.address(sp);
                ReplyRelay.Round r = a == null ? null : relay.round(new ReplyRelay.Tv() {
                    @Override public Http.Reply get() { return call("GET", a, "/replies?asks=1", token, null); }
                    @Override public Http.Reply ack(String json) { return call("POST", a, "/replies/ack", token, json); }
                }, new ReplyRelay.Fire() {
                    @Override public boolean fire(Object handle, String text) {
                        return ReplyActions.fire(app, (ReplyActions.Handle) handle, text);
                    }
                }, new ReplyRelay.Opener() {
                    @Override public int open(Object tap, String pkg) {
                        if (!BOOK.allows(pkg, Prefs.config(sp).apps)) return ReplyRelay.OPEN_FAILED;
                        return OpenActions.open(app, tap, pkg);
                    }
                }, SystemClock.elapsedRealtime());
                if (r != null && r.spotify) SpotNotice.asked(app);
                if (r != null && r.status == 401) {
                    Prefs.clearTokenIf(sp, token);
                    LinkLog.add(app, "REPLIES: THE TV NO LONGER KNOWS THIS PHONE");
                    break;
                }
                failures = r != null && r.status == 200 ? 0 : failures + 1;
                if (r != null && r.sent + r.failed + r.opened > 0) {
                    LinkLog.add(app, "REPLIES: " + r.sent + " SENT, " + r.opened + " OPEN REQUESTS, " + r.failed + " FAILED" + (r.unacked > 0 ? ", TV NOT TOLD" : ""));
                }
                long delay = PollPlan.delay(SystemClock.elapsedRealtime(), BOOK.lastActivityAt(), failures);
                synchronized (LOCK) {
                    if (kicked) continue;
                    if (delay == PollPlan.STOP) {
                        thread = null;
                        exited = true;
                        break;
                    }
                    LOCK.wait(delay);
                }
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } finally {
            if (wake != null && wake.isHeld()) wake.release();
            NET.close();
            if (!exited) {
                synchronized (LOCK) { thread = null; }
            }
        }
    }

    private static Http.Reply call(String method, AddressCache.Addr a, String path, String token, String json) {
        String type = json == null ? null : Http.JSON_TYPE;
        WarmHttp.Reply r = NET.call(method, a.ip, a.port, path, token, json, type);
        if (!r.answered() && r.reused) r = NET.call(method, a.ip, a.port, path, token, json, type);
        return new Http.Reply(r.status, r.body);
    }
}
