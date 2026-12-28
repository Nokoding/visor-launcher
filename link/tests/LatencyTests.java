package com.nokoding.visorlink;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * JVM tests for Visor Link 1.2: the navigation state, the reduce motion decision, the send lanes (notes before packs), the
 * address cache, the latency stats, the warm connection client and the send flow. Run by link/tools/test.sh.
 */
public final class LatencyTests {
    private static int pass;
    private static int fail;

    private static void check(boolean ok, String what) {
        if (ok) pass++; else { fail++; System.out.println("  FAIL: " + what); }
    }

    private static void section(String s) { System.out.println("[" + s + "]"); }

    private static final String PAIR = "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad";

    public static void main(String[] args) throws Exception {
        nav();
        motion();
        lanes();
        stats();
        addressCache();
        warmHttp();
        sendFlow();
        System.out.println(pass + " passed, " + fail + " failed (1.2 latency, navigation and motion tests)");
        if (fail > 0) System.exit(1);
    }

    // ------------------------------------------------------------------ navigation

    private static void nav() {
        section("navigation");
        NavState n = new NavState();
        check(n.atRoot() && n.top() == null && n.back() == NavState.EXIT, "Back on the home screen leaves the app");
        check(n.push("advanced") && !n.push("advanced") && !n.push("") && !n.push(null) && !n.push("a,b"), "bad and repeated screens are refused");
        check(n.push("packs") && n.push("edit") && n.depth() == 3 && "edit".equals(n.top()), "a stack of details");
        check(n.push("a") && n.push("b") && !n.push("c") && n.depth() == NavState.MAX_DEPTH, "the stack stops at MAX_DEPTH");
        check(n.back() == NavState.POPPED && "a".equals(n.top()) && "a".equals(n.pop()), "Back goes up one level");
        n.toRoot();
        check(n.atRoot() && n.pop() == null, "back home");
    }

    private static void motion() {
        section("animation gating (reduce motion)");
        check(Motion.enabled(1f, true, true), "scale 1, switch on: animate");
        check(!Motion.enabled(0f, true, true), "system animator scale 0: no animation");
        check(!Motion.enabled(1f, false, true), "the Settings switch off: no animation");
        check(!Motion.enabled(1f, true, false), "the system says animators are off (battery saver): no animation");
        check(!Motion.enabled(Float.NaN, true, true) && !Motion.enabled(-1f, true, true) && !Motion.enabled(Float.POSITIVE_INFINITY, true, true), "a bad scale counts as off");
        check(Motion.enabled(0.5f, true, true) && Motion.enabled(10f, true, true), "scale 0.5 and 10 still animate");
        check(Motion.duration(Motion.TAB_MS, 1f, true) == Motion.TAB_MS, "a normal duration is kept");
        check(Motion.duration(900, 1f, true) == Motion.MAX_MS, "a long duration is cut to 300 ms");
        check(Motion.duration(200, 0f, true) == 0 && Motion.duration(200, 1f, false) == 0 && Motion.duration(0, 1f, true) == 0, "off means zero");
        check(Motion.duration(200, 5f, true) * 5 <= Motion.MAX_MS, "with a 5x system scale the real time stays under 300 ms");
        check(Motion.duration(200, 2f, true) * 2 <= Motion.MAX_MS && Motion.duration(200, 2f, true) == 150, "with a 2x scale 200 becomes 150");
        check(Motion.duration(200, 0.5f, true) == 200, "a faster system scale keeps the number");
        long[] all = {Motion.TAB_MS, Motion.CARD_MS, Motion.PRESS_MS, Motion.FLASH_MS, Motion.CHIP_MS, Motion.DETAIL_MS, Motion.SPLASH_MS};
        boolean under = true;
        for (long d : all) if (d <= 0 || d >= 300) under = false;
        check(under, "every animation in the list is under 300 ms");
        check(Motion.stagger(0, true) == 0 && Motion.stagger(1, true) == Motion.STAGGER_MS && Motion.stagger(3, true) == 3 * Motion.STAGGER_MS, "cards stagger by a fixed step");
        check(Motion.stagger(50, true) == Motion.STAGGER_MAX_MS, "the stagger is capped");
        check(Motion.stagger(3, false) == 0, "no stagger when animations are off");
        check(Motion.finishesBy(2, Motion.CARD_MS, 1f, false) == 0, "off: everything is instant");
    }

