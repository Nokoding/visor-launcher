package com.nokoding.deck;

import android.content.Context;
import android.os.SystemClock;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.FilterOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/**
 * 2.23: the LAN receiver for Visor Link. A tiny HTTP server on one port (8765 by default), started by
 * DeckNoteService. Plain framework sockets, no library. Routes (NoteHttp): POST /pair, POST /note, GET /ping,.
 *
 * Rules, in the order they run: only private LAN addresses (403), at most 10 requests a second per sender (429), a
 * readable request head (400), a known route (404, 405), the token for /note and /ping (401), a body of at most 8 KB
 * (411, 413). Tokens and pairing codes are never logged, never written to a lab entry and never put in an answer except
 * the one token a good /pair hands back. It is plain HTTP: anyone on the same network can watch the traffic.
 * Docs: docs/notifications.md.
 *
 * Without the INTERNET permission (a build with VISOR_NET off) opening the socket fails with a SecurityException or a
 * SocketException: that is caught, the status says so, and nothing else is affected.
 */
final class NoteServer {
    private static final int READ_TIMEOUT_MS = 2500;

    private final Context ctx;
    private final NoteHub hub;
    private final int port;
    private final NoteLink.RateLimit rate = new NoteLink.RateLimit();
    private final NoteNet.Announce announce;
    private ServerSocket ss;
    private Thread acceptor;
    private ThreadPoolExecutor pool;
    private volatile boolean run;
    /** 2.29: start() has finished (it ran or it failed). failed: the socket could not be opened. */
    private volatile boolean done, failed;

    NoteServer(Context c, NoteHub hub, int port) {
        this.ctx = c.getApplicationContext();
        this.hub = hub;
        this.port = port;
        this.announce = new NoteNet.Announce(ctx);
    }

    int port() { return port; }

    boolean running() { return run; }

    boolean starting() { return !done; }

    boolean failed() { return failed; }

    void start() {
        try {
            ss = new ServerSocket(port);
        } catch (SecurityException e) {
            hub.linkStatus = "NO INTERNET PERMISSION IN THIS BUILD";
            LinkLog.get(ctx).add(LinkLogFmt.K_START, "RECEIVER COULD NOT START: NO INTERNET PERMISSION IN THIS BUILD");
            failed = true;
            done = true;
            return;
        } catch (Throwable e) {
            hub.linkStatus = "PORT " + port + " IS BUSY OR BLOCKED";
            LinkLog.get(ctx).add(LinkLogFmt.K_START, "RECEIVER COULD NOT START: PORT " + port + " IS BUSY OR BLOCKED (" + e.getClass().getSimpleName() + ")");
            failed = true;
            done = true;
            return;
        }
        run = true;
        // 2.29: four threads that start at once and leave when idle. With 2 threads and a queue, two stalled sockets (a phone
        // that connects and sends nothing holds a thread for READ_TIMEOUT_MS) made the next real note wait behind them.
        pool = new ThreadPoolExecutor(4, 4, 10, TimeUnit.SECONDS, new ArrayBlockingQueue<Runnable>(8), r -> {
            Thread t = new Thread(r, "deck-link");
            t.setDaemon(true);
            return t;
        });
        pool.allowCoreThreadTimeOut(true);
        acceptor = new Thread(this::acceptLoop, "deck-link-accept");
        acceptor.setDaemon(true);
        acceptor.start();
        hub.linkStatus = "LISTENING ON PORT " + port;
        LinkLog.get(ctx).add(LinkLogFmt.K_START, "RECEIVER LISTENING ON PORT " + port + "  ADDRESS " + LinkLogFmt.safePeer(NoteNet.address(ctx)));
        announce.start(port);
        PointerDoor pointer = PointerDoors.get();   // 2.62: the on-screen keyboard setting, if a crash left it changed
        if (pointer != null) pointer.recover(ctx);
        done = true;
    }

    /** 2.29: the network changed. Announce the service again (stop, wait a moment so the old name is gone, start). */
    void reannounce() {
        if (!run) return;
        announce.stop();
        hub.h.postDelayed(() -> { if (run) announce.start(port); }, LinkKeepPlan.REANNOUNCE_DELAY_MS);
    }

    /** 2.29: true while the accept thread runs and the socket is open. */
    boolean alive() {
        Thread t = acceptor;
        ServerSocket s = ss;
        return run && t != null && t.isAlive() && s != null && !s.isClosed();
    }

