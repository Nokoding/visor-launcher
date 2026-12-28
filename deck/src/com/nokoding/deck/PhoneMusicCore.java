package com.nokoding.deck;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * 2.54: the phone music routes, all with the pairing token (NoteServer checks it):
 * POST /music (what the phone plays), PUT /music/cover (one picture per song) and GET /music/keys (held open until a key
 * is pressed on the music screen, 20 seconds at most). The held request costs no receiver thread and no wake lock.
 * Titles go to the screen only, never to a log or a file. Pure Java, so the tests run it over a real socket.
 * PhoneMusicServe is the Android side. Left out of the public build.
 */
final class PhoneMusicCore {
    static final long HOLD_MS = 20_000L, GATHER_MS = 120L, CHECK_MS = 5_000L, COVER_MS = 8_000L;
    /** Shorter in the tests. */
    long holdMs = HOLD_MS;

    /** What the TV gives the core. */
    interface Host {
        long now();
        /** PHONE MUSIC or MUSIC SCREEN is off. */
        boolean off();
        /** The TV's screen is off: the phone need not wait for keys. */
        boolean idle();
        /** The picture is small enough, by its header. */
        boolean fits(byte[] picture);
        boolean paired(String deviceId);
        /** The phone to show, or null for none. art is its cover file, stamp 0 for none. Called with the lock held. */
        void show(PhoneMusicBook.Phone p, byte[] art, int stamp);
    }

    private final Host host;
    private final PhoneMusicBook book = new PhoneMusicBook();
    private final Map<String, Waiter> waiters = new HashMap<>();
    private final ScheduledThreadPoolExecutor timer;
    private final AtomicBoolean coverBusy = new AtomicBoolean();
    private boolean checking;

    private static final class Waiter {
        final Socket socket;
        final OutputStream out;
        Waiter(Socket socket, OutputStream out) { this.socket = socket; this.out = out; }
    }

    PhoneMusicCore(Host host) {
        this.host = host;
        timer = new ScheduledThreadPoolExecutor(1, r -> {
            Thread t = new Thread(r, "deck-phone-music");
            t.setDaemon(true);
            return t;
        });
        timer.setKeepAliveTime(30, TimeUnit.SECONDS);
        timer.allowCoreThreadTimeOut(true);
        timer.setRemoveOnCancelPolicy(true);
    }

    static boolean takes(String path) { return "/music".equals(path) || path.startsWith("/music/"); }

    private long now() { return host.now(); }

    /** Null: the socket is kept here, answered and closed later. */
    PackRoutes.Reply take(NoteHttp.Head head, InputStream body, Socket socket, OutputStream out, String deviceId, String deviceName) {
        if ("/music".equals(head.path)) return "POST".equals(head.method) ? report(head, body, deviceId, deviceName) : no(405);
        if ("/music/cover".equals(head.path)) return "PUT".equals(head.method) ? cover(head, body, deviceId) : no(405);
        if ("/music/keys".equals(head.path)) return "GET".equals(head.method) ? keys(socket, out, deviceId) : no(405);
        return no(404);
    }

    private static PackRoutes.Reply no(int status) { return new PackRoutes.Reply(status, "{\"error\":\"" + NoteHttp.reason(status) + "\"}"); }

    private PackRoutes.Reply report(NoteHttp.Head head, InputStream in, String id, String name) {
        int bad = NoteHttp.bodyStatus(head.contentLength, PhoneMusicWire.BODY_MAX);
        if (bad != 0) return no(bad);
        byte[] b = read(in, (int) head.contentLength);
        if (b == null) return no(400);
        PhoneMusicWire.State s = PhoneMusicWire.parse(new String(b, StandardCharsets.UTF_8));
        if (s == null) return no(400);
        boolean off = host.off();
        synchronized (book) {
            long t = now();
            if (off) book.clear();
            else book.update(id, name, s, t);
            push(t);
            watch();
            return new PackRoutes.Reply(200, PhoneMusicBook.answer(!off && book.wantsCover(id, t), off, host.idle(), null));
        }
    }

    private PackRoutes.Reply cover(NoteHttp.Head head, InputStream in, String id) {
        int bad = NoteHttp.bodyStatus(head.contentLength, PhoneMusicWire.COVER_MAX);
        if (bad != 0) return no(bad);
        long session;
        int song;
        try {
            session = Long.parseLong(String.valueOf(head.header("X-Music-Session")));
            song = Integer.parseInt(String.valueOf(head.header("X-Music-Song")));
        } catch (NumberFormatException e) {
            return no(400);
        }
        // one picture at a time, so a slow sender can never hold more than one receiver thread
        if (!coverBusy.compareAndSet(false, true)) return no(429);
        try {
            byte[] b = read(in, (int) head.contentLength);
            if (b == null) return no(400);
            boolean fine = PhoneMusicWire.picture(b) && host.fits(b);
            synchronized (book) {
                long t = now();
                if (!fine) {
                    book.badCover(id, song);
                    return no(415);
                }
                if (!host.off() && book.cover(id, session, song, b, t)) push(t);
                return new PackRoutes.Reply(200, "{\"ok\":true}");
            }
        } finally {
            coverBusy.set(false);
        }
    }