    // ------------------------------------------------------------------ send lanes

    private static void lanes() throws Exception {
        section("send lanes: notes before packs");
        RateWindow w = new RateWindow(8, 1100);
        long t = 1000;
        boolean allNow = true;
        for (int i = 0; i < 8; i++) if (w.packStart(t) != 0) allNow = false;
        check(allNow, "8 pack starts go at once");
        check(w.packStart(t) == 1100, "the 9th waits for the first to leave the window");
        check(w.packStart(t) == 1100, "so does the 10th (the window then holds 8 again)");
        check(w.packStart(t + 1100) == 0, "after the wait the budget is back (the first 8 have left the window)");

        RateWindow n = new RateWindow(8, 1100);
        for (int i = 0; i < 7; i++) n.packStart(0);
        n.noteStart(10);
        check(n.inWindow(10) == 8, "a note start counts in the window");
        check(n.packStart(20) == 1080, "the next pack start waits for the note it made room for");
        RateWindow m = new RateWindow(8, 1100);
        for (int i = 0; i < 7; i++) m.packStart(0);
        check(m.packStart(20) == 0, "without the note that pack start would not have waited");

        RateWindow full = new RateWindow(8, 1100);
        for (int i = 0; i < 8; i++) full.packStart(0);
        long a = System.nanoTime();
        for (int i = 0; i < 2000; i++) full.noteStart(5);
        long ms = (System.nanoTime() - a) / 1000000L;
        check(ms < 200, "a note start never waits, even with a full window and 2000 notes (" + ms + " ms)");
        check(new RateWindow(0, 1100).packStart(5) == 0 && new RateWindow(-3, 1100).packStart(5) == 0, "perWindow 0 or less switches pack waiting off");

        // The real thing, with the pack client's shared window and a real sleeping pack thread.
        PackClient.perWindow = 1;
        PackClient.pace();
        Thread packThread = new Thread(new Runnable() {
            @Override public void run() { PackClient.pace(); }
        });
        long before = System.nanoTime();
        packThread.start();
        Thread.sleep(150); // the pack thread is now asleep in pace(), holding no lock
        long s = System.nanoTime();
        PackClient.noteStarted();
        long noteMs = (System.nanoTime() - s) / 1000000L;
        check(noteMs < 100, "a note is not held up while a pack thread sleeps in pace() (" + noteMs + " ms)");
        packThread.join();
        long packMs = (System.nanoTime() - before) / 1000000L;
        check(packMs >= PackClient.WINDOW_MS - 100, "the pack thread still waited its turn (" + packMs + " ms)");
        PackClient.perWindow = 0;
    }

    // ------------------------------------------------------------------ latency stats

