package com.nokoding.deck;

import static com.nokoding.deck.LogicTests.check;
import static com.nokoding.deck.LogicTests.section;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;

/** 2.29: LINK KEEP ALIVE, LINK LOG, the wake that checks itself, and the TV side latency line. Pure parts only, plus guards on the sources. */
final class Tests229 {
    private Tests229() {}

    static void run() {
        ring();
        fmt();
        store();
        gate();
        latency();
        wake();
        plan();
        Tests229A.run();
    }

    private static void ring() {
        section("2.29 link log ring");
        LinkLogRing r = new LinkLogRing(3);
        check(r.size() == 0 && r.capacity() == 3 && r.add("") == null && r.add("   ") == null && r.size() == 0, "an empty line is not stored");
        r.add("one"); r.add("two"); r.add("three");
        check(r.size() == 3 && "one".equals(r.get(0)) && "three".equals(r.get(2)), "lines are kept oldest first");
        r.add("four");
        check(r.size() == 3 && "two".equals(r.get(0)) && "four".equals(r.get(2)), "the oldest line drops when the ring is full");
        check(r.newestFirst(2).toString().equals("[four, three]") && r.newestFirst(10).size() == 3, "newestFirst honours the limit");
        check(r.get(-1) == null && r.get(3) == null, "get is safe outside the range");
        check("two\nthree\nfour\n".equals(r.toText()), "toText is oldest first with a break after each line");
        LinkLogRing b = LinkLogRing.fromText("a\n\nb\r\nc\nd\n", 3);
        check(b.size() == 3 && "b".equals(b.get(0)) && "d".equals(b.get(2)), "fromText skips empty lines and keeps the newest ones");
        check(LinkLogRing.fromText(null, 5).size() == 0 && LinkLogRing.fromText("", 5).size() == 0, "fromText is safe for nothing");
        check("a b c".equals(LinkLogRing.clean("a\nb\tc")) && "x".equals(LinkLogRing.clean("  x  ")), "clean turns breaks and tabs into one space and trims");
        check(LinkLogRing.clean("a\u2014b\u2013c").equals("a-b-c"), "clean turns long dashes into a plain hyphen");
        StringBuilder big = new StringBuilder();
        for (int i = 0; i < 500; i++) big.append('x');
        check(LinkLogRing.clean(big.toString()).length() == LinkLogRing.LINE_MAX, "a long line is cut to LINE_MAX");
        check(LinkLogRing.clean(null).isEmpty() && LinkLogRing.clean("a\u0000b").equals("a b"), "null and control characters are safe");
        LinkLogRing n = new LinkLogRing(0);
        n.add("a"); n.add("b");
        check(n.size() == 1 && "b".equals(n.get(0)), "a ring of size 0 becomes size 1");
        r.clear();
        check(r.size() == 0 && r.toText().isEmpty() && r.get(0) == null, "clear empties the ring");
    }