    /** 2.29: connects to our own port from this box, the way the watchdog proves the accept loop answers. Call off the main thread. */
    boolean selfCheck() {
        try (Socket x = new Socket()) {
            x.connect(new java.net.InetSocketAddress(InetAddress.getLoopbackAddress(), port), 800);
            x.setSoTimeout(800);
            x.getInputStream().read();   // the receiver answers 403 to a local sender and closes
            return true;
        } catch (java.net.SocketTimeoutException e) {
            return false;
        } catch (Throwable t) {
            return t instanceof java.net.SocketException && !(t instanceof java.net.ConnectException);
        }
    }

    void stop() {
        if (run) LinkLog.get(ctx).add(LinkLogFmt.K_STOP, "RECEIVER STOPPED ON PORT " + port);
        run = false;
        MusicDoor music = MusicDoors.get();
        if (music != null) music.stop();
        PointerDoor pointer = PointerDoors.get();
        if (pointer != null) pointer.stop();
        PhoneKnockDoor knock = PhoneKnockDoor.get();
        if (knock != null) knock.stop();
        try { announce.stop(); } catch (Throwable ignored) {}
        try { if (ss != null) ss.close(); } catch (Throwable ignored) {}
        ss = null;
        ThreadPoolExecutor p = pool;
        pool = null;
        if (p != null) p.shutdownNow();
    }

    private void acceptLoop() {
        ServerSocket s = ss;
        while (run && s != null) {
            try {
                final Socket c = s.accept();
                final long arrival = SystemClock.elapsedRealtime();   // 2.29: the clock of the LATENCY line starts here
                try {
                    pool.execute(() -> handle(c, arrival));
                } catch (RejectedExecutionException busy) {
                    closeQuietly(c);
                    LinkLog.get(ctx).request("REQUEST DROPPED: ALL HANDLER THREADS ARE BUSY");
                }
            } catch (Throwable t) {
                if (!run) return;
                try { Thread.sleep(200); } catch (InterruptedException ie) { return; }
            }
        }
    }

    private static void closeQuietly(Socket c) { try { c.close(); } catch (Throwable ignored) {} }

    /** What the LINK LOG needs to know about one request. */
    private static final class Req {
        String method = "?", path = "?", peer = "?";
        boolean local;
        int status;
        /** 2.54: phone music answered it, or keeps the socket. Neither is listed: they come every few seconds. */
        boolean quiet, kept;
    }

    /** Passes the bytes on and remembers the status code of the answer ("HTTP/1.1 200 OK"). */
    private static final class StatusOut extends FilterOutputStream {
        private final Req q;
        StatusOut(OutputStream o, Req q) { super(o); this.q = q; }
        @Override public void write(byte[] b, int off, int len) throws IOException {
            if (q.status == 0 && len >= 12 && b[off] == 'H') {
                int v = 0;
                for (int i = 9; i < 12; i++) { int d = b[off + i] - '0'; if (d < 0 || d > 9) { v = 0; break; } v = v * 10 + d; }
                q.status = v;
            }
            out.write(b, off, len);
        }
        @Override public void write(int b) throws IOException { out.write(b); }
    }

    private static volatile long lastReqAt = -1;

    /** 2.29: the time since the last real request, for the LINK LOG screen. */
    static String lastRequestText() {
        long t = lastReqAt;
        return t < 0 ? "NO REQUEST SINCE THIS START" : LinkLogFmt.since(SystemClock.elapsedRealtime() - t) + " AGO";
    }

    /** 2.29: one request, timed and written to the LINK LOG. The check the receiver makes on itself (from 127.0.0.1) is not listed. */
    private void handle(Socket c, long arrival) {
        Req q = new Req();
        long t0 = SystemClock.elapsedRealtime();
        long since = -1;
        try {
            serve(c, q, arrival);
        } finally {
            if (!q.kept) closeQuietly(c);
            if (!q.local) {
                if (q.quiet && (q.kept || q.status == 200 || q.status == 202)) return;
                synchronized (NoteServer.class) {
                    since = lastReqAt < 0 ? -1 : arrival - lastReqAt;
                    lastReqAt = arrival;
                }
                if (LinkLogFmt.quietPoll(q.method, q.path, q.status)) return;   // 2.48: reply polls would push useful lines out
                String line = LinkLogFmt.req(q.method, q.path, q.peer, since, SystemClock.elapsedRealtime() - t0, q.status);
                LinkLog.get(ctx).request(line + (LinkLogFmt.afterQuiet(since) ? "  (THE FIRST AFTER A QUIET TIME)" : ""));
            }
        }
    }