    private static void stats() {
        section("latency stats");
        LatencyStats s = new LatencyStats();
        check(s.count() == 0 && s.avgMs() == -1 && s.bestMs() == -1 && s.worstMs() == -1 && s.last().isEmpty(), "empty at the start");
        check(s.summary().startsWith("NO SENDS") && s.strip().isEmpty(), "words for the empty state");
        check("PING NOT RUN YET".equals(s.pingLine()) && s.pingMs() == -1 && !s.pingFailed(), "no ping yet");
        s.add(40, true, false);
        s.add(60, true, false);
        s.add(200, true, true);
        s.add(5000, false, true);
        check(s.count() == 4 && s.okCount() == 3, "four recorded, three answered");
        check(s.avgMs() == 100 && s.bestMs() == 40 && s.worstMs() == 200, "average, best and worst count only the answered sends");
        check("X  200R  60  40".equals(s.strip()), "the strip shows newest first, X for a failure, R for a retry: " + s.strip());
        check(s.summary().contains("AVG 100 MS") && s.summary().contains("BEST 40") && s.summary().contains("WORST 200") && s.summary().contains("FAST"), "the summary line: " + s.summary());
        for (int i = 0; i < 20; i++) s.add(10 + i, true, false);
        check(s.count() == LatencyStats.KEEP && s.last().size() == 10, "only the last 10 are kept");
        check(s.last().get(0).ms == 29 && s.last().get(9).ms == 20, "newest first");
        check(s.totalSends() == 24, "the total keeps counting");
        LatencyStats f = new LatencyStats();
        f.add(2000, false, false);
        check(f.summary().contains("FAILED") && f.avgMs() == -1, "all failed gives a plain words");
        check("FAST".equals(LatencyStats.grade(150)) && "OK".equals(LatencyStats.grade(151)) && "OK".equals(LatencyStats.grade(500)) && "SLOW".equals(LatencyStats.grade(501)) && "NONE".equals(LatencyStats.grade(-1)), "grades");
        check("38 MS".equals(LatencyStats.time(38)) && "999 MS".equals(LatencyStats.time(999)) && "1.2 S".equals(LatencyStats.time(1234)) && "NONE".equals(LatencyStats.time(-5)), "time text");
        LatencyStats neg = new LatencyStats();
        neg.add(-5, true, false);
        check(neg.bestMs() == 0, "a negative time is clamped to zero");
        s.ping(7, 3, true, 1000);
        check(s.pingMs() == 7 && s.pingConnectMs() == 3 && "PING 7 MS  (CONNECT 3 MS)".equals(s.pingLine()), "ping line with a connect time: " + s.pingLine());
        s.ping(4, -1, true, 2000);
        check(s.pingLine().contains("REUSED"), "ping on a reused connection: " + s.pingLine());
        s.ping(0, 0, false, 3000);
        check(s.pingFailed() && "PING FAILED".equals(s.pingLine()) && s.pingMs() == -1, "a failed ping");
        s.clear();
        check(s.count() == 0 && s.totalSends() == 0 && "PING NOT RUN YET".equals(s.pingLine()), "clear wipes it all");
    }

    // ------------------------------------------------------------------ address cache

    private static void addressCache() {
        section("address cache: expiry and refresh on failure");
        AddressCache c = new AddressCache();
        check(c.current() == null && !c.shouldRefresh(0), "empty at the start, nothing to refresh");
        check(c.needsFollow("192.168.1.50", 8765), "an empty cache has to follow the pairing");
        c.follow("192.168.1.50", 8765, "192.168.1.50", 1000);
        check(c.current() != null && "192.168.1.50".equals(c.current().ip) && c.current().port == 8765, "follows the pairing");
        check(!c.needsFollow("192.168.1.50", 8765), "same pairing, nothing to do");
        check(c.needsFollow("192.168.1.51", 8765) && c.needsFollow("192.168.1.50", 9000), "another host or port is a new pairing");
        check(!c.isStale() && !c.shouldRefresh(1000), "fresh: no refresh");
        check(!c.shouldRefresh(1000 + AddressCache.MAX_AGE_MS), "right at the age limit: no refresh");
        check(c.shouldRefresh(1001 + AddressCache.MAX_AGE_MS), "older than the age limit: refresh in the background");
        c.confirm(1001 + AddressCache.MAX_AGE_MS);
        check(!c.shouldRefresh(1002 + AddressCache.MAX_AGE_MS), "a good answer renews the age");
        c.failed(5000);
        check(c.isStale() && c.shouldRefresh(5000), "a failure marks it stale and asks for a refresh");
        check(c.current() != null, "a stale address is still returned, the sender never waits for a lookup");
        c.refreshStarted(5000);
        check(!c.shouldRefresh(5001) && !c.shouldRefresh(5000 + AddressCache.COOLDOWN_MS - 1), "no second refresh inside the cooldown");
        check(c.shouldRefresh(5000 + AddressCache.COOLDOWN_MS), "a refresh is allowed again after the cooldown");
        c.refreshed("192.168.1.77", 8765, 9000);
        check("192.168.1.77".equals(c.current().ip) && !c.isStale() && c.refreshCount() == 1, "a found address replaces the old one and clears the stale flag");
        check(!c.needsFollow("192.168.1.77", 8765), "the pairing stored with the new address matches the cache");
        c.networkChanged(10000);
        check(c.isStale(), "a network change marks it stale");
        c.confirm(10010);
        check(!c.isStale(), "an answer clears it");
        c.follow("onn-tv.local", 8765, null, 0);
        check(c.current() == null, "a host that could not be turned into an address leaves the cache empty");
        c.follow("onn-tv.local", 8765, "192.168.1.60", 0);
        check("192.168.1.60".equals(c.current().ip), "a typed name keeps its looked up address");
        check(new AddressCache.Addr("1.2.3.4", 5).same(new AddressCache.Addr("1.2.3.4", 5)) && !new AddressCache.Addr("1.2.3.4", 5).same(new AddressCache.Addr("1.2.3.4", 6)), "address equality");
        c.clear();
        check(c.current() == null && c.needsFollow("", 0), "clear forgets everything");
    }