    private static void fmt() {
        section("2.29 link log words");
        // 2026-11-26 14:03:22 UTC = 1795701802 s
        long t = 1795701802000L;
        check("11-26 14:03:22".equals(LinkLogFmt.stamp(t, 0)), "stamp of a known UTC time: " + LinkLogFmt.stamp(t, 0));
        check("11-26 09:03:22".equals(LinkLogFmt.stamp(t, -5 * 3600000)), "the zone offset moves the clock");
        check("11-27 01:03:22".equals(LinkLogFmt.stamp(t, 11 * 3600000)), "the offset can move the date");
        check("01-01 00:00:00".equals(LinkLogFmt.stamp(1767225600000L, 0)), "new year 2026 is 01-01 00:00:00 (" + LinkLogFmt.stamp(1767225600000L, 0) + ")");
        check("02-29 12:00:00".equals(LinkLogFmt.stamp(1709208000000L, 0)), "a leap day is right (" + LinkLogFmt.stamp(1709208000000L, 0) + ")");
        check("12-31 23:59:59".equals(LinkLogFmt.stamp(1767225599000L, 0)), "the last second of 2025");
        check(LinkLogFmt.stamp(0, 0).equals("01-01 00:00:00") && LinkLogFmt.stamp(-1000, 0).equals("12-31 23:59:59"), "the epoch and one second before it");
        String l = LinkLogFmt.line(t, 0, LinkLogFmt.K_REQ, "x");
        check(l.equals("11-26 14:03:22  REQ    x"), "a line is stamp, kind padded to 5, text: [" + l + "]");
        check(LinkLogFmt.line(t, 0, LinkLogFmt.K_START, null).endsWith("START  "), "a null text is empty");
        check("NONE".equals(LinkLogFmt.since(-1)) && "0 MS".equals(LinkLogFmt.since(0)) && "850 MS".equals(LinkLogFmt.since(850)), "since: none, zero, milliseconds");
        check("1 S".equals(LinkLogFmt.since(1000)) && "59 S".equals(LinkLogFmt.since(59999)), "since: seconds");
        check("1 MIN".equals(LinkLogFmt.since(60000)) && "4 MIN 20 S".equals(LinkLogFmt.since(260000)), "since: minutes");
        check("3 H 02 MIN".equals(LinkLogFmt.since(3 * 3600000L + 2 * 60000L)) && "23 H 59 MIN".equals(LinkLogFmt.since(86400000L - 1)), "since: hours");
        check("2 D 4 H".equals(LinkLogFmt.since(2 * 86400000L + 4 * 3600000L)), "since: days");
        check("/note".equals(LinkLogFmt.safePath("/note")) && "/packs/ab-1_2.zip".equals(LinkLogFmt.safePath("/packs/ab-1_2.zip")), "a normal path is kept");
        check("/n?te?x".equals(LinkLogFmt.safePath("/n te\nx")) && "?".equals(LinkLogFmt.safePath("")) && "?".equals(LinkLogFmt.safePath(null)), "odd characters in a path become a question mark");
        check(LinkLogFmt.safePath("/" + "a".repeat(100)).length() == 40, "a path is cut to 40 characters");
        check("192.168.1.20".equals(LinkLogFmt.safePeer("192.168.1.20")), "an IPv4 peer is kept");
        check("fe80::1%1".equals(LinkLogFmt.safePeer("fe80::1%1")) && "?".equals(LinkLogFmt.safePeer(null)), "an IPv6 peer is kept");
        check("1.2.3.4??".equals(LinkLogFmt.safePeer("1.2.3.4 x")), "a peer with a space and a letter outside hex is filtered");
        String q = LinkLogFmt.req("POST", "/note", "192.168.1.20", 125000, 14, 200);
        check(q.equals("POST /note  FROM 192.168.1.20  STATUS 200  TOOK 14 MS  SINCE LAST 2 MIN 5 S"), "a request line: " + q);
        check(LinkLogFmt.req("GET", "/ping", "10.0.0.2", -1, 3, 401).endsWith("SINCE LAST NONE (FIRST SINCE START)"), "the first request says so");
        check(LinkLogFmt.req(null, null, null, 0, 0, 0).startsWith("? ? "), "a request line with nothing known is safe");
        check(LinkLogFmt.afterQuiet(LinkLogFmt.QUIET_MS) && !LinkLogFmt.afterQuiet(LinkLogFmt.QUIET_MS - 1) && !LinkLogFmt.afterQuiet(-1), "a quiet time of 10 minutes is marked");
        String p = LinkLogFmt.power(0, 0, 0, 1, 0, 1, 10, 0, 3600000L);
        check(p.equals("DOZE OFF  LIGHT DOZE OFF  BATTERY SAVER OFF  LOW POWER STANDBY ON (VISOR EXEMPT NO)  BATTERY OPTIMIZATION OFF FOR VISOR YES  BUCKET ACTIVE  SCREEN OFF  CPU DEEP SLEEP 1 H 00 MIN"), "a power line: " + p);
        check(LinkLogFmt.power(-1, -1, -1, -1, -1, -1, -1, 1, -1).equals("DOZE ?  LIGHT DOZE ?  BATTERY SAVER ?  LOW POWER STANDBY ? (VISOR EXEMPT ?)  BATTERY OPTIMIZATION OFF FOR VISOR ?  BUCKET ?  SCREEN ON"), "unknown values show a question mark");
        check("ACTIVE".equals(LinkLogFmt.bucket(10)) && "WORKING SET".equals(LinkLogFmt.bucket(20)) && "FREQUENT".equals(LinkLogFmt.bucket(30)) && "RARE".equals(LinkLogFmt.bucket(40)) && "RESTRICTED".equals(LinkLogFmt.bucket(45)) && "EXEMPTED".equals(LinkLogFmt.bucket(5)) && "CODE 77".equals(LinkLogFmt.bucket(77)), "bucket names");
        boolean reasons = true;
        for (int i = 0; i <= 16; i++) reasons &= !LinkLogFmt.exitReason(i).startsWith("CODE");
        check(reasons && "FROZEN AND KILLED (FREEZER)".equals(LinkLogFmt.exitReason(14)) && "LOW MEMORY".equals(LinkLogFmt.exitReason(3)) && "CODE 99".equals(LinkLogFmt.exitReason(99)), "every exit reason code up to 16 has a name");
        check("FOREGROUND SERVICE".equals(LinkLogFmt.importance(125)) && "CACHED".equals(LinkLogFmt.importance(400)) && "?".equals(LinkLogFmt.importance(0)) && "EMPTY".equals(LinkLogFmt.importance(500)), "importance names");
        String x = LinkLogFmt.exitLine(3, 400, t, 0, "kill\nbecause of memory");
        check(x.equals("PREVIOUS PROCESS ENDED 11-26 14:03:22: LOW MEMORY, IT WAS CACHED, KILL BECAUSE OF MEMORY"), "an exit line: " + x);
        check(LinkLogFmt.exitLine(14, 0, t, 0, null).endsWith("FROZEN AND KILLED (FREEZER), IT WAS ?"), "an exit line without a description");
        check("INTERACTIVE, DISPLAY ON".equals(LinkLogFmt.screen(true, 2)) && "NOT INTERACTIVE, DISPLAY OFF".equals(LinkLogFmt.screen(false, 1)) && "DISPLAY UNKNOWN".equals(LinkLogFmt.screen(true, 0).substring(13)), "screen text");
        // no line made here has a long dash or a line break, whatever goes in
        String nasty = "a\u2014b\n\rc";
        check(LinkLogRing.clean(LinkLogFmt.req("P\u2014", "/n\u2014", nasty, 5, 5, 200)).indexOf('\u2014') < 0, "a request line never holds a long dash");
    }