    private void serve(Socket c, Req q, long arrival) {
        try {
            c.setSoTimeout(READ_TIMEOUT_MS);
            InetAddress peer = c.getInetAddress();
            q.local = peer != null && peer.isLoopbackAddress();
            if (peer != null) q.peer = peer.getHostAddress();
            OutputStream out = new StatusOut(c.getOutputStream(), q);
            if (peer == null || !NoteLink.privateAddress(peer.getAddress())) { send(out, 403, err("not on the home network")); return; }
            if (!rate.allow(peer.getHostAddress(), SystemClock.elapsedRealtime())) { send(out, 429, err("too many requests")); return; }
            InputStream in = new BufferedInputStream(c.getInputStream(), 2048);
            String headText = readHead(in);
            NoteHttp.Head head = NoteHttp.parseHead(headText);
            if (head == null) { send(out, 400, err("bad request")); return; }
            q.method = head.method;
            q.path = head.path.startsWith("/adb/pair/") ? "/adb/pair/*" : head.path;   // the request id stays out of the LINK LOG
            StepDoor steps = StepDoor.get();   // 2.65 TV STEPS; the public build has no such door
            if (steps != null && steps.takes(head.path)) {
                q.quiet = head.method.equals("GET");   // the phone asks every second while a step runs
                q.path = steps.logPath(head.path);
                handleSteps(steps, out, c, head);
                return;
            }
            UploadDoor door = UploadDoors.get();   // 2.50 a whole zip from the phone; the public build has no such door
            if (door != null && door.takes(head.path)) { handleUpload(door, c, in, out, head); return; }
            PhoneAdbDoor adb = PhoneAdbDoors.get();   // 2.53 one tap for the phone's ADB terminal; the public build has no such door
            if (adb != null && adb.takes(head.path)) { handleAdb(adb, c, in, out, head); return; }
            PhoneAdbDoor spot = PhoneAdbDoors.spot();   // 2.55 Spotify sign in; the public build has no such door
            if (spot != null && spot.takes(head.path)) {
                q.quiet = head.method.equals("GET");   // the phone polls while the card is up
                if (head.path.lastIndexOf('/') > 8) q.path = head.path.substring(0, head.path.lastIndexOf('/')) + "/*";   // the request id stays out of the LINK LOG
                handleAdb(spot, c, in, out, head);
                return;
            }
            PointerDoor pointer = PointerDoors.get();   // 2.62 mouse and keyboard; the public build has no such door
            if (pointer != null && pointer.takes(head.path)) {
                PairBook.Device d = auth(head, c);
                if (d == null) { send(out, 401, err("unpaired")); return; }
                int bad = NoteHttp.bodyStatus(head.contentLength, 256);
                if (bad != 0) { send(out, bad, err(bad == 413 ? "body too big" : "length required")); return; }
                String body = readBody(in, (int) head.contentLength);
                if (body == null) { send(out, 400, err("short body")); return; }
                PackRoutes.Reply r = pointer.take(ctx, head.method, head.path, body, peer, d.id, d.name, head.header("X-Visor-Token"));
                send(out, r.status, r.json);
                q.quiet = r.status == 202;   // the phone asks every second while the card is up
                return;
            }
            PlayDoor play = PlayDoors.get();   // 2.63 play on TV; the public build has no such door
            if (play != null && play.takes(head.path)) { q.quiet = head.method.equals("GET"); handlePlay(play, c, in, out, head); return; }
            MusicDoor music = MusicDoors.get();   // 2.54 phone music; the public build has no such door
            if (music != null && music.takes(head.path)) {
                PairBook.Device d = auth(head, c);
                if (d == null) { send(out, 401, err("unpaired")); return; }
                q.quiet = true;
                PackRoutes.Reply r = music.take(ctx, head, in, c, out, d.id, d.name);
                if (r == null) q.kept = true;
                else send(out, r.status, r.json);
                return;
            }
            if (PackSlots.isPacksPath(head.path)) { handlePacks(c, in, out, head); return; }   // 2.26 packs, docs/packs-protocol.md
            NoteHttp.Route r = NoteHttp.route(head.method, head.path);
            if (r.route == NoteHttp.R_NONE) { send(out, r.status, err("no such route")); return; }
            String device = null, deviceId = "";
            if (r.route != NoteHttp.R_PAIR) {
                PairBook.Device d = auth(head, c);
                if (d == null) { send(out, 401, err("unpaired")); return; }
                device = d.name;
                deviceId = d.id;
            }
            if (r.route == NoteHttp.R_PING) { send(out, 200, "{\"ok\":true,\"name\":\"Deck\"" + waiting(deviceId) + "}"); return; }
            if (r.route == NoteHttp.R_REPLIES) {
                String waits = hub.outbox.json(deviceId, System.currentTimeMillis());
                PhoneKnockDoor knock = PhoneKnockDoor.get();   // 2.57: a phone that says asks=1 also gets what the TV asks of it
                if (knock != null && knock.asks(deviceId, "asks=1".equals(head.query))) waits = waits.substring(0, waits.length() - 1) + ",\"asks\":[\"spotify\"]}";
                send(out, 200, waits);
                return;
            }
            int bs = NoteHttp.bodyStatus(head.contentLength);
            if (bs != 0) { send(out, bs, err(bs == 413 ? "body too big" : "length required")); return; }
            String body = readBody(in, (int) head.contentLength);
            if (body == null) { send(out, 400, err("short body")); return; }
            if (r.route == NoteHttp.R_NOTE) {
                NoteJson.NoteResult nr = NoteJson.parseNote(body, System.currentTimeMillis());
                if (nr.err != NoteJson.OK) { send(out, nr.err == NoteJson.TOO_BIG ? 413 : 400, err("bad note")); return; }
                nr.note.deviceId = deviceId;
                hub.submit(nr.note, labFor(nr.note, device), arrival);
                send(out, 200, "{\"ok\":true" + waiting(deviceId) + "}");
            } else if (r.route == NoteHttp.R_REPLY_ACK) {
                NoteJson.AckResult ar = NoteJson.parseAck(body);
                if (ar.err != NoteJson.OK) { send(out, 400, err("bad ack")); return; }
                hub.replyAck(deviceId, ar.id, ar.ok, ar.tap);
                send(out, 200, "{\"ok\":true}");
            } else {
                NoteJson.PairResult pr = NoteJson.parsePair(body);
                if (pr.err != NoteJson.OK) { send(out, pr.err == NoteJson.TOO_BIG ? 413 : 400, err("bad pair request")); return; }
                PairBook.Result res = hub.pairTry(pr.code, pr.name);
                if (res.status == PairBook.OK) send(out, 200, "{\"token\":\"" + res.token + "\",\"id\":\"" + res.id + "\"}");
                else send(out, res.status, err(res.status == 429 ? "too many wrong codes, the pairing window is closed" : res.status == 409 ? "too many devices" : "wrong or expired code"));
            }
        } catch (Throwable t) {
            // a bad client never hurts the service
        }
    }