    private byte[] read(InputStream in, int len) {
        byte[] buf = new byte[len];
        long end = now() + COVER_MS;
        try {
            int n = 0;
            while (n < len) {
                int r = in.read(buf, n, len - n);
                if (r < 0 || now() > end) return null;
                n += r;
            }
        } catch (IOException e) {
            return null;
        }
        return buf;
    }

    // ------------------------------------------------------------------ keys

    private PackRoutes.Reply keys(Socket socket, OutputStream out, String id) {
        boolean off = host.off();
        synchronized (book) {
            long t = now();
            book.seen(id, t);
            // nothing to wait for: answer now, so the phone stops asking
            if (off || host.idle() || book.hasKeys(id, t)) {
                return new PackRoutes.Reply(200, PhoneMusicBook.answer(!off && book.wantsCover(id, t), off, host.idle(), book.takeKeys(id, t)));
            }
            final Waiter w = new Waiter(socket, out);
            final Waiter old = waiters.put(id, w);
            if (old != null) timer.execute(() -> answer(old, PhoneMusicBook.answer(false, false, false, "[]")));
            timer.schedule(() -> finish(id, w), holdMs, TimeUnit.MILLISECONDS);
            return null;
        }
    }

    /** Answers the held request of this phone, with whatever keys wait. On the timer thread. */
    private void finish(String id, Waiter only) {
        Waiter w;
        String json;
        synchronized (book) {
            w = waiters.get(id);
            if (w == null || only != null && w != only) return;
            waiters.remove(id);
            long t = now();
            json = PhoneMusicBook.answer(book.wantsCover(id, t), host.off(), host.idle(), book.takeKeys(id, t));
        }
        answer(w, json);
    }

    private static void answer(Waiter w, String json) {
        try {
            w.out.write(NoteHttp.response(200, json).getBytes(StandardCharsets.UTF_8));
            w.out.flush();
        } catch (Throwable ignored) {
            // the phone went away
        }
        try { w.socket.close(); } catch (Throwable ignored) {}
    }

    /** A key on the music screen, for the phone that is shown. */
    boolean press(int act) {
        synchronized (book) {
            long t = now();
            PhoneMusicBook.Phone p = book.winner(t);
            if (p == null) return false;
            if (act == MusicGate.ACT_TOGGLE) book.press(p.id, PhoneMusicBook.KEY_TOGGLE, 0, t);
            else if (act == MusicGate.ACT_PREV) book.press(p.id, PhoneMusicBook.KEY_PREV, 0, t);
            else if (act == MusicGate.ACT_NEXT) book.press(p.id, PhoneMusicBook.KEY_NEXT, 0, t);
            else if (act == MusicGate.ACT_BACK) book.press(p.id, PhoneMusicBook.KEY_SEEK, -MusicGate.SEEK_MS, t);
            else if (act == MusicGate.ACT_FWD) book.press(p.id, PhoneMusicBook.KEY_SEEK, MusicGate.SEEK_MS, t);
            else if (act == MusicGate.ACT_VOL_UP) book.press(p.id, PhoneMusicBook.KEY_VOLUME, 1, t);
            else if (act == MusicGate.ACT_VOL_DOWN) book.press(p.id, PhoneMusicBook.KEY_VOLUME, -1, t);
            else return false;
            final String id = p.id;
            timer.schedule(() -> finish(id, null), GATHER_MS, TimeUnit.MILLISECONDS);
            return true;
        }
    }

    // ------------------------------------------------------------------ to the screen, and quiet phones

    /** Hands the shown phone to the screen. Called with the lock held, so the order is kept. */
    private void push(long t) {
        PhoneMusicBook.Phone p = book.winner(t);
        byte[] art = book.coverOf(p);
        host.show(p, art, art == null ? 0 : PhoneMusicBook.stamp(p));
    }

    private void watch() {
        if (checking || !book.playingAny()) return;
        checking = true;
        timer.schedule(this::check, CHECK_MS, TimeUnit.MILLISECONDS);
    }

    void check() {
        synchronized (book) {
            checking = false;
            long t = now();
            boolean changed = false;
            // a phone that was unpaired on the TV goes at once
            for (String id : book.ids()) if (!host.paired(id)) { book.remove(id); changed = true; }
            if (book.expire(t)) changed = true;
            if (changed) push(t);
            watch();
        }
    }

    /** Closes what is held and forgets the phones. */
    void clear() {
        synchronized (book) {
            for (Waiter w : waiters.values()) {
                try { w.socket.close(); } catch (Throwable ignored) {}
            }
            waiters.clear();
            book.clear();
        }
    }
}