    // ------------------------------------------------------------------ the warm connection client

    /** A scripted server: one thread per connection, answers every request with the given reply bytes. */
    private static final class Fake implements AutoCloseable {
        final ServerSocket ss;
        final AtomicInteger accepted = new AtomicInteger();
        final AtomicInteger requests = new AtomicInteger();
        final List<String> heads = Collections.synchronizedList(new ArrayList<String>());
        final List<String> bodies = Collections.synchronizedList(new ArrayList<String>());
        volatile String reply = "HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nContent-Length: 11\r\n\r\n{\"ok\":true}";
        /** Close the connection after this many requests on it (0 = never). */
        volatile int closeAfter;
        /** Close without answering. */
        volatile boolean silentClose;

        Fake() throws IOException {
            ss = new ServerSocket(0, 5, InetAddress.getByName("127.0.0.1"));
            Thread t = new Thread(new Runnable() {
                @Override public void run() {
                    while (!ss.isClosed()) {
                        try {
                            final Socket s = ss.accept();
                            accepted.incrementAndGet();
                            new Thread(new Runnable() { @Override public void run() { serve(s); } }).start();
                        } catch (IOException e) {
                            return;
                        }
                    }
                }
            });
            t.setDaemon(true);
            t.start();
        }

        int port() { return ss.getLocalPort(); }

        private void serve(Socket s) {
            try {
                s.setSoTimeout(5000);
                InputStream in = s.getInputStream();
                OutputStream out = s.getOutputStream();
                int served = 0;
                while (true) {
                    String head = head(in);
                    if (head == null) return;
                    int cl = 0;
                    for (String l : head.split("\r\n")) if (l.toLowerCase().startsWith("content-length:")) cl = Integer.parseInt(l.substring(15).trim());
                    byte[] b = new byte[cl];
                    int n = 0;
                    while (n < cl) { int r = in.read(b, n, cl - n); if (r < 0) return; n += r; }
                    heads.add(head);
                    bodies.add(new String(b, StandardCharsets.UTF_8));
                    requests.incrementAndGet();
                    served++;
                    if (silentClose) return;
                    out.write(reply.getBytes(StandardCharsets.ISO_8859_1));
                    out.flush();
                    if (closeAfter > 0 && served >= closeAfter) return;
                }
            } catch (IOException e) {
                // the client went away
            } finally {
                try { s.close(); } catch (IOException ignored) { /* closed */ }
            }
        }

        private static String head(InputStream in) throws IOException {
            ByteArrayOutputStream b = new ByteArrayOutputStream();
            int m = 0;
            while (true) {
                int x = in.read();
                if (x < 0) return null;
                b.write(x);
                if ((m == 0 || m == 2) && x == '\r') m++;
                else if ((m == 1 || m == 3) && x == '\n') m++;
                else m = x == '\r' ? 1 : 0;
                if (m == 4) return new String(b.toByteArray(), 0, b.size() - 4, StandardCharsets.ISO_8859_1);
            }
        }

        @Override public void close() {
            try { ss.close(); } catch (IOException ignored) { /* closed */ }
        }
    }