    private static void store() {
        section("2.29 link log file");
        try {
            File dir = Files.createTempDirectory("linklog229").toFile();
            File f = new File(dir, "sub/linklog.txt");
            LinkLogStore s = new LinkLogStore(f, 5);
            check(s.size() == 0 && s.errors() == 0, "a new store is empty");
            for (int i = 1; i <= 3; i++) s.append("line " + i);
            check(s.size() == 3 && f.isFile(), "lines are saved to the file, the folder is made");
            LinkLogStore again = new LinkLogStore(f, 5);
            check(again.size() == 3 && again.newestFirst(5).get(0).equals("line 3"), "a new store (a restart) reads the lines back");
            for (int i = 4; i <= 12; i++) again.append("line " + i);
            check(again.size() == 5 && again.newestFirst(10).get(0).equals("line 12") && again.newestFirst(10).get(4).equals("line 8"), "the store keeps the newest 5");
            long lines = Files.readAllLines(f.toPath()).size();
            check(lines <= 10 && lines >= 5, "the file never grows past 2 x max lines (" + lines + ")");
            LinkLogStore third = new LinkLogStore(f, 5);
            check(third.size() == 5 && third.newestFirst(1).get(0).equals("line 12"), "after compaction a restart still reads the newest lines");
            third.append("a\nb");
            check(Files.readAllLines(f.toPath()).stream().noneMatch(x -> x.isEmpty()) && third.newestFirst(1).get(0).equals("a b"), "a line break inside a line never reaches the file");
            third.clear();
            check(third.size() == 0 && !f.exists(), "clear empties the ring and deletes the file");
            LinkLogStore fourth = new LinkLogStore(f, 5);
            check(fourth.size() == 0, "after clear a restart starts empty");
            // a file with junk and long lines
            Files.write(f.toPath(), ("ok\n\n\u0000\u0001bad\n" + "x".repeat(900) + "\n").getBytes(StandardCharsets.UTF_8));
            LinkLogStore junk = new LinkLogStore(f, 5);
            ArrayList<String> got = junk.newestFirst(10);
            check(got.size() == 3 && got.get(0).length() == LinkLogRing.LINE_MAX && got.get(1).equals("bad") && got.get(2).equals("ok"), "a damaged file is cleaned on load");
            // a store without a file (the folder cannot be used)
            LinkLogStore none = new LinkLogStore(null, 3);
            none.append("a"); none.append("b");
            check(none.size() == 2 && none.errors() == 0, "a store without a file still keeps the lines in memory");
            // a path that cannot be written: the file is a directory
            File bad = new File(dir, "isdir");
            bad.mkdirs();
            LinkLogStore broken = new LinkLogStore(bad, 3);
            broken.append("a");
            check(broken.size() == 1 && broken.errors() > 0, "a write error is counted and the line stays in memory");
            // big file: only the tail is read
            File big = new File(dir, "big.txt");
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < 20000; i++) sb.append("line number ").append(i).append(" with some padding text to make it longer\n");
            Files.write(big.toPath(), sb.toString().getBytes(StandardCharsets.UTF_8));
            LinkLogStore bigS = new LinkLogStore(big, 10);
            check(bigS.size() == 10 && bigS.newestFirst(1).get(0).startsWith("line number 19999"), "a very big file reads only its tail");
        } catch (Exception e) {
            check(false, "the file tests ran: " + e);
        }
    }

    private static void gate() {
        section("2.29 link log flood gate");
        LinkLogGate g = new LinkLogGate();
        int ok = 0;
        for (int i = 0; i < 50; i++) if (g.allow(1000 + i)) ok++;
        check(ok == LinkLogGate.LIMIT && g.takeDropped() == 30 && g.takeDropped() == 0, "20 lines pass in a window, 30 are counted, the count resets");
        check(g.allow(1000 + LinkLogGate.WINDOW_MS) && g.allow(1000 + LinkLogGate.WINDOW_MS + 1), "a new window lets lines through again");
        LinkLogGate h = new LinkLogGate();
        check(h.allow(5) && h.takeDropped() == 0, "a quiet gate drops nothing");
        LinkLogGate b = new LinkLogGate();
        for (int i = 0; i < 25; i++) b.allow(100_000);
        check(b.allow(50_000) && b.takeDropped() == 5, "a clock that went back opens a new window");
    }

    private static void latency() {
        section("2.29 latency line");
        LinkLatency l = new LinkLatency();
        check(l.count() == 0 && l.last() == -1 && l.median() == -1 && l.min() == -1 && l.max() == -1 && !l.hasPending(), "a new tracker is empty");
        check(l.line().startsWith("NO NOTE"), "the empty line says so");
        check(l.finish("zzz", 5) == null && l.finish(null, 5) == null, "finishing an unknown id does nothing");
        l.begin("a", 1000);
        check(l.hasPending() && l.isPending("a"), "begin starts a mark");
        l.stage("a", "PARSE", 1003);
        l.stage("a", "QUEUE", 1010);
        LinkLatency.Sample s = l.finish("a", 1060);
        check(s != null && s.totalMs == 60 && s.stages.equals("PARSE 3 QUEUE 7 DRAW 50") && !s.woke, "stages add up: " + (s == null ? "null" : s.stages));
        check(!l.hasPending() && l.count() == 1 && l.last() == 60, "a finished note leaves pending");
        check(l.finish("a", 2000) == null, "a note finishes once");
        l.begin("w", 5000);
        l.markWoke("w");
        LinkLatency.Sample w = l.finish("w", 5900);
        check(w.woke && LinkLatency.sampleLine(w).startsWith("900 MS  WAKE  "), "a wake note says WAKE");
        check(LinkLatency.sampleLine(s).equals("60 MS  TOAST  PARSE 3 QUEUE 7 DRAW 50"), "a sample line");
        // stats over a known set
        LinkLatency m = new LinkLatency();
        long[] v = {500, 100, 300, 200, 400};
        for (int i = 0; i < v.length; i++) { m.begin("n" + i, 0); m.finish("n" + i, v[i]); }
        check(m.min() == 100 && m.max() == 500 && m.median() == 300 && m.last() == 400 && m.count() == 5, "min, max, median and last");
        check(m.line().equals("LAST 400 MS  MEDIAN 300 MS  BEST 100 MS  WORST 500 MS  OF 5 NOTES"), "the line: " + m.line());
        m.begin("e", 0); m.finish("e", 600);
        check(m.median() == 300 && m.count() == 6, "an even count takes the lower middle value");
        // only the last 20 are kept
        LinkLatency k = new LinkLatency();
        for (int i = 0; i < 45; i++) { k.begin("k" + i, 0); k.finish("k" + i, 10 + i); }
        check(k.count() == 20 && k.last() == 54 && k.min() == 35 && k.max() == 54, "the last 20 are kept (min " + k.min() + ", max " + k.max() + ")");
        ArrayList<LinkLatency.Sample> rec = k.recent();
        check(rec.size() == 20 && rec.get(0).totalMs == 54 && rec.get(19).totalMs == 35, "recent is newest first");
        // pending is bounded
        LinkLatency p = new LinkLatency();
        for (int i = 0; i < 100; i++) p.begin("p" + i, i);
        check(!p.isPending("p0") && p.isPending("p99") && p.isPending("p68") && !p.isPending("p67"), "only 32 marks wait at once");
        p.begin("p99", 500);
        check(p.finish("p99", 510).totalMs == 10, "a repeated id restarts its clock");
        p.clear();
        check(p.count() == 0 && !p.hasPending(), "clear empties both lists");
        LinkLatency n = new LinkLatency();
        n.begin("n", 100);
        check(n.finish("n", 50).totalMs == 0, "a clock that went back counts as 0");
    }

    private static void wake() {
        section("2.29 wake that checks itself");
        check(WakeVerify.awake(true, 2) && WakeVerify.awake(true, 0) && WakeVerify.awake(true, 3) && !WakeVerify.awake(true, 1) && !WakeVerify.awake(false, 2) && !WakeVerify.awake(false, 1), "awake needs interactive and a display that is not off");
        check(WakeVerify.next(1, true) == WakeVerify.DONE_OK && WakeVerify.next(2, true) == WakeVerify.DONE_OK, "an awake screen is done on any try");
        check(WakeVerify.next(1, false) == WakeVerify.RETRY, "a sleeping screen after the first try retries");
        check(WakeVerify.next(2, false) == WakeVerify.GIVE_UP && WakeVerify.next(3, false) == WakeVerify.GIVE_UP, "after the second try Visor gives up and says so");
        check(WakeVerify.pathFor(1) == WakeVerify.PATH_NORMAL && WakeVerify.pathFor(2) == WakeVerify.PATH_STRONG && WakeVerify.pathFor(0) == WakeVerify.PATH_NORMAL, "the second try is the strong path");
        check(WakeVerify.CHECK_MS == 1500 && WakeVerify.MAX_ATTEMPTS == 2, "one check after 1.5 s and one retry");
        check(WakeVerify.outcome(true, 0, true, 5).startsWith("THE SCREEN WAS ALREADY ON"), "already on");
        check(WakeVerify.outcome(false, 1, true, 1500).equals("WOKE ON THE FIRST TRY AFTER 1500 MS"), "woke on the first try");
        check(WakeVerify.outcome(false, 2, true, 3000).startsWith("WOKE ONLY ON THE SECOND TRY"), "woke on the second try");
        check(WakeVerify.outcome(false, 2, false, 3000).equals("DID NOT WAKE AFTER 2 TRIES AND 3000 MS"), "did not wake");
        check(WakeVerify.advice("IGNORE", false).contains("appops set com.nokoding.deck TURN_SCREEN_ON allow"), "advice names the appop line when the appop is not allowed");
        check(WakeVerify.advice("ALLOW", true).contains("LOW POWER STANDBY") && WakeVerify.advice("ALLOW", false).contains("docs/link-keepalive.md") && WakeVerify.advice(null, false).contains("APPOP IS FINE"), "advice for the other cases");
        check("ALLOW".equals(WakeVerify.modeName(0)) && "IGNORE".equals(WakeVerify.modeName(1)) && "DENY".equals(WakeVerify.modeName(2)) && "DEFAULT".equals(WakeVerify.modeName(3)) && "FOREGROUND".equals(WakeVerify.modeName(4)) && "UNKNOWN".equals(WakeVerify.modeName(-1)), "appop mode names");
        // a whole run as a pure walk: asleep, first try fails, second works
        int attempt = 1;
        boolean[] screen = {false, true};
        int step = 0, out;
        while ((out = WakeVerify.next(attempt, screen[Math.min(step, 1)])) == WakeVerify.RETRY) { attempt++; step++; }
        check(out == WakeVerify.DONE_OK && attempt == 2, "walk: the second try is the one that works");
    }

    private static void plan() {
        section("2.29 link keep alive plan");
        int A = LinkKeepPlan.A_RUN_SERVER, S = LinkKeepPlan.A_STOP_SERVER, H = LinkKeepPlan.A_HOLD_LOCKS, D = LinkKeepPlan.A_DROP_LOCKS, F = LinkKeepPlan.A_START_FGS, G = LinkKeepPlan.A_STOP_FGS;
        check(LinkKeepPlan.plan(true, true, true, false, false, false) == (A | H | F), "link on, keep on, nothing running: start everything");
        check(LinkKeepPlan.plan(true, true, true, true, true, true) == 0, "everything already running: nothing to do");
        check(LinkKeepPlan.plan(true, false, true, false, false, false) == A, "keep off: the receiver runs and nothing is held");
        check(LinkKeepPlan.plan(true, false, true, true, true, true) == (D | G), "keep switched off while running: let go of the locks and stop the service");
        check(LinkKeepPlan.plan(false, true, true, true, true, true) == (S | D | G), "link switched off: stop all of it");
        check(LinkKeepPlan.plan(false, true, true, false, false, false) == 0, "link off and nothing running: nothing");
        check(LinkKeepPlan.plan(true, true, false, false, false, false) == 0, "a public build (no INTERNET) never starts anything");
        check(LinkKeepPlan.plan(true, true, false, true, true, true) == (S | D | G), "a receiver that cannot have the permission is stopped");
        check(LinkKeepPlan.plan(true, true, true, true, false, true) == H, "a lost lock is taken again");
        check(LinkKeepPlan.plan(true, true, true, false, true, true) == A, "a dead receiver is started again, the locks stay");
        check(LinkKeepPlan.planText(0).equals("NOTHING TO CHANGE") && LinkKeepPlan.planText(A | H | F).equals("RUN RECEIVER, HOLD LOCKS, START SERVICE") && LinkKeepPlan.planText(S | D | G).equals("STOP RECEIVER, DROP LOCKS, STOP SERVICE"), "plan text");
        check(LinkKeepPlan.wifiMode(28) == 3 && LinkKeepPlan.wifiMode(29) == 4 && LinkKeepPlan.wifiMode(34) == 4, "the Wi-Fi lock mode by API level");
        check(LinkKeepPlan.KEEP_DEFAULT && "linkKeep".equals(LinkKeepPlan.P_KEEP), "LINK KEEP ALIVE is on by default");
        check(LinkKeepPlan.renewWakeLock(1000, 0) && LinkKeepPlan.renewWakeLock(1000, -5), "a lock that was never taken is taken");
        long t0 = 1_000_000;
        check(!LinkKeepPlan.renewWakeLock(t0 + 5 * 60000L, t0) && LinkKeepPlan.renewWakeLock(t0 + 6 * 60000L, t0) && LinkKeepPlan.renewWakeLock(t0 + 9 * 60000L, t0), "the lock is renewed when under 4 minutes are left of the 10");
        check(LinkKeepPlan.WAKE_LOCK_MS == 600000 && LinkKeepPlan.WATCHDOG_MS < LinkKeepPlan.WAKE_LOCK_MS - LinkKeepPlan.RENEW_AT_MS, "the watchdog ticks several times before a renewal is due");
        check(LinkKeepPlan.backoffMs(0) == 2000 && LinkKeepPlan.backoffMs(1) == 5000 && LinkKeepPlan.backoffMs(2) == 15000 && LinkKeepPlan.backoffMs(3) == 30000 && LinkKeepPlan.backoffMs(4) == 60000 && LinkKeepPlan.backoffMs(500) == 60000 && LinkKeepPlan.backoffMs(-3) == 2000, "restart wait: 2, 5, 15, 30, then 60 seconds");
        check(LinkKeepPlan.sleptMs(600000, 100000) == 500000 && LinkKeepPlan.sleptMs(60000, 60000) == 0 && LinkKeepPlan.sleptMs(1000, 5000) == 0, "deep sleep time is elapsed minus uptime");
        check(LinkKeepPlan.lateByMs(60000, 60000) == 0 && LinkKeepPlan.lateByMs(80000, 60000) == 0 && LinkKeepPlan.lateByMs(120000, 60000) == 60000 && LinkKeepPlan.lateByMs(30000, 60000) == 0, "a late tick is told, a slightly late one is not");
        check(LinkKeepPlan.heartbeatDue(10, 0) && !LinkKeepPlan.heartbeatDue(14 * 60000L, 1) && LinkKeepPlan.heartbeatDue(16 * 60000L + 1, 1), "a heartbeat line every 15 minutes");
        check(LinkKeepPlan.reannounce("", "192.168.1.5") && LinkKeepPlan.reannounce("192.168.1.5", "192.168.1.9") && !LinkKeepPlan.reannounce("192.168.1.5", "192.168.1.5") && !LinkKeepPlan.reannounce("192.168.1.5", "") && !LinkKeepPlan.reannounce(null, null), "re announce when an address appears or changes");
        check(LinkKeepPlan.netLine("AVAILABLE", "192.168.1.5", "WIFI").equals("AVAILABLE  WIFI  192.168.1.5") && LinkKeepPlan.netLine("LOST", "", null).equals("LOST  ?  NO ADDRESS"), "network line");
    }
}