    private static final int PACK_READ_TIMEOUT_MS = 8000;

    /** 2.26: /packs routes. Same token check as /note, a longer read timeout for file bodies, then PackRoutes does the work. */
    private void handlePacks(Socket c, InputStream in, OutputStream out, NoteHttp.Head head) throws IOException {
        if (auth(head, c) == null) { send(out, 401, err("unpaired")); return; }
        c.setSoTimeout(PACK_READ_TIMEOUT_MS);
        PackHost ph = PackHost.get(ctx);
        ph.refresh();
        PackRoutes.Reply r = PackRoutes.handle(ph.store, ph, head, in);
        send(out, r.status, r.json);
    }

    /** 2.50: same token check as /packs, the longer read timeout, then the door does the work. */
    private void handleUpload(UploadDoor door, Socket c, InputStream in, OutputStream out, NoteHttp.Head head) throws IOException {
        if (auth(head, c) == null) { send(out, 401, err("unpaired")); return; }
        c.setSoTimeout(PACK_READ_TIMEOUT_MS);
        PackRoutes.Reply r = door.take(ctx, head, in);
        send(out, r.status, r.json);
    }

    /** 2.53: the same token check, then the door. Its routes may wait for Deck's own adb, so a longer read timeout. */
    private void handleAdb(PhoneAdbDoor door, Socket c, InputStream in, OutputStream out, NoteHttp.Head head) throws IOException {
        PairBook.Device d = auth(head, c);
        if (d == null) { send(out, 401, err("unpaired")); return; }
        c.setSoTimeout(PACK_READ_TIMEOUT_MS);
        PackRoutes.Reply r = door.take(ctx, head, in, d.id, d.name);
        send(out, r.status, r.json);
    }