    private static void warmHttp() throws Exception {
        section("warm connection client");
        Fake f = new Fake();
        try {
            WarmHttp h = new WarmHttp(1000, 2000);
            WarmHttp.Reply r = h.call("POST", "127.0.0.1", f.port(), "/note", PAIR, "{\"v\":1}", Http.JSON_TYPE);
            check(r.status == 200 && r.answered() && r.connected && !r.reused && "{\"ok\":true}".equals(r.body), "a first call connects and gets the answer");
            String head = f.heads.get(0);
            check(head.startsWith("POST /note HTTP/1.1\r\n") && head.contains("Host: 127.0.0.1:" + f.port() + "\r\n") && head.contains("X-Visor-Token: " + PAIR + "\r\n")
                    && head.endsWith("Content-Length: 7") && head.contains("Content-Type: application/json") && head.contains("Connection: keep-alive"), "the request head: " + head.replace("\r\n", " | "));
            check("{\"v\":1}".equals(f.bodies.get(0)), "the body arrives whole");
            check(h.isOpen(), "the connection stays open after a keep-alive answer");
            WarmHttp.Reply r2 = h.call("POST", "127.0.0.1", f.port(), "/note", PAIR, "{\"v\":2}", Http.JSON_TYPE);
            check(r2.status == 200 && r2.reused && r2.connectMs == 0 && f.accepted.get() == 1 && f.requests.get() == 2, "the second call reuses it: one connection, two requests");
            check(r.totalMs >= 0 && r2.totalMs >= 0 && r.connectMs >= 0, "timings are filled in");
            WarmHttp.Reply g = h.call("GET", "127.0.0.1", f.port(), "/ping", PAIR, null, null);
            check(g.status == 200 && f.heads.get(2).startsWith("GET /ping HTTP/1.1") && !f.heads.get(2).contains("Content-Length"), "GET sends no body headers");
            h.close();
            check(!h.isOpen(), "close drops it");
            WarmHttp.Reply r3 = h.call("POST", "127.0.0.1", f.port(), "/note", PAIR, "{}", null);
            check(r3.status == 200 && !r3.reused && f.accepted.get() == 2, "after close the next call connects again");

            // idle too long: not reused
            h.maxIdleMs = 50;
            Thread.sleep(120);
            WarmHttp.Reply idle = h.call("POST", "127.0.0.1", f.port(), "/note", PAIR, "{}", null);
            check(idle.status == 200 && !idle.reused && f.accepted.get() == 3, "an idle connection is dropped before use, not sent on");
            h.maxIdleMs = WarmHttp.MAX_IDLE_MS;
            // another address or port: not reused
            Fake other = new Fake();
            try {
                WarmHttp.Reply moved = h.call("POST", "127.0.0.1", other.port(), "/note", PAIR, "{}", null);
                check(moved.status == 200 && !moved.reused && other.accepted.get() == 1, "a different port is a different connection");
            } finally {
                other.close();
            }
            h.close();

            // Connection: close, the way Deck 2.28 answers
            f.reply = "HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nContent-Length: 11\r\nConnection: close\r\n\r\n{\"ok\":true}";
            f.accepted.set(0);
            WarmHttp.Reply c1 = h.call("POST", "127.0.0.1", f.port(), "/note", PAIR, "{}", null);
            check(c1.status == 200 && !h.isOpen(), "Connection: close is honored, nothing is kept");
            WarmHttp.Reply c2 = h.call("POST", "127.0.0.1", f.port(), "/note", PAIR, "{}", null);
            check(c2.status == 200 && !c2.reused && f.accepted.get() == 2, "so against a TV that closes every time each call connects fresh and still works");

            // the TV closes an idle keep-alive connection by itself: the call that finds it dead says reused
            f.reply = "HTTP/1.1 200 OK\r\nContent-Length: 2\r\n\r\n{}";
            f.closeAfter = 1;
            WarmHttp.Reply k1 = h.call("POST", "127.0.0.1", f.port(), "/note", PAIR, "{}", null);
            check(k1.status == 200 && h.isOpen(), "keep-alive answer, kept open");
            Thread.sleep(100); // the server has closed its side
            WarmHttp.Reply k2 = h.call("POST", "127.0.0.1", f.port(), "/note", PAIR, "{}", null);
            check(!k2.answered() && k2.reused && k2.connected && !h.isOpen(), "a dead warm connection gives no answer, reused = true, and is dropped");
            WarmHttp.Reply k3 = h.call("POST", "127.0.0.1", f.port(), "/note", PAIR, "{}", null);
            check(k3.status == 200 && !k3.reused, "the retry on a new connection works");
            h.close();
            f.closeAfter = 0;

            // statuses and odd answers
            f.reply = "HTTP/1.1 401 Unauthorized\r\nContent-Length: 2\r\n\r\n{}";
            check(h.call("POST", "127.0.0.1", f.port(), "/note", PAIR, "{}", null).status == 401, "401");
            f.reply = "HTTP/1.1 429 Too Many Requests\r\nContent-Length: 0\r\n\r\n";
            check(h.call("POST", "127.0.0.1", f.port(), "/note", PAIR, "{}", null).status == 429, "429 with an empty body");
            f.reply = "HTTP/1.1 204 No Content\r\n\r\n";
            WarmHttp.Reply nc = h.call("POST", "127.0.0.1", f.port(), "/note", PAIR, "{}", null);
            check(nc.status == 204 && nc.body.isEmpty() && h.isOpen(), "204 has no body and keeps the connection");
            f.reply = "HTTP/1.0 200 OK\r\n\r\nhello";
            WarmHttp.Reply old = h.call("POST", "127.0.0.1", f.port(), "/note", PAIR, "{}", null);
            check(old.status == 200 && "hello".equals(old.body) && !h.isOpen(), "HTTP/1.0 with no length reads to the end and closes");
            f.reply = "HTTP/1.1 200 OK\r\nTransfer-Encoding: chunked\r\n\r\n2\r\n{}\r\n0\r\n\r\n";
            WarmHttp.Reply ch = h.call("POST", "127.0.0.1", f.port(), "/note", PAIR, "{}", null);
            check(ch.status == 200 && !h.isOpen(), "chunked: the status counts, the connection is closed");
            StringBuilder big = new StringBuilder();
            for (int i = 0; i < 6000; i++) big.append('x');
            f.reply = "HTTP/1.1 200 OK\r\nContent-Length: 6000\r\n\r\n" + big;
            WarmHttp.Reply bg = h.call("POST", "127.0.0.1", f.port(), "/note", PAIR, "{}", null);
            check(bg.status == 200 && bg.body.length() == WarmHttp.MAX_BODY && !h.isOpen(), "a big body is cut at 4 KB and the connection is not reused");
            f.reply = "garbage\r\n\r\n";
            check(!h.call("POST", "127.0.0.1", f.port(), "/note", PAIR, "{}", null).answered(), "a bad status line is no answer");
            f.reply = "HTTP/1.1 200 OK\r\nContent-Length: 11\r\n\r\n{\"ok\":true}";
            f.silentClose = true;
            WarmHttp.Reply sil = h.call("POST", "127.0.0.1", f.port(), "/note", PAIR, "{}", null);
            check(!sil.answered() && sil.connected && !sil.reused, "a TV that takes the connection and says nothing: connected, no answer");
            f.silentClose = false;

            // refused before any I/O
            int before = f.accepted.get();
            check(!h.call("POST", "127.0.0.1", f.port(), "/note", "bad\r\nX: y", "{}", null).answered(), "a header with a line break is refused");
            check(!h.call("POST", "", f.port(), "/note", PAIR, "{}", null).answered() && !h.call("POST", "127.0.0.1", 0, "/note", PAIR, "{}", null).answered()
                    && !h.call(null, "127.0.0.1", f.port(), "/note", PAIR, "{}", null).answered(), "no address, no port, no method: refused");
            check(f.accepted.get() == before, "none of those opened a connection");
        } finally {
            f.close();
        }
        int dead;
        try (ServerSocket s = new ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))) { dead = s.getLocalPort(); }
        WarmHttp.Reply none = new WarmHttp(500, 500).call("POST", "127.0.0.1", dead, "/note", PAIR, "{}", null);
        check(!none.answered() && !none.connected && !none.reused, "nobody at the address: not connected");
        // a read timeout: the server accepts and never answers
        try (ServerSocket mute = new ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))) {
            long a = System.nanoTime();
            WarmHttp.Reply slow = new WarmHttp(500, 300).call("POST", "127.0.0.1", mute.getLocalPort(), "/note", PAIR, "{}", null);
            long ms = (System.nanoTime() - a) / 1000000L;
            check(!slow.answered() && slow.connected && ms < 1500, "a silent server ends at the read timeout (" + ms + " ms)");
        }
        check(Http.TIMEOUT_MS == 2000 && WarmHttp.CONNECT_MS < Http.TIMEOUT_MS, "the connect timeout is short, so a missing TV falls through to a re-resolve quickly");
    }

    // ------------------------------------------------------------------ the send flow

    private static final class FakeNet implements SendFlow.Net {
        final List<WarmHttp.Reply> script = new ArrayList<WarmHttp.Reply>();
        final List<String> events = new ArrayList<String>();
        final List<String> targets = new ArrayList<String>();
        final FakeEnv env;
        int drops;
        long cost = 5;

        FakeNet(FakeEnv env) { this.env = env; }

        @Override public WarmHttp.Reply post(String ip, int port, String token, String json) {
            events.add("post");
            targets.add(ip + ":" + port);
            env.t += cost;
            return script.isEmpty() ? reply(-1, false, false) : script.remove(0);
        }

        @Override public void drop() { drops++; events.add("drop"); }
    }

    private static final class FakeEnv implements SendFlow.Env {
        long t = 100000;
        final List<Long> sleeps = new ArrayList<Long>();
        FakeNet net;

        @Override public long now() { return t; }

        @Override public void sleep(long ms) {
            sleeps.add(ms);
            t += ms;
            if (net != null) net.events.add("sleep");
        }
    }

    private static final class FakeResolver implements SendFlow.Resolver {
        AddressCache.Addr answer;
        int calls;
        FakeEnv env;

        @Override public AddressCache.Addr refresh(String token, long maxMs) {
            calls++;
            if (env != null) env.t += 800;
            return answer;
        }
    }

    private static WarmHttp.Reply reply(int status, boolean reused, boolean connected) {
        return new WarmHttp.Reply(status, "", reused, connected, 1, 5);
    }

    private static void sendFlow() {
        section("send flow: no waiting, retries, refresh on failure");
        // happy path
        FakeEnv env = new FakeEnv();
        FakeNet net = new FakeNet(env);
        env.net = net;
        FakeResolver res = new FakeResolver();
        res.env = env;
        AddressCache cache = new AddressCache();
        cache.follow("192.168.1.50", 8765, "192.168.1.50", env.t);
        net.script.add(reply(200, false, true));
        long t0 = env.t - 12; // the note waited 12 ms before the worker took it
        SendFlow.Result r = new SendFlow(cache, net, res, env).note(PAIR, "{}", t0);
        check(r.sent() && r.attempts == 1 && !r.retried() && r.status == 200, "a good answer is SENT after one attempt");
        check(r.ms == 12 + 5, "the time runs from the listener callback to the answer, queue wait included (" + r.ms + ")");
        check(env.sleeps.isEmpty() && net.drops == 0 && res.calls == 0, "no sleep, no drop and no lookup on the happy path");
        check("192.168.1.50:8765".equals(net.targets.get(0)), "it posts to the cached address");

        // stale warm connection: retried at once on a new connection
        net.script.add(reply(-1, true, true));
        net.script.add(reply(200, false, true));
        net.events.clear();
        r = new SendFlow(cache, net, res, env).note(PAIR, "{}", env.t);
        check(r.sent() && r.attempts == 2 && r.retried(), "a dead warm connection is retried once");
        check(env.sleeps.isEmpty() && res.calls == 0, "the retry has no wait and does not search");
        check(net.events.toString().equals("[post, drop, post]"), "the order is post, drop the old connection, post again: " + net.events);

        // connected but silent: one more try after a short wait, no lookup
        net.script.add(reply(-1, false, true));
        net.script.add(reply(200, false, true));
        r = new SendFlow(cache, net, res, env).note(PAIR, "{}", env.t);
        check(r.sent() && r.attempts == 2 && env.sleeps.size() == 1 && env.sleeps.get(0) == SendFlow.RETRY_MS && res.calls == 0, "a silent TV gets one more try after RETRY_MS");
        env.sleeps.clear();

        // 429: wait and try once more
        net.script.add(reply(429, false, true));
        net.script.add(reply(200, false, true));
        r = new SendFlow(cache, net, res, env).note(PAIR, "{}", env.t);
        check(r.sent() && r.attempts == 2 && env.sleeps.size() == 1, "429 then 200 is SENT after one short wait");
        env.sleeps.clear();
        net.script.add(reply(429, false, true));
        net.script.add(reply(429, false, true));
        r = new SendFlow(cache, net, res, env).note(PAIR, "{}", env.t);
        check("TV ERROR 429".equals(r.word) && !r.sent() && r.attempts == 2, "429 twice is TV ERROR 429, no third try");
        env.sleeps.clear();

        // 401: no retry
        net.script.add(reply(401, false, true));
        r = new SendFlow(cache, net, res, env).note(PAIR, "{}", env.t);
        check(LinkResult.UNPAIRED.equals(r.word) && r.attempts == 1 && env.sleeps.isEmpty(), "401 is UNPAIRED with no retry");
        net.script.add(reply(500, false, true));
        r = new SendFlow(cache, net, res, env).note(PAIR, "{}", env.t);
        check("TV ERROR 500".equals(r.word) && r.attempts == 1, "500 is shown, not retried");

        // nobody at the address: search once, then send to the new address
        cache = new AddressCache();
        cache.follow("192.168.1.50", 8765, "192.168.1.50", env.t);
        net.script.add(reply(-1, false, false));
        net.script.add(reply(200, false, true));
        res.answer = new AddressCache.Addr("192.168.1.77", 8765);
        net.targets.clear();
        r = new SendFlow(cache, net, res, env).note(PAIR, "{}", env.t);
        check(r.sent() && r.refreshed && r.moved != null && "192.168.1.77".equals(r.moved.ip) && res.calls == 1, "a missing TV is searched for and the note goes to the new address");
        check("[192.168.1.50:8765, 192.168.1.77:8765]".equals(net.targets.toString()), "targets: " + net.targets);
        check("192.168.1.77".equals(cache.current().ip) && !cache.isStale(), "the cache now holds the new address");
        check(env.sleeps.isEmpty(), "the search itself is the only wait");

        // nobody there, nothing found: gives up, and the cooldown stops a second search
        cache = new AddressCache();
        cache.follow("192.168.1.50", 8765, "192.168.1.50", env.t);
        res.answer = null;
        res.calls = 0;
        net.script.add(reply(-1, false, false));
        r = new SendFlow(cache, net, res, env).note(PAIR, "{}", env.t);
        check(LinkResult.TV_NOT_FOUND.equals(r.word) && res.calls == 1 && r.attempts == 1 && cache.isStale(), "nothing found gives TV NOT FOUND and marks the address stale");
        net.script.add(reply(-1, false, false));
        r = new SendFlow(cache, net, res, env).note(PAIR, "{}", env.t);
        check(LinkResult.TV_NOT_FOUND.equals(r.word) && res.calls == 1, "the next note inside the cooldown does not search again");
        check(r.ms <= 5 + 1, "and it fails fast (" + r.ms + " ms)");
        env.t += AddressCache.COOLDOWN_MS + 1;
        net.script.add(reply(-1, false, false));
        new SendFlow(cache, net, res, env).note(PAIR, "{}", env.t);
        check(res.calls == 2, "after the cooldown it searches again");

        // the search finds the same address: the TV is just slow to wake, try once more there
        cache = new AddressCache();
        cache.follow("192.168.1.50", 8765, "192.168.1.50", env.t);
        res.answer = new AddressCache.Addr("192.168.1.50", 8765);
        net.script.add(reply(-1, false, false));
        net.script.add(reply(200, false, true));
        net.targets.clear();
        r = new SendFlow(cache, net, res, env).note(PAIR, "{}", env.t);
        check(r.sent() && r.moved == null && r.refreshed && net.targets.size() == 2, "the same address found: one more try there, no move");

        // no address at all
        AddressCache empty = new AddressCache();
        net.events.clear();
        r = new SendFlow(empty, net, res, env).note(PAIR, "{}", env.t);
        check(LinkResult.TV_NOT_FOUND.equals(r.word) && r.attempts == 0 && net.events.isEmpty(), "no cached address: TV NOT FOUND without any network call");

        // a successful answer after a failure clears the stale flag
        cache = new AddressCache();
        cache.follow("192.168.1.50", 8765, "192.168.1.50", env.t);
        cache.failed(env.t);
        net.script.add(reply(200, false, true));
        new SendFlow(cache, net, res, env).note(PAIR, "{}", env.t);
        check(!cache.isStale(), "an answer clears the stale flag");
    }
}