    /** 2.65: the same token check, then the door. No route takes a body. */
    private void handleSteps(StepDoor door, OutputStream out, Socket c, NoteHttp.Head head) throws IOException {
        PairBook.Device d = auth(head, c);
        if (d == null) { send(out, 401, err("unpaired")); return; }
        if (head.contentLength > 256) { send(out, 413, err("body too big")); return; }
        StepAnswer.write(out, door.take(ctx, head.method, head.path, d.id, d.name));
    }

    /** 2.63: POST and GET /play. The phone asks GET every second while a card is up, so those are not listed. */
    private void handlePlay(PlayDoor door, Socket c, InputStream in, OutputStream out, NoteHttp.Head head) throws IOException {
        PairBook.Device d = auth(head, c);
        if (d == null) { send(out, 401, err("unpaired")); return; }
        String body = "";
        if (head.method.equals("POST")) {
            int bad = NoteHttp.bodyStatus(head.contentLength, 8192);
            if (bad != 0) { send(out, bad, err(bad == 413 ? "body too big" : "length required")); return; }
            body = readBody(in, (int) head.contentLength);
            if (body == null) { send(out, 400, err("short body")); return; }
        }
        PackRoutes.Reply r = door.take(ctx, head.method, head.path, body, c.getInetAddress(), d.id, d.name);
        send(out, r.status, r.json);
    }

    /** The paired phone that sent this, or null. 2.57: its address is noted, so it can be knocked later. */
    private PairBook.Device auth(NoteHttp.Head head, Socket c) {
        PairBook.Device d = hub.auth(head.header("X-Visor-Token"));
        PhoneKnockDoor knock = d == null ? null : PhoneKnockDoor.get();
        if (knock != null) knock.heard(d.id, c.getInetAddress(), head.header("X-Visor-App"));
        return d;
    }

    /** 2.38: tells the phone that replies wait, only when some do. */
    private String waiting(String deviceId) {
        int n = hub.outbox.count(deviceId, System.currentTimeMillis());
        return n > 0 ? ",\"replies\":" + n : "";
    }

    private static String err(String m) { return "{\"error\":\"" + m + "\"}"; }

    private static void send(OutputStream out, int status, String json) throws IOException {
        out.write(NoteHttp.response(status, json).getBytes(StandardCharsets.UTF_8));
        out.flush();
    }

    /** Reads up to the blank line, at most NoteHttp.HEAD_MAX characters. Returns what was read (the head text without the final blank line). */
    private static String readHead(InputStream in) throws IOException {
        ByteArrayOutputStream b = new ByteArrayOutputStream(512);
        int m = 0;
        while (b.size() <= NoteHttp.HEAD_MAX + 4) {
            int x = in.read();
            if (x < 0) break;
            b.write(x);
            // \r\n\r\n
            if ((m == 0 || m == 2) && x == '\r') m++;
            else if ((m == 1 || m == 3) && x == '\n') m++;
            else m = x == '\r' ? 1 : 0;
            if (m == 4) {
                byte[] a = b.toByteArray();
                return new String(a, 0, a.length - 4, StandardCharsets.ISO_8859_1);
            }
        }
        return null;
    }

    private static String readBody(InputStream in, int len) throws IOException {
        byte[] buf = new byte[len];
        int n = 0;
        while (n < len) {
            int r = in.read(buf, n, len - n);
            if (r < 0) return null;
            n += r;
        }
        return new String(buf, StandardCharsets.UTF_8);
    }

    private static String labFor(NoteModel.Note n, String device) {
        return "SOURCE  PHONE (" + (device == null ? "" : device) + ")\nPACKAGE  " + n.pkg + "\nAPP  " + n.app + "\nTITLE  " + NoteModel.clean(n.sender, 120)
                + "\nTEXT  " + NoteModel.clean(n.text, 200) + "\nCONVERSATION  " + NoteModel.clean(n.conv, 120)
                + "\nFLAGS  dm=" + n.dm + " mention=" + n.mention + " persistent=" + n.persistent + "  (SET BY THE PHONE)";
    }
}
